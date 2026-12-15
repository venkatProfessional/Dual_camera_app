package com.dualcreator.camera

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.concurrent.Executors

class MainActivity : FlutterActivity() {
    companion object {
        private const val METHOD_CHANNEL = "com.dualcreator.camera/methods"
        private const val EVENT_CHANNEL = "com.dualcreator.camera/events"
        private const val PERMISSION_REQUEST_CODE = 9001
    }

    private var cameraController: DualCameraController? = null
    private var eventSink: EventChannel.EventSink? = null
    private var pendingPermissionResult: MethodChannel.Result? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        val controller = DualCameraController(
            context = applicationContext,
            textureRegistry = flutterEngine.renderer
        ) { event ->
            mainHandler.post {
                eventSink?.success(event)
            }
        }
        cameraController = controller

        EventChannel(flutterEngine.dartExecutor.binaryMessenger, EVENT_CHANNEL)
            .setStreamHandler(object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                    eventSink = events
                }

                override fun onCancel(arguments: Any?) {
                    eventSink = null
                }
            })

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, METHOD_CHANNEL)
            .setMethodCallHandler { call, result ->
                handleMethodCall(call, result)
            }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val rotDeg = getDisplayRotationDegrees()
        val isPortrait = newConfig.orientation != Configuration.ORIENTATION_LANDSCAPE
        cameraController?.updateLayout(
            mode = null,
            swappedCam = null,
            x = null,
            y = null,
            w = null,
            h = null,
            displayRotationDeg = rotDeg,
            mirrorFront = null
        )
        eventSink?.success(
            mapOf(
                "type" to "orientationChanged",
                "displayRotationDegrees" to rotDeg,
                "isPortrait" to isPortrait
            )
        )
    }

    private fun handleMethodCall(call: MethodCall, result: MethodChannel.Result) {
        val controller = cameraController
        if (controller == null) {
            result.error("NO_CONTROLLER", "Camera controller unavailable", null)
            return
        }

        when (call.method) {
            "checkPermissions" -> {
                result.success(buildPermissionStatus())
            }
            "requestPermissions" -> {
                requestRequiredPermissions(result)
            }
            "openAppSettings" -> {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
                result.success(true)
            }
            "checkCapabilities" -> {
                ioExecutor.execute {
                    val caps = controller.detectCapabilities()
                    mainHandler.post { result.success(caps.toMap()) }
                }
            }
            "startPreview" -> {
                if (!hasCameraPermission()) {
                    result.error("PERMISSION_DENIED", "Camera permission not granted", null)
                    return
                }
                val resolutionId = call.argument<String>("resolutionId") ?: "1080p"
                val fps = call.argument<Int>("fps") ?: 30
                val portrait = call.argument<Boolean>("portrait") ?: isActivityPortrait()
                val allowSingleFallback = call.argument<Boolean>("allowSingleFallback") ?: true
                val rotDeg = getDisplayRotationDegrees()

                controller.startPreview(
                    resolutionId = resolutionId,
                    fps = fps,
                    portrait = portrait,
                    displayRotationDeg = rotDeg,
                    allowSingleFallback = allowSingleFallback
                ) { res ->
                    res.onSuccess { data ->
                        result.success(data)
                    }.onFailure { err ->
                        result.error("START_PREVIEW_FAILED", err.message, null)
                    }
                }
            }
            "stopPreview" -> {
                controller.stopCamerasOnly()
                result.success(true)
            }
            "updateLayout" -> {
                val mode = call.argument<String>("layoutMode")
                val swapped = call.argument<Boolean>("swapped")
                val x = call.argument<Double>("pipX")?.toFloat()
                val y = call.argument<Double>("pipY")?.toFloat()
                val w = call.argument<Double>("pipW")?.toFloat()
                val h = call.argument<Double>("pipH")?.toFloat()
                val mirrorFront = call.argument<Boolean>("mirrorFront")
                controller.updateLayout(
                    mode = mode,
                    swappedCam = swapped,
                    x = x,
                    y = y,
                    w = w,
                    h = h,
                    displayRotationDeg = getDisplayRotationDegrees(),
                    mirrorFront = mirrorFront
                )
                result.success(true)
            }
            "updateStreamConfig" -> {
                val resolutionId = call.argument<String>("resolutionId")
                val fps = call.argument<Int>("fps")
                val portrait = call.argument<Boolean>("portrait")
                try {
                    val updated = controller.updateStreamConfig(
                        resolutionId = resolutionId,
                        fps = fps,
                        portrait = portrait,
                        displayRotationDeg = getDisplayRotationDegrees()
                    )
                    result.success(updated)
                } catch (e: Exception) {
                    result.error("STREAM_CONFIG_ERROR", e.message, null)
                }
            }
            "setOrientationMode" -> {
                val mode = call.argument<String>("mode") ?: "auto"
                requestedOrientation = when (mode) {
                    "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    else -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                }
                result.success(getDisplayRotationDegrees())
            }
            "setTorch" -> {
                val enabled = call.argument<Boolean>("enabled") ?: false
                result.success(controller.setTorch(enabled))
            }
            "setAudioMuted" -> {
                val muted = call.argument<Boolean>("muted") ?: false
                result.success(controller.setAudioMuted(muted))
            }
            "focusAt" -> {
                val x = call.argument<Double>("x")?.toFloat() ?: 0.5f
                val y = call.argument<Double>("y")?.toFloat() ?: 0.5f
                controller.focusAt(x, y)
                result.success(true)
            }
            "startRecording" -> {
                val hasAudio = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                ioExecutor.execute {
                    try {
                        controller.startRecording(enableAudio = hasAudio)
                        mainHandler.post { result.success(true) }
                    } catch (e: Exception) {
                        mainHandler.post {
                            result.error("RECORD_START_ERROR", e.message, null)
                        }
                    }
                }
            }
            "pauseRecording" -> {
                controller.pauseRecording()
                result.success(true)
            }
            "resumeRecording" -> {
                controller.resumeRecording()
                result.success(true)
            }
            "stopRecording" -> {
                ioExecutor.execute {
                    try {
                        val recorded = controller.stopRecording()
                        if (recorded == null) {
                            mainHandler.post {
                                result.error("RECORD_STOP_EMPTY", "Recording produced no output", null)
                            }
                            return@execute
                        }
                        val saved = MediaStoreGalleryManager.saveVideoToGallery(applicationContext, recorded)
                        mainHandler.post { result.success(saved.toMap()) }
                    } catch (e: Exception) {
                        mainHandler.post {
                            result.error("SAVE_FAILED", e.message, null)
                        }
                    }
                }
            }
            "getGalleryVideos" -> {
                ioExecutor.execute {
                    try {
                        val videos = MediaStoreGalleryManager.listGalleryVideos(applicationContext)
                        mainHandler.post { result.success(videos.map { it.toMap() }) }
                    } catch (e: Exception) {
                        mainHandler.post {
                            result.error("GALLERY_LIST_ERROR", e.message, null)
                        }
                    }
                }
            }
            "deleteGalleryVideo" -> {
                val uri = call.argument<String>("uri")
                if (uri.isNullOrBlank()) {
                    result.error("INVALID_URI", "Missing uri", null)
                    return
                }
                ioExecutor.execute {
                    val deleted = MediaStoreGalleryManager.deleteGalleryVideo(applicationContext, uri)
                    mainHandler.post { result.success(deleted) }
                }
            }
            "shareVideo" -> {
                val uri = call.argument<String>("uri")
                if (uri.isNullOrBlank()) {
                    result.error("INVALID_URI", "Missing uri", null)
                    return
                }
                MediaStoreGalleryManager.shareVideo(this, uri)
                result.success(true)
            }
            else -> result.notImplemented()
        }
    }

    private fun requiredPermissions(): Array<String> {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        return perms.toTypedArray()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun buildPermissionStatus(): Map<String, Boolean> {
        val camera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val audio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val storage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return mapOf(
            "camera" to camera,
            "audio" to audio,
            "storage" to storage,
            "notifications" to notifications,
            "allRequired" to (camera && audio)
        )
    }

    private fun requestRequiredPermissions(result: MethodChannel.Result) {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            result.success(buildPermissionStatus())
            return
        }
        pendingPermissionResult?.error("CANCELLED", "Superseded by another permission request", null)
        pendingPermissionResult = result
        ActivityCompat.requestPermissions(this, missing.toTypedArray(), PERMISSION_REQUEST_CODE)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            pendingPermissionResult?.success(buildPermissionStatus())
            pendingPermissionResult = null
        }
    }

    private fun isActivityPortrait(): Boolean {
        return resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    }

    @Suppress("DEPRECATION")
    private fun getDisplayRotationDegrees(): Int {
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_0
        } else {
            windowManager.defaultDisplay.rotation
        }
        return when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    override fun onDestroy() {
        cameraController?.dispose()
        cameraController = null
        ioExecutor.shutdown()
        super.onDestroy()
    }
}
