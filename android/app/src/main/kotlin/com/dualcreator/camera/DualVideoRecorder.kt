package com.dualcreator.camera

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max

enum class RecordingState {
    IDLE,
    RECORDING,
    PAUSED,
    STOPPING
}

data class RecordedFileResult(
    val tempFile: File,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Int
)

class DualVideoRecorder(
    private val cacheDir: File,
    private val glRenderer: DualCameraGlRenderer,
    private val onStatusUpdate: (state: RecordingState, durationMs: Long, audioLevel: Float) -> Unit
) {
    companion object {
        private const val VIDEO_MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val AUDIO_MIME = MediaFormat.MIMETYPE_AUDIO_AAC
        private const val AUDIO_SAMPLE_RATE = 44100
        private const val AUDIO_CHANNEL_COUNT = 1
        private const val AUDIO_BITRATE = 128_000
    }

    private data class PendingSample(
        val isVideo: Boolean,
        val data: ByteBuffer,
        val info: MediaCodec.BufferInfo
    )

    @Volatile
    var state: RecordingState = RecordingState.IDLE
        private set

    @Volatile
    var isMuted: Boolean = false

    @Volatile
    private var audioCaptureRunning = false

    @Volatile
    private var audioLevel: Float = 0f

    private var outputFile: File? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var encoderInputSurface: Surface? = null
    private var audioRecord: AudioRecord? = null
    private var mediaMuxer: MediaMuxer? = null

    private var hasAudioTrack = false
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private var lastMuxedVideoPtsUs = -1L
    private var lastMuxedAudioPtsUs = -1L
    private val muxerLock = Any()
    private val pendingSamples = mutableListOf<PendingSample>()

    private var videoDrainThread: Thread? = null
    private var audioInputThread: Thread? = null
    private var audioDrainThread: Thread? = null

    private var recordingStartNs = 0L
    private var pauseStartNs = 0L
    private var totalPausedNs = 0L

    private var configWidth = 1080
    private var configHeight = 1920
    private var configFps = 30

    private val mainHandler = Handler(Looper.getMainLooper())
    private val tickerRunnable = object : Runnable {
        override fun run() {
            if (state == RecordingState.RECORDING || state == RecordingState.PAUSED) {
                onStatusUpdate(state, currentElapsedMs(), if (state == RecordingState.PAUSED) 0f else audioLevel)
                mainHandler.postDelayed(this, 100L)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start(
        width: Int,
        height: Int,
        fps: Int,
        bitrateBps: Int,
        enableAudio: Boolean
    ) {
        if (state != RecordingState.IDLE) return

        configWidth = width
        configHeight = height
        configFps = fps

        val tempFile = File(cacheDir, "dual_rec_${System.currentTimeMillis()}.mp4")
        outputFile = tempFile

        val videoFormat = MediaFormat.createVideoFormat(VIDEO_MIME, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
            )
        }

        val vCodec = MediaCodec.createEncoderByType(VIDEO_MIME)
        vCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val inputSurface = vCodec.createInputSurface()
        vCodec.start()
        videoEncoder = vCodec
        encoderInputSurface = inputSurface

        hasAudioTrack = false
        if (enableAudio) {
            runCatching {
                val minBuf = AudioRecord.getMinBufferSize(
                    AUDIO_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuf > 0) {
                    val rec = AudioRecord(
                        MediaRecorder.AudioSource.CAMCORDER,
                        AUDIO_SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        max(minBuf * 2, 4096)
                    )
                    if (rec.state == AudioRecord.STATE_INITIALIZED) {
                        val aFormat = MediaFormat.createAudioFormat(
                            AUDIO_MIME,
                            AUDIO_SAMPLE_RATE,
                            AUDIO_CHANNEL_COUNT
                        ).apply {
                            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                        }
                        val aCodec = MediaCodec.createEncoderByType(AUDIO_MIME)
                        aCodec.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        aCodec.start()
                        audioRecord = rec
                        audioEncoder = aCodec
                        hasAudioTrack = true
                    } else {
                        rec.release()
                    }
                }
            }
        }

        synchronized(muxerLock) {
            mediaMuxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).apply {
                setOrientationHint(0)
            }
            videoTrackIndex = -1
            audioTrackIndex = -1
            muxerStarted = false
            lastMuxedVideoPtsUs = -1L
            lastMuxedAudioPtsUs = -1L
            pendingSamples.clear()
        }

        recordingStartNs = System.nanoTime()
        pauseStartNs = 0L
        totalPausedNs = 0L
        state = RecordingState.RECORDING
        audioCaptureRunning = true

        videoDrainThread = Thread({ drainEncoder(vCodec, isVideo = true) }, "DualVideoDrain").apply { start() }

        if (hasAudioTrack) {
            audioRecord?.startRecording()
            audioInputThread = Thread({ pumpAudioInput() }, "DualAudioInput").apply { start() }
            audioDrainThread = Thread({ drainEncoder(audioEncoder!!, isVideo = false) }, "DualAudioDrain").apply { start() }
        }

        glRenderer.attachEncoderSurface(inputSurface, fps) {
            if (state == RecordingState.RECORDING) {
                currentActiveNs()
            } else {
                null
            }
        }

        mainHandler.post(tickerRunnable)
    }

    fun pause() {
        if (state != RecordingState.RECORDING) return
        pauseStartNs = System.nanoTime()
        state = RecordingState.PAUSED
        onStatusUpdate(state, currentElapsedMs(), 0f)
    }

    fun resume() {
        if (state != RecordingState.PAUSED) return
        totalPausedNs += System.nanoTime() - pauseStartNs
        pauseStartNs = 0L
        state = RecordingState.RECORDING
        onStatusUpdate(state, currentElapsedMs(), audioLevel)
    }

    fun stop(): RecordedFileResult? {
        if (state != RecordingState.RECORDING && state != RecordingState.PAUSED) return null
        if (state == RecordingState.PAUSED && pauseStartNs > 0L) {
            totalPausedNs += System.nanoTime() - pauseStartNs
            pauseStartNs = 0L
        }
        val durationMs = currentElapsedMs()
        state = RecordingState.STOPPING
        mainHandler.removeCallbacks(tickerRunnable)

        // Detach encoder EGLSurface before signaling EOS so no frames arrive after EOS
        val detachLatch = CountDownLatch(1)
        glRenderer.detachEncoderSurface {
            detachLatch.countDown()
        }
        detachLatch.await(800, TimeUnit.MILLISECONDS)

        audioCaptureRunning = false
        runCatching { videoEncoder?.signalEndOfInputStream() }

        runCatching { audioInputThread?.join(2000) }
        runCatching { videoDrainThread?.join(3000) }
        runCatching { audioDrainThread?.join(2000) }

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null

        runCatching { encoderInputSurface?.release() }
        encoderInputSurface = null

        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null

        var validOutput = false
        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching {
                    mediaMuxer?.stop()
                    validOutput = true
                }
            }
            runCatching { mediaMuxer?.release() }
            mediaMuxer = null
            pendingSamples.clear()
        }

        val file = outputFile
        outputFile = null
        state = RecordingState.IDLE
        audioLevel = 0f
        onStatusUpdate(RecordingState.IDLE, 0L, 0f)

        return if (validOutput && file != null && file.exists() && file.length() > 0L) {
            RecordedFileResult(
                tempFile = file,
                durationMs = durationMs,
                width = configWidth,
                height = configHeight,
                fps = configFps
            )
        } else {
            file?.delete()
            null
        }
    }

    fun abort() {
        stop()?.tempFile?.delete()
    }

    private fun currentActiveNs(): Long {
        val now = System.nanoTime()
        val pausedOffset = if (state == RecordingState.PAUSED && pauseStartNs > 0L) {
            now - pauseStartNs
        } else {
            0L
        }
        return max(0L, now - recordingStartNs - totalPausedNs - pausedOffset)
    }

    private fun currentElapsedMs(): Long = currentActiveNs() / 1_000_000L

    private fun pumpAudioInput() {
        val rec = audioRecord ?: return
        val codec = audioEncoder ?: return
        val pcmBuffer = ByteArray(2048)
        var lastInputPtsUs = -1L

        while (audioCaptureRunning) {
            val bytesRead = rec.read(pcmBuffer, 0, pcmBuffer.size)
            if (bytesRead <= 0) continue

            if (state == RecordingState.PAUSED) {
                audioLevel = 0f
                continue
            }

            if (isMuted) {
                pcmBuffer.fill(0, 0, bytesRead)
                audioLevel = 0f
            } else {
                var peak = 0
                var i = 0
                while (i + 1 < bytesRead) {
                    val sample = ((pcmBuffer[i + 1].toInt() shl 8) or (pcmBuffer[i].toInt() and 0xFF)).toShort().toInt()
                    val absVal = abs(sample)
                    if (absVal > peak) peak = absVal
                    i += 2
                }
                audioLevel = (peak / 32767f).coerceIn(0f, 1f)
            }

            val inputIndex = codec.dequeueInputBuffer(10_000L)
            if (inputIndex >= 0) {
                val inputBuf = codec.getInputBuffer(inputIndex)
                if (inputBuf != null) {
                    inputBuf.clear()
                    val toWrite = minOf(bytesRead, inputBuf.remaining())
                    inputBuf.put(pcmBuffer, 0, toWrite)
                    val ptsUs = max(currentActiveNs() / 1000L, lastInputPtsUs + 1L)
                    lastInputPtsUs = ptsUs
                    codec.queueInputBuffer(inputIndex, 0, toWrite, ptsUs, 0)
                }
            }
        }

        // Send audio EOS with retry so AudioDrain exits cleanly
        for (attempt in 0 until 5) {
            val eosIndex = runCatching { codec.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
            if (eosIndex >= 0) {
                val ptsUs = max(currentActiveNs() / 1000L, lastInputPtsUs + 1L)
                runCatching {
                    codec.queueInputBuffer(eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                break
            }
        }
    }

    private fun drainEncoder(codec: MediaCodec, isVideo: Boolean) {
        val bufferInfo = MediaCodec.BufferInfo()
        var stoppingIdleLoops = 0
        while (true) {
            val outIndex = try {
                codec.dequeueOutputBuffer(bufferInfo, 10_000L)
            } catch (_: Exception) {
                break
            }

            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (state == RecordingState.STOPPING) {
                        stoppingIdleLoops++
                        if (stoppingIdleLoops > 200) break
                    }
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val newFormat = codec.outputFormat
                    synchronized(muxerLock) {
                        val muxer = mediaMuxer ?: return
                        if (isVideo) {
                            if (videoTrackIndex == -1) {
                                videoTrackIndex = muxer.addTrack(newFormat)
                            }
                        } else {
                            if (audioTrackIndex == -1) {
                                audioTrackIndex = muxer.addTrack(newFormat)
                            }
                        }
                        val allTracksReady = videoTrackIndex >= 0 && (!hasAudioTrack || audioTrackIndex >= 0)
                        if (!muxerStarted && allTracksReady) {
                            muxer.start()
                            muxerStarted = true
                            flushPendingSamplesLocked(muxer)
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = codec.getOutputBuffer(outIndex)
                    if (encodedData != null) {
                        val isCodecConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isCodecConfig && bufferInfo.size > 0) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            synchronized(muxerLock) {
                                val muxer = mediaMuxer
                                if (muxer != null) {
                                    if (muxerStarted) {
                                        writeSampleLocked(muxer, isVideo, encodedData, bufferInfo)
                                    } else {
                                        val copy = ByteBuffer.allocateDirect(bufferInfo.size)
                                        copy.put(encodedData)
                                        copy.flip()
                                        val copyInfo = MediaCodec.BufferInfo().apply {
                                            set(0, bufferInfo.size, bufferInfo.presentationTimeUs, bufferInfo.flags)
                                        }
                                        pendingSamples.add(PendingSample(isVideo, copy, copyInfo))
                                    }
                                }
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun flushPendingSamplesLocked(muxer: MediaMuxer) {
        val sorted = pendingSamples.sortedBy { it.info.presentationTimeUs }
        for (sample in sorted) {
            writeSampleLocked(muxer, sample.isVideo, sample.data, sample.info)
        }
        pendingSamples.clear()
    }

    private fun writeSampleLocked(
        muxer: MediaMuxer,
        isVideo: Boolean,
        data: ByteBuffer,
        info: MediaCodec.BufferInfo
    ) {
        val trackIdx = if (isVideo) videoTrackIndex else audioTrackIndex
        if (trackIdx < 0) return

        val safePtsUs = if (isVideo) {
            val pts = max(info.presentationTimeUs, lastMuxedVideoPtsUs + 1L)
            lastMuxedVideoPtsUs = pts
            pts
        } else {
            val pts = max(info.presentationTimeUs, lastMuxedAudioPtsUs + 1L)
            lastMuxedAudioPtsUs = pts
            pts
        }

        val writeInfo = MediaCodec.BufferInfo().apply {
            set(info.offset, info.size, safePtsUs, info.flags)
        }
        runCatching {
            muxer.writeSampleData(trackIdx, data, writeInfo)
        }
    }
}
