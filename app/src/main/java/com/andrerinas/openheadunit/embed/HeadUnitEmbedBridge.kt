package com.andrerinas.openheadunit.embed

import android.content.Context
import android.os.RemoteCallbackList
import android.util.DisplayMetrics
import android.view.MotionEvent
import android.view.Surface
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.protocol.messages.TouchEvent
import com.andrerinas.openheadunit.aap.protocol.messages.VideoFocusEvent
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.contract.SessionStateIntent
import com.andrerinas.openheadunit.decoder.video.DecoderStopPolicy
import com.andrerinas.openheadunit.decoder.video.VideoDimensions
import com.andrerinas.openheadunit.decoder.video.VideoDimensionsListener
import com.andrerinas.openheadunit.decoder.video.VideoSurfaceKind
import com.andrerinas.openheadunit.input.RemoteTouchPolicy
import com.andrerinas.openheadunit.input.TouchCoordinateMapper
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.HeadUnitScreenConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Coordinates rendering Android Auto video into a Surface hosted by an external launcher
 * (such as Vela Launcher) and forwarding touch events back to the active AA session.
 */
object HeadUnitEmbedBridge {

    private val lock = Any()
    private val scope by lazy { CoroutineScope(Dispatchers.Main.immediate + SupervisorJob()) }
    private val callbacks by lazy { RemoteCallbackList<IHeadUnitEmbedCallback>() }

    @Volatile
    private var callbackRegistered = false

    @Volatile
    private var attachedSurface: Surface? = null

    @Volatile
    private var embedWidth: Int = 0

    @Volatile
    private var embedHeight: Int = 0

    @Volatile
    private var embedDpi: Int = 0

    @Volatile
    private var lastState: String = SessionStateIntent.STATE_DISCONNECTED

    @Volatile
    private var lastTransport: String = "unknown"

    val hasAttachedSurface: Boolean
        get() = attachedSurface?.isValid == true

    private val dimensionsListener = object : VideoDimensionsListener {
        override fun onVideoDimensionsChanged(dimensions: VideoDimensions) {
            if (!dimensions.isCurrent()) return
            notifyVideoSize(dimensions.width, dimensions.height)
        }
    }

    fun attachSurface(
        context: Context,
        surface: Surface?,
        width: Int,
        height: Int,
        densityDpi: Int
    ): Boolean {
        if (surface == null || !surface.isValid || width <= 0 || height <= 0) {
            AppLog.w("HeadUnitEmbedBridge: attachSurface rejected (valid=${surface?.isValid}, ${width}x$height)")
            return false
        }

        val appContext = context.applicationContext
        val component = App.provide(appContext)
        val settings = component.settings
        val videoDecoder = component.videoDecoder
        val commManager = component.commManager

        synchronized(lock) {
            attachedSurface = surface
            embedWidth = width
            embedHeight = height
            embedDpi = densityDpi
        }

        ensureScreenConfigInitialized(appContext, width, height, densityDpi, settings)
        HeadUnitScreenConfig.updateSurfaceDimensions(width, height)

        videoDecoder.dimensionsListener = dimensionsListener
        videoDecoder.setSurface(surface, VideoSurfaceKind.DIRECT_DISPLAY)

        AppLog.i("HeadUnitEmbedBridge: attached embed surface ${width}x$height @ ${densityDpi}dpi")

        when (commManager.connectionState.value) {
            is CommManager.ConnectionState.Connected -> {
                scope.launch { commManager.startHandshake() }
            }
            is CommManager.ConnectionState.HandshakeComplete -> {
                scope.launch { commManager.startReading() }
            }
            is CommManager.ConnectionState.TransportStarted -> {
                commManager.send(VideoFocusEvent(gain = true, unsolicited = true))
            }
            else -> Unit
        }
        videoDecoder.notifyVideoDimensions()
        return true
    }

    fun resizeSurface(context: Context, width: Int, height: Int, densityDpi: Int): Boolean {
        if (width <= 0 || height <= 0 || !hasAttachedSurface) return false
        synchronized(lock) {
            embedWidth = width
            embedHeight = height
            embedDpi = densityDpi
        }
        val appContext = context.applicationContext
        val component = App.provide(appContext)
        ensureScreenConfigInitialized(appContext, width, height, densityDpi, component.settings)
        val moved = HeadUnitScreenConfig.updateSurfaceDimensions(width, height)
        if (moved && component.commManager.isConnected) {
            component.commManager.send(VideoFocusEvent(gain = true, unsolicited = true))
        }
        AppLog.i("HeadUnitEmbedBridge: resized embed surface ${width}x$height (moved=$moved)")
        return true
    }

