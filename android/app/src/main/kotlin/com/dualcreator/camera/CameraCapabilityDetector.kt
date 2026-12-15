package com.dualcreator.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Range
import android.util.Size
import kotlin.math.max
import kotlin.math.min

data class ResolutionOption(
    val id: String,
    val label: String,
    val shortWidth: Int,
    val longHeight: Int,
    val bitrateBps: Int
) {
    fun toMap(): Map<String, Any> = mapOf(
        "id" to id,
        "label" to label,
        "width" to shortWidth,
        "height" to longHeight,
        "bitrateBps" to bitrateBps
    )
}

data class CameraCapabilities(
    val isConcurrentSupported: Boolean,
    val unsupportedReason: String?,
    val backCameraId: String?,
    val frontCameraId: String?,
    val backSensorOrientation: Int,
    val frontSensorOrientation: Int,
    val hasBackFlash: Boolean,
    val supportedResolutions: List<ResolutionOption>,
    val supportedFps: List<Int>,
    val backCaptureSize: Size,
    val frontCaptureSize: Size,
    val deviceModel: String,
    val sdkInt: Int
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "isConcurrentSupported" to isConcurrentSupported,
        "unsupportedReason" to unsupportedReason,
        "backCameraId" to backCameraId,
        "frontCameraId" to frontCameraId,
        "backSensorOrientation" to backSensorOrientation,
        "frontSensorOrientation" to frontSensorOrientation,
        "hasBackFlash" to hasBackFlash,
        "supportedResolutions" to supportedResolutions.map { it.toMap() },
        "supportedFps" to supportedFps,
        "backCaptureWidth" to backCaptureSize.width,
        "backCaptureHeight" to backCaptureSize.height,
        "frontCaptureWidth" to frontCaptureSize.width,
        "frontCaptureHeight" to frontCaptureSize.height,
        "deviceModel" to deviceModel,
        "sdkInt" to sdkInt
    )
}

object CameraCapabilityDetector {

    private val standardResolutions = listOf(
        ResolutionOption("720p", "HD 720p", 720, 1280, 8_000_000),
        ResolutionOption("1080p", "FHD 1080p", 1080, 1920, 14_000_000),
        ResolutionOption("1440p", "QHD 1440p", 1440, 2560, 24_000_000),
        ResolutionOption("2160p", "4K UHD", 2160, 3840, 40_000_000)
    )

