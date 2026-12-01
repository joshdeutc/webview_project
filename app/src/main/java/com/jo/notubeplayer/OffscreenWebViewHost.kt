package com.jo.notubeplayer

import android.app.Presentation
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Héberge la PersistentWebView de Messenger dans une vraie fenêtre attachée à une Surface
 * (via VirtualDisplay + Presentation, sans permission SYSTEM_ALERT_WINDOW) dès qu'elle n'est
 * pas affichée dans MainActivity.
 *
 * Sans fenêtre attachée (`isAttachedToWindow == false`), Chromium/Blink met en pause le moteur
 * JS et les WebSockets en arrière-plan, ce qui obligeait à rouvrir l'app pour déclencher les notifs.
 */
class OffscreenWebViewHost(private val serviceContext: Context) {

    companion object {
        private const val TAG = "NTP_HOST"
        // 1080x960 @ 160dpi = 1080x960 CSS px : largeur Desktop complète pour que Messenger
        // affiche toujours la liste des conversations (expéditeur + aperçu) dans le DOM.
        private const val WIDTH = 1080
        private const val HEIGHT = 960
        private const val DENSITY_DPI = 160
    }

    private var drainThread: HandlerThread? = null
    private var drainHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: OffscreenPresentation? = null

    private var overlayWindowManager: WindowManager? = null
    private var overlayContainer: FrameLayout? = null

    var container: FrameLayout? = null
        private set

    var hostContext: Context? = null
        private set

    fun start(): Boolean {
        if (container != null) return true

        if (startVirtualDisplayHost()) {
            return true
        }
        if (startOverlayFallbackHost()) {
            return true
        }
        android.util.Log.w(TAG, "No offscreen window host available; WebView will run detached until Activity attaches")
        return false
    }

    private fun startVirtualDisplayHost(): Boolean {
        return try {
            val thread = HandlerThread("MessengerImageDrain").apply { start() }
            drainThread = thread
            val handler = Handler(thread.looper)
            drainHandler = handler

            val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2)
            // Drainer immédiatement chaque frame pour éviter que la BufferQueue ne bloque le compositeur Chromium
            reader.setOnImageAvailableListener({ r ->
                try {
                    r.acquireLatestImage()?.close()
                } catch (_: Exception) {}
            }, handler)
            imageReader = reader

            val dm = serviceContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            val vd = dm.createVirtualDisplay(
                "NoTubeMessengerBg",
                WIDTH,
                HEIGHT,
                DENSITY_DPI,
                reader.surface,
                flags
            )
            if (vd == null) {
                releaseVirtualDisplayResources()
                return false
            }
            virtualDisplay = vd

            val display = vd.display
            val windowCtx = buildPresentationContext(display)
            val pres = OffscreenPresentation(windowCtx, display)
            pres.show()

            presentation = pres
            container = pres.rootContainer
            hostContext = windowCtx
            android.util.Log.i(TAG, "Offscreen VirtualDisplay + Presentation started (${WIDTH}x${HEIGHT}@${DENSITY_DPI}dpi)")
            true
        } catch (e: Exception) {
            android.util.Log.w(TAG, "VirtualDisplay Presentation failed: ${e.javaClass.simpleName}: ${e.message}")
            releaseVirtualDisplayResources()
            false
        }
    }

    private fun buildPresentationContext(display: Display): Context {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                serviceContext.createWindowContext(
                    display,
                    WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION,
                    null
                )
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                serviceContext.createDisplayContext(display).createWindowContext(
                    WindowManager.LayoutParams.TYPE_PRIVATE_PRESENTATION,
                    null
                )
            }
            else -> {
                serviceContext.createDisplayContext(display)
            }
        }
    }

    private fun startOverlayFallbackHost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(serviceContext)) {
            return false
        }
        return try {
            val wm = serviceContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val root = FrameLayout(serviceContext)
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                1,
                1,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            wm.addView(root, params)
            overlayWindowManager = wm
            overlayContainer = root
            container = root
            hostContext = serviceContext
            android.util.Log.i(TAG, "Offscreen Overlay fallback host started")
            true
        } catch (e: Exception) {
            android.util.Log.w(TAG, "Overlay fallback host failed: ${e.message}")
            false
        }
    }

    fun stop() {
        overlayContainer?.let { view ->
            try {
                view.removeAllViews()
                overlayWindowManager?.removeViewImmediate(view)
            } catch (_: Exception) {}
        }
        overlayContainer = null
        overlayWindowManager = null
        releaseVirtualDisplayResources()
        container = null
        hostContext = null
    }

    private fun releaseVirtualDisplayResources() {
        try {
            presentation?.rootContainer?.removeAllViews()
            presentation?.dismiss()
        } catch (_: Exception) {}
        presentation = null

        try {
            virtualDisplay?.release()
        } catch (_: Exception) {}
        virtualDisplay = null

        try {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        } catch (_: Exception) {}
        imageReader = null

        try {
            drainThread?.quitSafely()
        } catch (_: Exception) {}
        drainThread = null
        drainHandler = null
    }

    private class OffscreenPresentation(
        context: Context,
        display: Display
    ) : Presentation(context, display) {

        val rootContainer: FrameLayout = FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            window?.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            )
            setContentView(rootContainer)
        }
    }
}