    fun detachSurface(context: Context) {
        val currentSurface: Surface?
        synchronized(lock) {
            currentSurface = attachedSurface
            attachedSurface = null
            embedWidth = 0
            embedHeight = 0
            embedDpi = 0
        }
        if (currentSurface == null) return

        val appContext = context.applicationContext
        val component = App.provide(appContext)
        if (component.commManager.connectionState.value is CommManager.ConnectionState.TransportStarted) {
            component.commManager.send(VideoFocusEvent(gain = false, unsolicited = false))
        }
        component.videoDecoder.detachSurfaceIfCurrent(
            currentSurface,
            DecoderStopPolicy.REASON_SURFACE_DESTROYED
        )
        AppLog.i("HeadUnitEmbedBridge: detached embed surface")
    }

    fun sendTouch(
        context: Context,
        action: Int,
        actionIndex: Int,
        pointerIds: IntArray?,
        xs: FloatArray?,
        ys: FloatArray?,
        eventTime: Long
    ): Boolean {
        if (pointerIds == null || xs == null || ys == null) return false
        val count = minOf(pointerIds.size, xs.size, ys.size)
        if (count <= 0) return false

        val component = App.provide(context.applicationContext)
        val commManager = component.commManager
        if (!commManager.isConnected) return false

        val videoW = HeadUnitScreenConfig.getNegotiatedWidth()
        val videoH = HeadUnitScreenConfig.getNegotiatedHeight()
        val viewW = embedWidth.toFloat()
        val viewH = embedHeight.toFloat()
        if (videoW <= 0 || videoH <= 0 || viewW <= 0f || viewH <= 0f) return false

        val marginW = HeadUnitScreenConfig.getWidthMargin().toFloat()
        val marginH = HeadUnitScreenConfig.getHeightMargin().toFloat()
        val fitMode = component.settings.videoFitMode
        val mirror = component.settings.hudMirroring

        val pointerData = ArrayList<Triple<Int, Int, Int>>(count)
        for (i in 0 until count) {
            val mapped = TouchCoordinateMapper.map(
                rawX = xs[i],
                rawY = ys[i],
                inputSurfaceWidth = viewW,
                inputSurfaceHeight = viewH,
                negotiatedWidth = videoW,
                negotiatedHeight = videoH,
                marginWidth = marginW,
                marginHeight = marginH,
                fitMode = fitMode,
                hudMirroring = mirror
            )
            pointerData.add(Triple(pointerIds[i], mapped.x, mapped.y))
        }

        val remoteAction = when (action and MotionEvent.ACTION_MASK) {
            MotionEvent.ACTION_DOWN -> RemoteTouchPolicy.Action.DOWN
            MotionEvent.ACTION_MOVE -> RemoteTouchPolicy.Action.MOVE
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> RemoteTouchPolicy.Action.UP
            MotionEvent.ACTION_POINTER_DOWN -> RemoteTouchPolicy.Action.POINTER_DOWN
            MotionEvent.ACTION_POINTER_UP -> RemoteTouchPolicy.Action.POINTER_UP
            else -> return false
        }
        val protoAction = TouchEvent.pointerAction(remoteAction)
        commManager.send(TouchEvent(eventTime, protoAction, actionIndex, pointerData))
        return true
    }

    fun currentSessionState(): String = lastState

    fun registerCallback(callback: IHeadUnitEmbedCallback?) {
        if (callback == null) return
        callbackRegistered = true
        callbacks.register(callback)
        runCatching { callback.onSessionStateChanged(lastState, lastTransport) }
    }

    fun unregisterCallback(callback: IHeadUnitEmbedCallback?) {
        if (callback == null || !callbackRegistered) return
        callbacks.unregister(callback)
    }

    fun notifySessionState(state: String, transport: String) {
        lastState = state
        lastTransport = transport
        if (callbackRegistered) {
            broadcast { cb -> cb.onSessionStateChanged(state, transport) }
        }
    }

    private fun notifyVideoSize(width: Int, height: Int) {
        if (callbackRegistered) {
            broadcast { cb -> cb.onVideoSizeChanged(width, height) }
        }
    }

    private inline fun broadcast(crossinline action: (IHeadUnitEmbedCallback) -> Unit) {
        synchronized(callbacks) {
            val n = callbacks.beginBroadcast()
            try {
                for (i in 0 until n) {
                    runCatching { action(callbacks.getBroadcastItem(i)) }
                }
            } finally {
                callbacks.finishBroadcast()
            }
        }
    }

    private fun ensureScreenConfigInitialized(
        context: Context,
        width: Int,
        height: Int,
        densityDpi: Int,
        settings: com.andrerinas.openheadunit.utils.Settings
    ) {
        val metrics = DisplayMetrics().apply {
            widthPixels = width
            heightPixels = height
            this.densityDpi = if (densityDpi > 0) densityDpi else context.resources.displayMetrics.densityDpi
            density = this.densityDpi / 160f
            scaledDensity = density
        }
        HeadUnitScreenConfig.init(context, metrics, settings)
    }
}