    fun detect(context: Context): CameraCapabilities {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val model = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val sdkInt = Build.VERSION.SDK_INT

        var fallbackBackId: String? = null
        var fallbackFrontId: String? = null

        for (id in manager.cameraIdList) {
            val chars = manager.getCameraCharacteristics(id)
            val facing = chars.get(CameraCharacteristics.LENS_FACING)
            if (facing == CameraCharacteristics.LENS_FACING_BACK && fallbackBackId == null) {
                fallbackBackId = id
            } else if (facing == CameraCharacteristics.LENS_FACING_FRONT && fallbackFrontId == null) {
                fallbackFrontId = id
            }
        }

        if (sdkInt < Build.VERSION_CODES.R) {
            val backChars = fallbackBackId?.let { manager.getCameraCharacteristics(it) }
            val frontChars = fallbackFrontId?.let { manager.getCameraCharacteristics(it) }
            return CameraCapabilities(
                isConcurrentSupported = false,
                unsupportedReason = "Simultaneous dual-camera streaming requires Android 11 (API 30) or newer. Current device runs API $sdkInt.",
                backCameraId = fallbackBackId,
                frontCameraId = fallbackFrontId,
                backSensorOrientation = backChars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
                frontSensorOrientation = frontChars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270,
                hasBackFlash = backChars?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
                supportedResolutions = listOf(standardResolutions[0], standardResolutions[1]),
                supportedFps = listOf(30),
                backCaptureSize = chooseBestCaptureSize(backChars, 1280, 720),
                frontCaptureSize = chooseBestCaptureSize(frontChars, 1280, 720),
                deviceModel = model,
                sdkInt = sdkInt
            )
        }

        val concurrentSets: Set<Set<String>> = try {
            manager.concurrentCameraIds
        } catch (_: Exception) {
            emptySet()
        }

        var chosenBackId: String? = null
        var chosenFrontId: String? = null

        for (combo in concurrentSets) {
            var candidateBack: String? = null
            var candidateFront: String? = null
            for (id in combo) {
                val chars = runCatching { manager.getCameraCharacteristics(id) }.getOrNull() ?: continue
                when (chars.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> {
                        if (candidateBack == null) candidateBack = id
                    }
                    CameraCharacteristics.LENS_FACING_FRONT -> {
                        if (candidateFront == null) candidateFront = id
                    }
                }
            }
            if (candidateBack != null && candidateFront != null) {
                chosenBackId = candidateBack
                chosenFrontId = candidateFront
                break
            }
        }

        val isConcurrentSupported = chosenBackId != null && chosenFrontId != null
        val activeBackId = chosenBackId ?: fallbackBackId
        val activeFrontId = chosenFrontId ?: fallbackFrontId

        val backChars = activeBackId?.let { runCatching { manager.getCameraCharacteristics(it) }.getOrNull() }
        val frontChars = activeFrontId?.let { runCatching { manager.getCameraCharacteristics(it) }.getOrNull() }

        val unsupportedReason = if (!isConcurrentSupported) {
            when {
                activeBackId == null || activeFrontId == null ->
                    "This device does not expose both front and rear cameras."
                else ->
                    "This device's camera ISP/HAL ($model) does not advertise simultaneous front + rear camera streaming in CameraManager.concurrentCameraIds."
            }
        } else null

        val encoderSupported = detectSupportedEncoderResolutions()
        val backSizes = getOutputSizes(backChars)
        val frontSizes = getOutputSizes(frontChars)

        // Concurrent Camera2 streams generally cap individual sensor streams around 1080p/720p,
        // while GPU compositing can upscale/render up to encoder capability if camera supports at least 720p.
        val maxCameraShortSide = max(
            backSizes.maxOfOrNull { min(it.width, it.height) } ?: 720,
            frontSizes.maxOfOrNull { min(it.width, it.height) } ?: 720
        )

        val supportedResolutions = encoderSupported.filter { opt ->
            when (opt.id) {
                "720p" -> true
                "1080p" -> maxCameraShortSide >= 720
                "1440p" -> isConcurrentSupported && maxCameraShortSide >= 1080
                "2160p" -> isConcurrentSupported && maxCameraShortSide >= 1080
                else -> false
            }
        }.ifEmpty { listOf(standardResolutions[0]) }

        val supportedFps = detectSupportedFps(backChars, frontChars, isConcurrentSupported)

        val backCaptureSize = chooseBestCaptureSize(
            backChars,
            if (isConcurrentSupported) 1920 else 1280,
            if (isConcurrentSupported) 1080 else 720
        )
        val frontCaptureSize = chooseBestCaptureSize(
            frontChars,
            if (isConcurrentSupported) 1280 else 1280,
            if (isConcurrentSupported) 720 else 720
        )

        return CameraCapabilities(
            isConcurrentSupported = isConcurrentSupported,
            unsupportedReason = unsupportedReason,
            backCameraId = activeBackId,
            frontCameraId = activeFrontId,
            backSensorOrientation = backChars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            frontSensorOrientation = frontChars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270,
            hasBackFlash = backChars?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            supportedResolutions = supportedResolutions,
            supportedFps = supportedFps,
            backCaptureSize = backCaptureSize,
            frontCaptureSize = frontCaptureSize,
            deviceModel = model,
            sdkInt = sdkInt
        )
    }

    private fun getOutputSizes(chars: CameraCharacteristics?): List<Size> {
        val map = chars?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return emptyList()
        return map.getOutputSizes(SurfaceTexture::class.java)?.toList() ?: emptyList()
    }

