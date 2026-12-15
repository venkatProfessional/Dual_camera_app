package com.dualcreator.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import io.flutter.view.TextureRegistry
import java.util.concurrent.Executor

class DualCameraController(
    private val context: Context,
    private val textureRegistry: TextureRegistry,
    private val onEvent: (Map<String, Any?>) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraThread = HandlerThread("DualCamCameraThread").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val cameraExecutor = Executor { runnable -> cameraHandler.post(runnable) }

    private var capabilities: CameraCapabilities? = null
    private var textureEntry: TextureRegistry.SurfaceTextureEntry? = null
    private var glRenderer: DualCameraGlRenderer? = null
    private var recorder: DualVideoRecorder? = null

    private var backCameraDevice: CameraDevice? = null
    private var frontCameraDevice: CameraDevice? = null
    private var backSession: CameraCaptureSession? = null
    private var frontSession: CameraCaptureSession? = null
    private var backSurface: Surface? = null
    private var frontSurface: Surface? = null

    private var currentFps: Int = 30
    private var currentResolutionId: String = "1080p"
    private var isPortraitOutput: Boolean = true
    private var displayRotationDegrees: Int = 0
    private var isTorchEnabled: Boolean = false
    private var isMuted: Boolean = false
    private var swapped: Boolean = false
    private var layoutMode: DualLayoutMode = DualLayoutMode.PIP
    private var pipX: Float = 0.62f
    private var pipY: Float = 0.08f
    private var pipW: Float = 0.32f
    private var pipH: Float = 0.28f

    private var isStarted = false
    private var isDisposed = false

    fun detectCapabilities(): CameraCapabilities {
        val detected = CameraCapabilityDetector.detect(context)
        capabilities = detected
        return detected
    }

    fun startPreview(
        resolutionId: String,
        fps: Int,
        portrait: Boolean,
        displayRotationDeg: Int,
        allowSingleFallback: Boolean,
        onStarted: (Result<Map<String, Any?>>) -> Unit
    ) {
        if (isDisposed) {
            onStarted(Result.failure(IllegalStateException("Controller already disposed")))
            return
        }

        val caps = capabilities ?: detectCapabilities()
        currentResolutionId = resolutionId
        currentFps = if (caps.supportedFps.contains(fps)) fps else caps.supportedFps.first()
        isPortraitOutput = portrait
        displayRotationDegrees = displayRotationDeg

        val resOption = caps.supportedResolutions.firstOrNull { it.id == currentResolutionId }
            ?: caps.supportedResolutions.last()
        currentResolutionId = resOption.id

        val outW = if (isPortraitOutput) resOption.shortWidth else resOption.longHeight
        val outH = if (isPortraitOutput) resOption.longHeight else resOption.shortWidth

        // Always attempt dual-camera opening when both front and rear IDs exist,
        // even if an OEM HAL (e.g. Xiaomi MIUI) omits them from concurrentCameraIds.
        val attemptDual = caps.backCameraId != null && caps.frontCameraId != null
        val activeBack = attemptDual || (!swapped && allowSingleFallback && caps.backCameraId != null)
        val activeFront = attemptDual || (swapped && allowSingleFallback && caps.frontCameraId != null) ||
            (!attemptDual && allowSingleFallback && caps.backCameraId == null && caps.frontCameraId != null)

        val initialLayout = RendererLayoutState(
            layoutMode = layoutMode,
            swapped = swapped,
            pipX = pipX,
            pipY = pipY,
            pipW = pipW,
            pipH = pipH,
            displayRotationDegrees = displayRotationDegrees,
            outputWidth = outW,
            outputHeight = outH,
            backSensorOrientation = caps.backSensorOrientation,
            frontSensorOrientation = caps.frontSensorOrientation,
            backCaptureWidth = caps.backCaptureSize.width,
            backCaptureHeight = caps.backCaptureSize.height,
            frontCaptureWidth = caps.frontCaptureSize.width,
            frontCaptureHeight = caps.frontCaptureSize.height,
            hasFrontCamera = activeFront,
            hasBackCamera = activeBack,
            mirrorFront = true
        )

        stopCamerasOnly()

        if (textureEntry == null) {
            val entry = textureRegistry.createSurfaceTexture()
            textureEntry = entry
            val renderer = DualCameraGlRenderer(entry.surfaceTexture(), initialLayout)
            glRenderer = renderer
            recorder = DualVideoRecorder(context.cacheDir, renderer) { recState, durationMs, audioLevel ->
                emitEvent(
                    mapOf(
                        "type" to "recordingStatus",
                        "state" to recState.name.lowercase(),
                        "durationMs" to durationMs,
                        "audioLevel" to audioLevel
                    )
                )
            }
            renderer.initialize {
                openCamerasSequentially(caps, attemptDual, allowSingleFallback) { err ->
                    if (err != null) {
                        mainHandler.post { onStarted(Result.failure(err)) }
                    } else {
                        isStarted = true
                        val concurrentNow = backSession != null && frontSession != null
                        mainHandler.post {
                            onStarted(
                                Result.success(
                                    mapOf(
                                        "textureId" to entry.id(),
                                        "outputWidth" to outW,
                                        "outputHeight" to outH,
                                        "fps" to currentFps,
                                        "resolutionId" to currentResolutionId,
                                        "concurrentActive" to concurrentNow,
                                        "capabilities" to caps.toMap()
                                    )
                                )
                            )
                        }
                    }
                }
            }
        } else {
            val entry = textureEntry!!
            glRenderer?.updateLayout { initialLayout }
            openCamerasSequentially(caps, attemptDual, allowSingleFallback) { err ->
                if (err != null) {
                    mainHandler.post { onStarted(Result.failure(err)) }
                } else {
                    isStarted = true
                    val concurrentNow = backSession != null && frontSession != null
                    mainHandler.post {
                        onStarted(
                            Result.success(
                                mapOf(
                                    "textureId" to entry.id(),
                                    "outputWidth" to outW,
                                    "outputHeight" to outH,
                                    "fps" to currentFps,
                                    "resolutionId" to currentResolutionId,
                                    "concurrentActive" to concurrentNow,
                                    "capabilities" to caps.toMap()
                                )
                            )
                        )
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamerasSequentially(
        caps: CameraCapabilities,
        useConcurrent: Boolean,
        allowSingleFallback: Boolean,
        onDone: (Throwable?) -> Unit
    ) {
        cameraHandler.post {
            val backId = caps.backCameraId
            val frontId = caps.frontCameraId

            if (!useConcurrent && !allowSingleFallback) {
                onDone(IllegalStateException(caps.unsupportedReason ?: "Concurrent camera not supported"))
                return@post
            }

            if (useConcurrent && backId != null && frontId != null) {
                openConcurrentPair(backId, frontId, caps, didDowngrade = false, onDone = onDone)
            } else {
                // Single-camera hardware fallback
                val targetId = if (swapped && frontId != null) frontId else (backId ?: frontId)
                val targetIsFront = targetId == frontId
                if (targetId == null) {
                    onDone(IllegalStateException("No camera hardware available"))
                    return@post
                }
                openSingleCamera(targetId, isFront = targetIsFront) { err ->
                    glRenderer?.updateLayout {
                        it.copy(
                            hasBackCamera = !targetIsFront,
                            hasFrontCamera = targetIsFront
                        )
                    }
                    onDone(err)
                }
            }
        }
    }

    private fun openConcurrentPair(
        backId: String,
        frontId: String,
        caps: CameraCapabilities,
        didDowngrade: Boolean,
        onDone: (Throwable?) -> Unit
    ) {
        openSingleCamera(backId, isFront = false) { backErr ->
            if (backErr != null) {
                onDone(backErr)
                return@openSingleCamera
            }
            openSingleCamera(frontId, isFront = true) { frontErr ->
                if (frontErr != null) {
                    if (!didDowngrade && (caps.backCaptureSize.width > 1280 || caps.frontCaptureSize.width > 1280)) {
                        // Retry concurrent pair at 1280x720 to respect strict concurrent ISP bandwidth limits
                        stopCamerasOnly()
                        glRenderer?.backSurfaceTexture?.setDefaultBufferSize(1280, 720)
                        glRenderer?.frontSurfaceTexture?.setDefaultBufferSize(1280, 720)
                        glRenderer?.updateLayout {
                            it.copy(
                                backCaptureWidth = 1280,
                                backCaptureHeight = 720,
                                frontCaptureWidth = 1280,
                                frontCaptureHeight = 720
                            )
                        }
                        cameraHandler.post {
                            openConcurrentPair(backId, frontId, caps, didDowngrade = true, onDone = onDone)
                        }
                        return@openSingleCamera
                    }
                    emitEvent(
                        mapOf(
                            "type" to "warning",
                            "message" to "Front camera failed to start concurrently: ${frontErr.message}"
                        )
                    )
                    glRenderer?.updateLayout { it.copy(hasFrontCamera = false) }
                }
                onDone(null)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSingleCamera(
        cameraId: String,
        isFront: Boolean,
        onComplete: (Throwable?) -> Unit
    ) {
        val renderer = glRenderer ?: run {
            onComplete(IllegalStateException("Renderer not initialized"))
            return
        }
        val st = if (isFront) renderer.frontSurfaceTexture else renderer.backSurfaceTexture
        if (st == null) {
            onComplete(IllegalStateException("SurfaceTexture missing for camera $cameraId"))
            return
        }

        val targetSurface = Surface(st)
        if (isFront) {
            frontSurface?.release()
            frontSurface = targetSurface
        } else {
            backSurface?.release()
            backSurface = targetSurface
        }

        var completed = false
        fun finish(err: Throwable?) {
            if (!completed) {
                completed = true
                onComplete(err)
            }
        }

        try {
            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (isDisposed) {
                            camera.close()
                            finish(IllegalStateException("Disposed"))
                            return
                        }
                        if (isFront) backOrFrontSet(front = camera) else backOrFrontSet(back = camera)
                        createCaptureSessionForCamera(camera, cameraId, targetSurface, isFront) { sessionErr ->
                            finish(sessionErr)
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (isFront) frontCameraDevice = null else backCameraDevice = null
                        finish(IllegalStateException("Camera $cameraId disconnected"))
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (isFront) frontCameraDevice = null else backCameraDevice = null
                        val err = IllegalStateException("Camera $cameraId error code $error")
                        emitEvent(mapOf("type" to "cameraError", "message" to err.message))
                        finish(err)
                    }
                },
                cameraHandler
            )
        } catch (e: Exception) {
            finish(e)
        }
    }

    private fun backOrFrontSet(back: CameraDevice? = null, front: CameraDevice? = null) {
        if (back != null) backCameraDevice = back
        if (front != null) frontCameraDevice = front
    }

    private fun createCaptureSessionForCamera(
        camera: CameraDevice,
        cameraId: String,
        surface: Surface,
        isFront: Boolean,
        onSessionReady: (Throwable?) -> Unit
    ) {
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (isDisposed) {
                    session.close()
                    onSessionReady(IllegalStateException("Disposed"))
                    return
                }
                if (isFront) frontSession = session else backSession = session
                val err = applyRepeatingRequest(camera, cameraId, session, surface, isFront)
                onSessionReady(err)
            }

            override fun onConfigureFailed(session: CameraCaptureSession) {
                onSessionReady(IllegalStateException("Failed to configure capture session for camera $cameraId"))
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val config = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(surface)),
                    cameraExecutor,
                    callback
                )
                camera.createCaptureSession(config)
            } else {
                @Suppress("DEPRECATION")
                camera.createCaptureSession(listOf(surface), callback, cameraHandler)
            }
        } catch (e: Exception) {
            onSessionReady(e)
        }
    }

    private fun applyRepeatingRequest(
        camera: CameraDevice,
        cameraId: String,
        session: CameraCaptureSession,
        surface: Surface,
        isFront: Boolean
    ): Throwable? {
        return try {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val fpsRange = CameraCapabilityDetector.chooseBestFpsRange(chars, currentFps)
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)

                val nrModes = chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
                if (nrModes != null && nrModes.contains(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)) {
                    set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                }

                val edgeModes = chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
                if (edgeModes != null && edgeModes.contains(CaptureRequest.EDGE_MODE_HIGH_QUALITY)) {
                    set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                }

                val stabModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                if (stabModes != null && stabModes.contains(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)) {
                    set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)
                }

                if (!isFront) {
                    set(
                        CaptureRequest.FLASH_MODE,
                        if (isTorchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                    )
                }
            }
            session.setRepeatingRequest(builder.build(), null, cameraHandler)
            null
        } catch (e: Exception) {
            e
        }
    }

    fun updateLayout(
        mode: String?,
        swappedCam: Boolean?,
        x: Float?,
        y: Float?,
        w: Float?,
        h: Float?,
        displayRotationDeg: Int?,
        mirrorFront: Boolean?
    ) {
        mode?.let { layoutMode = DualLayoutMode.fromString(it) }
        swappedCam?.let { swapped = it }
        x?.let { pipX = it.coerceIn(0f, 0.9f) }
        y?.let { pipY = it.coerceIn(0f, 0.9f) }
        w?.let { pipW = it.coerceIn(0.15f, 0.65f) }
        h?.let { pipH = it.coerceIn(0.12f, 0.65f) }
        displayRotationDeg?.let { displayRotationDegrees = it }

        glRenderer?.updateLayout { current ->
            current.copy(
                layoutMode = layoutMode,
                swapped = swapped,
                pipX = pipX,
                pipY = pipY,
                pipW = pipW,
                pipH = pipH,
                displayRotationDegrees = displayRotationDegrees,
                mirrorFront = mirrorFront ?: current.mirrorFront
            )
        }

        // If running in single-camera fallback and user swapped cameras, reopen target camera
        val caps = capabilities
        val isDualRunning = backSession != null && frontSession != null
        if (caps != null && !isDualRunning && swappedCam != null && isStarted) {
            openCamerasSequentially(caps, useConcurrent = false, allowSingleFallback = true) {}
        }
    }

    fun focusAt(nx: Float, ny: Float) {
        val caps = capabilities ?: return
        val targetFront = swapped
        val cam = (if (targetFront) frontCameraDevice else backCameraDevice) ?: return
        val ses = (if (targetFront) frontSession else backSession) ?: return
        val surf = (if (targetFront) frontSurface else backSurface) ?: return
        val camId = (if (targetFront) caps.frontCameraId else caps.backCameraId) ?: return

        cameraHandler.post {
            runCatching {
                val chars = cameraManager.getCameraCharacteristics(camId)
                val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return@post
                val cx = (nx.coerceIn(0f, 1f) * activeArray.width()).toInt()
                val cy = (ny.coerceIn(0f, 1f) * activeArray.height()).toInt()
                val halfBox = (minOf(activeArray.width(), activeArray.height()) * 0.08f).toInt().coerceAtLeast(40)
                val rect = android.graphics.Rect(
                    (cx - halfBox).coerceIn(0, activeArray.width() - 1),
                    (cy - halfBox).coerceIn(0, activeArray.height() - 1),
                    (cx + halfBox).coerceIn(1, activeArray.width()),
                    (cy + halfBox).coerceIn(1, activeArray.height())
                )
                val meteringRect = MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX - 1)
                val fpsRange = CameraCapabilityDetector.chooseBestFpsRange(chars, currentFps)

                val triggerBuilder = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(surf)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange)
                    set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(meteringRect))
                    set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(meteringRect))
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                }
                ses.capture(triggerBuilder.build(), null, cameraHandler)
            }
        }
    }

    fun updateStreamConfig(
        resolutionId: String?,
        fps: Int?,
        portrait: Boolean?,
        displayRotationDeg: Int?
    ): Map<String, Any?> {
        val recState = recorder?.state ?: RecordingState.IDLE
        if (recState != RecordingState.IDLE) {
            throw IllegalStateException("Cannot change resolution or orientation while recording")
        }

        val caps = capabilities ?: detectCapabilities()
        if (resolutionId != null) {
            val match = caps.supportedResolutions.firstOrNull { it.id == resolutionId }
            if (match != null) currentResolutionId = match.id
        }
        if (fps != null && caps.supportedFps.contains(fps)) {
            currentFps = fps
        }
        if (portrait != null) {
            isPortraitOutput = portrait
        }
        if (displayRotationDeg != null) {
            displayRotationDegrees = displayRotationDeg
        }

        val resOption = caps.supportedResolutions.firstOrNull { it.id == currentResolutionId }
            ?: caps.supportedResolutions.first()
        val outW = if (isPortraitOutput) resOption.shortWidth else resOption.longHeight
        val outH = if (isPortraitOutput) resOption.longHeight else resOption.shortWidth

        glRenderer?.updateLayout {
            it.copy(
                outputWidth = outW,
                outputHeight = outH,
                displayRotationDegrees = displayRotationDegrees
            )
        }

        // Apply updated FPS range on live sessions
        cameraHandler.post {
            val backId = caps.backCameraId
            val frontId = caps.frontCameraId
            val bCam = backCameraDevice
            val bSes = backSession
            val bSurf = backSurface
            if (backId != null && bCam != null && bSes != null && bSurf != null) {
                applyRepeatingRequest(bCam, backId, bSes, bSurf, isFront = false)
            }
            val fCam = frontCameraDevice
            val fSes = frontSession
            val fSurf = frontSurface
            if (frontId != null && fCam != null && fSes != null && fSurf != null) {
                applyRepeatingRequest(fCam, frontId, fSes, fSurf, isFront = true)
            }
        }

        return mapOf(
            "resolutionId" to currentResolutionId,
            "fps" to currentFps,
            "outputWidth" to outW,
            "outputHeight" to outH,
            "portrait" to isPortraitOutput
        )
    }

    fun setTorch(enabled: Boolean): Boolean {
        val caps = capabilities ?: return false
        if (!caps.hasBackFlash) return false
        isTorchEnabled = enabled
        cameraHandler.post {
            val backId = caps.backCameraId ?: return@post
            val cam = backCameraDevice ?: return@post
            val ses = backSession ?: return@post
            val surf = backSurface ?: return@post
            applyRepeatingRequest(cam, backId, ses, surf, isFront = false)
        }
        return isTorchEnabled
    }

    fun setAudioMuted(muted: Boolean): Boolean {
        isMuted = muted
        recorder?.isMuted = muted
        return isMuted
    }

    fun startRecording(enableAudio: Boolean) {
        val rec = recorder ?: throw IllegalStateException("Camera preview not started")
        val caps = capabilities ?: detectCapabilities()
        val resOption = caps.supportedResolutions.firstOrNull { it.id == currentResolutionId }
            ?: caps.supportedResolutions.first()
        val outW = if (isPortraitOutput) resOption.shortWidth else resOption.longHeight
        val outH = if (isPortraitOutput) resOption.longHeight else resOption.shortWidth

        rec.isMuted = isMuted
        rec.start(
            width = outW,
            height = outH,
            fps = currentFps,
            bitrateBps = resOption.bitrateBps,
            enableAudio = enableAudio
        )
    }

    fun pauseRecording() {
        recorder?.pause()
    }

    fun resumeRecording() {
        recorder?.resume()
    }

    fun stopRecording(): RecordedFileResult? {
        return recorder?.stop()
    }

    fun pauseCameras() {
        if (recorder?.state == RecordingState.RECORDING) {
            recorder?.pause()
        }
        stopCamerasOnly()
    }

    fun stopCamerasOnly() {
        isStarted = false
        val closeAction = Runnable {
            runCatching { backSession?.close() }
            runCatching { frontSession?.close() }
            runCatching { backCameraDevice?.close() }
            runCatching { frontCameraDevice?.close() }
            backSession = null
            frontSession = null
            backCameraDevice = null
            frontCameraDevice = null
            backSurface?.release()
            frontSurface?.release()
            backSurface = null
            frontSurface = null
        }
        if (Looper.myLooper() == cameraHandler.looper) {
            closeAction.run()
        } else {
            cameraHandler.post(closeAction)
        }
    }

    fun dispose() {
        if (isDisposed) return
        isDisposed = true
        recorder?.abort()
        recorder = null
        stopCamerasOnly()
        glRenderer?.release()
        glRenderer = null
        textureEntry?.release()
        textureEntry = null
        cameraThread.quitSafely()
    }

    private fun emitEvent(payload: Map<String, Any?>) {
        mainHandler.post {
            if (!isDisposed) {
                onEvent(payload)
            }
        }
    }
}
