package com.dualcreator.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class DualLayoutMode {
    PIP,
    SPLIT;

    companion object {
        fun fromString(value: String?): DualLayoutMode =
            if (value.equals("split", ignoreCase = true)) SPLIT else PIP
    }
}

data class RendererLayoutState(
    val layoutMode: DualLayoutMode = DualLayoutMode.PIP,
    val swapped: Boolean = false,
    val pipX: Float = 0.62f,
    val pipY: Float = 0.08f,
    val pipW: Float = 0.32f,
    val pipH: Float = 0.28f,
    val displayRotationDegrees: Int = 0,
    val outputWidth: Int = 1080,
    val outputHeight: Int = 1920,
    val backSensorOrientation: Int = 90,
    val frontSensorOrientation: Int = 270,
    val backCaptureWidth: Int = 1920,
    val backCaptureHeight: Int = 1080,
    val frontCaptureWidth: Int = 1280,
    val frontCaptureHeight: Int = 720,
    val hasFrontCamera: Boolean = true,
    val hasBackCamera: Boolean = true,
    val mirrorFront: Boolean = true
)

class DualCameraGlRenderer(
    private val previewSurfaceTexture: SurfaceTexture,
    initialLayout: RendererLayoutState
) {
    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142

        private const val VERTEX_SHADER = """
            attribute vec2 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uStMatrix;
            uniform vec2 uCropScale;
            uniform float uMirrorX;
            uniform int uRotationCw;
            varying vec2 vQuadUv;
            varying vec2 vCamTexCoord;

            void main() {
                vec2 uv = aTexCoord;
                vQuadUv = uv;
                uv = (uv - 0.5) * uCropScale + 0.5;
                if (uMirrorX > 0.5) {
                    uv.x = 1.0 - uv.x;
                }
                vec2 rotUv = uv;
                if (uRotationCw == 90) {
                    rotUv = vec2(1.0 - uv.y, uv.x);
                } else if (uRotationCw == 180) {
                    rotUv = vec2(1.0 - uv.x, 1.0 - uv.y);
                } else if (uRotationCw == 270) {
                    rotUv = vec2(uv.y, 1.0 - uv.x);
                }
                vCamTexCoord = (uStMatrix * vec4(rotUv, 0.0, 1.0)).xy;
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexture;
            uniform vec2 uRectSizePx;
            uniform float uCornerRadiusPx;
            uniform float uBorderWidthPx;
            uniform vec4 uBorderColor;
            varying vec2 vQuadUv;
            varying vec2 vCamTexCoord;

            float roundedBoxSdf(vec2 p, vec2 halfSize, float radius) {
                vec2 q = abs(p) - halfSize + vec2(radius);
                return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
            }

            void main() {
                vec4 texColor = texture2D(uTexture, vCamTexCoord);
                if (uCornerRadiusPx <= 0.5 && uBorderWidthPx <= 0.1) {
                    gl_FragColor = texColor;
                    return;
                }
                vec2 pixelPos = (vQuadUv - 0.5) * uRectSizePx;
                vec2 halfSize = 0.5 * uRectSizePx;
                float dist = roundedBoxSdf(pixelPos, halfSize, uCornerRadiusPx);
                float alpha = 1.0 - smoothstep(-1.0, 1.0, dist);
                if (alpha <= 0.001) {
                    discard;
                }
                vec4 outColor = texColor;
                if (uBorderWidthPx > 0.1) {
                    float innerAlpha = 1.0 - smoothstep(-uBorderWidthPx - 1.0, -uBorderWidthPx + 1.0, dist);
                    float borderMix = clamp(1.0 - innerAlpha, 0.0, 1.0);
                    outColor = mix(texColor, uBorderColor, borderMix * uBorderColor.a);
                }
                gl_FragColor = vec4(outColor.rgb, outColor.a * alpha);
            }
        """

        private val QUAD_POSITIONS = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )

        private val QUAD_TEX_COORDS = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )
    }

    private val glThread = HandlerThread("DualCamGlThread").apply { start() }
    val glHandler = Handler(glThread.looper)

    @Volatile
    private var layoutState: RendererLayoutState = initialLayout

    @Volatile
    private var released = false

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var previewEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var encoderEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var program = 0
    private var aPositionLoc = -1
    private var aTexCoordLoc = -1
    private var uStMatrixLoc = -1
    private var uCropScaleLoc = -1
    private var uMirrorXLoc = -1
    private var uRotationCwLoc = -1
    private var uTextureLoc = -1
    private var uRectSizePxLoc = -1
    private var uCornerRadiusPxLoc = -1
    private var uBorderWidthPxLoc = -1
    private var uBorderColorLoc = -1

    private val posBuffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD_POSITIONS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(QUAD_POSITIONS); position(0) }

    private val texBuffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD_TEX_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(QUAD_TEX_COORDS); position(0) }

    private var backOesTexId = 0
    private var frontOesTexId = 0

    var backSurfaceTexture: SurfaceTexture? = null
        private set
    var frontSurfaceTexture: SurfaceTexture? = null
        private set

    private val backStMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val frontStMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    private var backFrameAvailable = false
    private var frontFrameAvailable = false
    private var backHasFirstFrame = false
    private var frontHasFirstFrame = false
    private var renderScheduled = false

    private var encoderTimestampProvider: (() -> Long?)? = null
    private var targetFps: Int = 30
    private var lastEncodedPtsNs: Long = -1L

    fun initialize(onReady: () -> Unit) {
        glHandler.post {
            if (released) return@post
            initEgl()
            initGl()
            initCameraTextures()
            onReady()
        }
    }

    fun updateLayout(transform: (RendererLayoutState) -> RendererLayoutState) {
        val updated = transform(layoutState)
        val sizeChanged = updated.outputWidth != layoutState.outputWidth ||
            updated.outputHeight != layoutState.outputHeight
        layoutState = updated
        glHandler.post {
            if (released) return@post
            if (sizeChanged) {
                recreatePreviewSurface()
            }
            scheduleRender()
        }
    }

    fun attachEncoderSurface(
        surface: Surface,
        fps: Int,
        timestampProvider: () -> Long?
    ) {
        glHandler.post {
            if (released) return@post
            detachEncoderSurfaceInternal()
            targetFps = max(15, fps)
            lastEncodedPtsNs = -1L
            encoderTimestampProvider = timestampProvider
            val attribList = intArrayOf(EGL14.EGL_NONE)
            encoderEglSurface = EGL14.eglCreateWindowSurface(
                eglDisplay,
                eglConfig,
                surface,
                attribList,
                0
            )
            scheduleRender()
        }
    }

    fun detachEncoderSurface(onDetached: (() -> Unit)? = null) {
        glHandler.post {
            detachEncoderSurfaceInternal()
            onDetached?.invoke()
        }
    }

    private fun detachEncoderSurfaceInternal() {
        encoderTimestampProvider = null
        if (encoderEglSurface != EGL14.EGL_NO_SURFACE) {
            if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)
            }
            EGL14.eglDestroySurface(eglDisplay, encoderEglSurface)
            encoderEglSurface = EGL14.EGL_NO_SURFACE
        }
    }

    fun release() {
        if (released) return
        released = true
        glHandler.post {
            detachEncoderSurfaceInternal()
            backSurfaceTexture?.setOnFrameAvailableListener(null)
            frontSurfaceTexture?.setOnFrameAvailableListener(null)
            backSurfaceTexture?.release()
            frontSurfaceTexture?.release()
            backSurfaceTexture = null
            frontSurfaceTexture = null

            if (backOesTexId != 0 || frontOesTexId != 0) {
                GLES20.glDeleteTextures(2, intArrayOf(backOesTexId, frontOesTexId), 0)
                backOesTexId = 0
                frontOesTexId = 0
            }
            if (program != 0) {
                GLES20.glDeleteProgram(program)
                program = 0
            }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    eglDisplay,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, previewEglSurface)
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(eglDisplay, eglContext)
                }
                EGL14.eglTerminate(eglDisplay)
            }
            previewEglSurface = EGL14.EGL_NO_SURFACE
            eglContext = EGL14.EGL_NO_CONTEXT
            eglDisplay = EGL14.EGL_NO_DISPLAY
            glThread.quitSafely()
        }
    }

    private fun initEgl() {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
            throw IllegalStateException("Unable to initialize EGL14")
        }

        val attribList = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, configs.size, numConfigs, 0) ||
            numConfigs[0] <= 0
        ) {
            throw IllegalStateException("Unable to find RGB888+recordable EGLConfig")
        }
        eglConfig = configs[0]

        val ctxAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            throw IllegalStateException("Failed to create EGLContext")
        }

        recreatePreviewSurface()
    }

    private fun recreatePreviewSurface() {
        val state = layoutState
        previewSurfaceTexture.setDefaultBufferSize(state.outputWidth, state.outputHeight)
        if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(
                eglDisplay,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT
            )
            EGL14.eglDestroySurface(eglDisplay, previewEglSurface)
        }
        val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
        previewEglSurface = EGL14.eglCreateWindowSurface(
            eglDisplay,
            eglConfig,
            previewSurfaceTexture,
            surfaceAttribs,
            0
        )
        EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)
    }

    private fun initGl() {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vertexShader)
            GLES20.glAttachShader(prog, fragmentShader)
            GLES20.glLinkProgram(prog)
            val linkStatus = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
            if (linkStatus[0] != GLES20.GL_TRUE) {
                val log = GLES20.glGetProgramInfoLog(prog)
                GLES20.glDeleteProgram(prog)
                throw IllegalStateException("Could not link GL program: $log")
            }
        }
        GLES20.glDeleteShader(vertexShader)
        GLES20.glDeleteShader(fragmentShader)

        aPositionLoc = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(program, "aTexCoord")
        uStMatrixLoc = GLES20.glGetUniformLocation(program, "uStMatrix")
        uCropScaleLoc = GLES20.glGetUniformLocation(program, "uCropScale")
        uMirrorXLoc = GLES20.glGetUniformLocation(program, "uMirrorX")
        uRotationCwLoc = GLES20.glGetUniformLocation(program, "uRotationCw")
        uTextureLoc = GLES20.glGetUniformLocation(program, "uTexture")
        uRectSizePxLoc = GLES20.glGetUniformLocation(program, "uRectSizePx")
        uCornerRadiusPxLoc = GLES20.glGetUniformLocation(program, "uCornerRadiusPx")
        uBorderWidthPxLoc = GLES20.glGetUniformLocation(program, "uBorderWidthPx")
        uBorderColorLoc = GLES20.glGetUniformLocation(program, "uBorderColor")
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Could not compile shader $type: $log")
        }
        return shader
    }

    private fun initCameraTextures() {
        val texIds = IntArray(2)
        GLES20.glGenTextures(2, texIds, 0)
        backOesTexId = texIds[0]
        frontOesTexId = texIds[1]

        for (id in texIds) {
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id)
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MIN_FILTER,
                GLES20.GL_LINEAR
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_MAG_FILTER,
                GLES20.GL_LINEAR
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_S,
                GLES20.GL_CLAMP_TO_EDGE
            )
            GLES20.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
                GLES20.GL_TEXTURE_WRAP_T,
                GLES20.GL_CLAMP_TO_EDGE
            )
        }

        val state = layoutState
        backSurfaceTexture = SurfaceTexture(backOesTexId).apply {
            setDefaultBufferSize(state.backCaptureWidth, state.backCaptureHeight)
            setOnFrameAvailableListener({
                backFrameAvailable = true
                backHasFirstFrame = true
                scheduleRender()
            }, glHandler)
        }

        frontSurfaceTexture = SurfaceTexture(frontOesTexId).apply {
            setDefaultBufferSize(state.frontCaptureWidth, state.frontCaptureHeight)
            setOnFrameAvailableListener({
                frontFrameAvailable = true
                frontHasFirstFrame = true
                scheduleRender()
            }, glHandler)
        }
    }

    private fun scheduleRender() {
        if (released || renderScheduled) return
        renderScheduled = true
        glHandler.post {
            renderScheduled = false
            if (!released) {
                renderFrame()
            }
        }
    }

    private fun renderFrame() {
        if (released || eglDisplay == EGL14.EGL_NO_DISPLAY) return

        // Update both textures so preview & encoder stay locked to latest camera buffers
        if (backFrameAvailable) {
            runCatching {
                backSurfaceTexture?.updateTexImage()
                backSurfaceTexture?.getTransformMatrix(backStMatrix)
            }
            backFrameAvailable = false
        }
        if (frontFrameAvailable) {
            runCatching {
                frontSurfaceTexture?.updateTexImage()
                frontSurfaceTexture?.getTransformMatrix(frontStMatrix)
            }
            frontFrameAvailable = false
        }

        val state = layoutState

        // 1. Render to Flutter preview texture
        if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
            if (EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)) {
                drawComposition(state)
                EGL14.eglSwapBuffers(eglDisplay, previewEglSurface)
            }
        }

        // 2. Render to MediaCodec encoder surface (if actively recording and not paused)
        val encSurface = encoderEglSurface
        val tsProvider = encoderTimestampProvider
        if (encSurface != EGL14.EGL_NO_SURFACE && tsProvider != null) {
            val ptsNs = tsProvider()
            if (ptsNs != null) {
                val minStepNs = (1_000_000_000L / targetFps) * 75L / 100L
                if (lastEncodedPtsNs < 0L || ptsNs - lastEncodedPtsNs >= minStepNs) {
                    val monotonicPtsNs = max(ptsNs, lastEncodedPtsNs + 1_000_000L)
                    if (EGL14.eglMakeCurrent(eglDisplay, encSurface, encSurface, eglContext)) {
                        drawComposition(state)
                        EGLExt.eglPresentationTimeANDROID(eglDisplay, encSurface, monotonicPtsNs)
                        EGL14.eglSwapBuffers(eglDisplay, encSurface)
                        lastEncodedPtsNs = monotonicPtsNs
                    }
                }
            }
        }
    }

    private fun drawComposition(state: RendererLayoutState) {
        val outW = state.outputWidth
        val outH = state.outputHeight

        GLES20.glViewport(0, 0, outW, outH)
        GLES20.glClearColor(0.04f, 0.043f, 0.059f, 1.0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        GLES20.glUseProgram(program)
        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, posBuffer)
        GLES20.glEnableVertexAttribArray(aTexCoordLoc)
        GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texBuffer)

        val primaryIsFront = state.swapped

        if (state.layoutMode == DualLayoutMode.PIP || !state.hasFrontCamera || !state.hasBackCamera) {
            // Draw primary full screen
            drawCameraViewport(
                isFront = if (!state.hasFrontCamera) false else if (!state.hasBackCamera) true else primaryIsFront,
                vx = 0,
                vy = 0,
                vw = outW,
                vh = outH,
                cornerRadiusPx = 0f,
                borderWidthPx = 0f,
                state = state
            )

            // Draw floating PiP window if both cameras are active
            if (state.hasFrontCamera && state.hasBackCamera) {
                val vw = (state.pipW * outW).roundToInt().coerceIn(80, outW)
                val vh = (state.pipH * outH).roundToInt().coerceIn(80, outH)
                val vx = (state.pipX * outW).roundToInt().coerceIn(0, max(0, outW - vw))
                val vy = (outH - (state.pipY * outH).roundToInt() - vh).coerceIn(0, max(0, outH - vh))
                val radiusPx = min(vw, vh) * 0.09f
                val borderPx = max(2.5f, min(outW, outH) * 0.0035f)

                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                drawCameraViewport(
                    isFront = !primaryIsFront,
                    vx = vx,
                    vy = vy,
                    vw = vw,
                    vh = vh,
                    cornerRadiusPx = radiusPx,
                    borderWidthPx = borderPx,
                    state = state
                )
                GLES20.glDisable(GLES20.GL_BLEND)
            }
        } else {
            // SPLIT SCREEN MODE: Top/Bottom in Portrait, Left/Right in Landscape
            val isPortrait = outH >= outW
            val gapPx = max(4, (min(outW, outH) * 0.004f).roundToInt())
            if (isPortrait) {
                val halfH = (outH - gapPx) / 2
                val topY = outH - halfH
                // Top half
                drawCameraViewport(
                    isFront = !primaryIsFront,
                    vx = 0,
                    vy = topY,
                    vw = outW,
                    vh = halfH,
                    cornerRadiusPx = 0f,
                    borderWidthPx = 0f,
                    state = state
                )
                // Bottom half
                drawCameraViewport(
                    isFront = primaryIsFront,
                    vx = 0,
                    vy = 0,
                    vw = outW,
                    vh = halfH,
                    cornerRadiusPx = 0f,
                    borderWidthPx = 0f,
                    state = state
                )
            } else {
                val halfW = (outW - gapPx) / 2
                // Left half
                drawCameraViewport(
                    isFront = !primaryIsFront,
                    vx = 0,
                    vy = 0,
                    vw = halfW,
                    vh = outH,
                    cornerRadiusPx = 0f,
                    borderWidthPx = 0f,
                    state = state
                )
                // Right half
                drawCameraViewport(
                    isFront = primaryIsFront,
                    vx = halfW + gapPx,
                    vy = 0,
                    vw = outW - halfW - gapPx,
                    vh = outH,
                    cornerRadiusPx = 0f,
                    borderWidthPx = 0f,
                    state = state
                )
            }
        }

        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTexCoordLoc)
    }

    private fun drawCameraViewport(
        isFront: Boolean,
        vx: Int,
        vy: Int,
        vw: Int,
        vh: Int,
        cornerRadiusPx: Float,
        borderWidthPx: Float,
        state: RendererLayoutState
    ) {
        if (vw <= 0 || vh <= 0) return
        val hasFrame = if (isFront) frontHasFirstFrame else backHasFirstFrame
        if (!hasFrame) return

        GLES20.glViewport(vx, vy, vw, vh)

        val texId = if (isFront) frontOesTexId else backOesTexId
        val stMatrix = if (isFront) frontStMatrix else backStMatrix
        val captureW = if (isFront) state.frontCaptureWidth else state.backCaptureWidth
        val captureH = if (isFront) state.frontCaptureHeight else state.backCaptureHeight

        val cwRotation = if (isFront) {
            (state.frontSensorOrientation + state.displayRotationDegrees) % 360
        } else {
            (state.backSensorOrientation - state.displayRotationDegrees + 360) % 360
        }

        val orientedW = if (cwRotation == 90 || cwRotation == 270) captureH else captureW
        val orientedH = if (cwRotation == 90 || cwRotation == 270) captureW else captureH

        val camAspect = orientedW.toFloat() / max(1, orientedH).toFloat()
        val viewAspect = vw.toFloat() / max(1, vh).toFloat()

        val scaleX: Float
        val scaleY: Float
        if (camAspect > viewAspect) {
            scaleX = viewAspect / camAspect
            scaleY = 1.0f
        } else {
            scaleX = 1.0f
            scaleY = camAspect / viewAspect
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId)
        GLES20.glUniform1i(uTextureLoc, 0)
        GLES20.glUniformMatrix4fv(uStMatrixLoc, 1, false, stMatrix, 0)
        GLES20.glUniform2f(uCropScaleLoc, scaleX, scaleY)
        GLES20.glUniform1f(uMirrorXLoc, if (isFront && state.mirrorFront) 1.0f else 0.0f)
        GLES20.glUniform1i(uRotationCwLoc, cwRotation)
        GLES20.glUniform2f(uRectSizePxLoc, vw.toFloat(), vh.toFloat())
        GLES20.glUniform1f(uCornerRadiusPxLoc, cornerRadiusPx)
        GLES20.glUniform1f(uBorderWidthPxLoc, borderWidthPx)
        GLES20.glUniform4f(uBorderColorLoc, 1.0f, 1.0f, 1.0f, 0.85f)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
}