    fun chooseBestCaptureSize(
        chars: CameraCharacteristics?,
        targetLong: Int,
        targetShort: Int
    ): Size {
        val sizes = getOutputSizes(chars)
        if (sizes.isEmpty()) return Size(targetLong, targetShort)

        // Prefer 16:9 landscape sizes near targetLong x targetShort without exceeding targetLong
        // to stay well within concurrent ISP bandwidth limits.
        val targetAspect = targetLong.toFloat() / targetShort.toFloat()
        val candidates = sizes.filter {
            val longSide = max(it.width, it.height)
            val shortSide = min(it.width, it.height)
            longSide <= max(targetLong, 1920) && shortSide >= 480
        }.ifEmpty { sizes }

        return candidates.minWithOrNull(compareBy<Size> { size ->
            val longSide = max(size.width, size.height)
            val shortSide = min(size.width, size.height)
            val aspect = longSide.toFloat() / max(1, shortSide).toFloat()
            val aspectPenalty = kotlin.math.abs(aspect - targetAspect) * 2000f
            val sizePenalty = kotlin.math.abs(longSide - targetLong) + kotlin.math.abs(shortSide - targetShort)
            (aspectPenalty + sizePenalty).toInt()
        }) ?: Size(1280, 720)
    }

    private fun detectSupportedFps(
        backChars: CameraCharacteristics?,
        frontChars: CameraCharacteristics?,
        isConcurrent: Boolean
    ): List<Int> {
        val backRanges = backChars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList()
            ?: emptyList()
        val frontRanges = frontChars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList()
            ?: emptyList()

        val result = mutableListOf(30)
        val backSupports60 = backRanges.any { it.upper >= 60 }
        val frontSupports60 = frontRanges.any { it.upper >= 60 }
        val encoderSupports60 = isVideoEncoderFpsSupported(1080, 1920, 60)

        if (encoderSupports60 && backSupports60 && (!isConcurrent || frontSupports60)) {
            result.add(60)
        }
        return result
    }

    fun chooseBestFpsRange(
        chars: CameraCharacteristics?,
        desiredFps: Int
    ): Range<Int> {
        val ranges = chars?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList()
            ?: return Range(30, 30)

        // Exact fixed range preferred (e.g. [30, 30] or [60, 60])
        val exactFixed = ranges.firstOrNull { it.lower == desiredFps && it.upper == desiredFps }
        if (exactFixed != null) return exactFixed

        // Otherwise variable range reaching desiredFps (e.g. [15, 30] or [30, 60])
        val reachingUpper = ranges
            .filter { it.upper == desiredFps }
            .maxByOrNull { it.lower }
        if (reachingUpper != null) return reachingUpper

        // Fallback to closest 30fps range
        return ranges
            .filter { it.upper <= desiredFps }
            .maxWithOrNull(compareBy<Range<Int>> { it.upper }.thenBy { it.lower })
            ?: ranges.firstOrNull()
            ?: Range(30, 30)
    }

    private fun detectSupportedEncoderResolutions(): List<ResolutionOption> {
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val avcCaps = codecList.codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } }
            .mapNotNull { runCatching { it.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities }.getOrNull() }

        if (avcCaps.isEmpty()) {
            return listOf(standardResolutions[0], standardResolutions[1])
        }

        return standardResolutions.filter { opt ->
            avcCaps.any { caps ->
                caps.isSizeSupported(opt.shortWidth, opt.longHeight) ||
                    caps.isSizeSupported(opt.longHeight, opt.shortWidth)
            }
        }
    }

    private fun isVideoEncoderFpsSupported(width: Int, height: Int, fps: Int): Boolean {
        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val avcCaps = codecList.codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } }
            .mapNotNull { runCatching { it.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities }.getOrNull() }

        return avcCaps.any { caps ->
            caps.areSizeAndRateSupported(width, height, fps.toDouble()) ||
                caps.areSizeAndRateSupported(height, width, fps.toDouble())
        }
    }
}
