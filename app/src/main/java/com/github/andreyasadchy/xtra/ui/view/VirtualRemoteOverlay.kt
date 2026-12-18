package com.github.andreyasadchy.xtra.ui.view

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.github.andreyasadchy.xtra.R
import com.github.andreyasadchy.xtra.util.prefs

/**
 * Floating touch remote for the Smart TV interface (touchscreen TVs).
 *
 * It stays hidden until the screen is touched, sits in the bottom right
 * corner and hides itself after a few seconds without interaction. The
 * overlay never consumes a touch it does not own: touches outside the remote
 * keep going to the interface under it. Its buttons only inject the same
 * D-pad / OK / Back commands a physical remote sends, so there is no second
 * navigation system.
 */
class VirtualRemoteOverlay(private val activity: Activity) : FrameLayout(activity) {

    private val panel: View =
        LayoutInflater.from(context).inflate(R.layout.view_virtual_remote, this, false)

    private val hideHandler = Handler(Looper.getMainLooper())
    private val repeatHandler = Handler(Looper.getMainLooper())

    private var pressing = false
    private var lastPoke = 0L
    private var repeatKey = 0
    private var animGeneration = 0

    private val hideRunnable = object : Runnable {
        override fun run() {
            // never hide while a button is held
            if (pressing) hideHandler.postDelayed(this, 500L) else hidePanel()
        }
    }

    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (!pressing) return
            sendKey(repeatKey)
            repeatHandler.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        // the physical remote / keyboard navigation never enters the remote itself
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        setBackgroundColor(android.graphics.Color.TRANSPARENT)

        val margin = (16 * resources.displayMetrics.density).toInt()
        addView(
            panel,
            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                setMargins(margin, margin, margin, margin)
            },
        )
        panel.visibility = View.INVISIBLE
        panel.alpha = 0f
        // taps between the buttons belong to the remote, not to what is behind it
        panel.isClickable = true

        bind(R.id.remoteUp, KeyEvent.KEYCODE_DPAD_UP, repeat = true)
        bind(R.id.remoteDown, KeyEvent.KEYCODE_DPAD_DOWN, repeat = true)
        bind(R.id.remoteLeft, KeyEvent.KEYCODE_DPAD_LEFT, repeat = true)
        bind(R.id.remoteRight, KeyEvent.KEYCODE_DPAD_RIGHT, repeat = true)
        bind(R.id.remoteOk, KeyEvent.KEYCODE_DPAD_CENTER, repeat = false)
        bind(R.id.remoteBack, KeyEvent.KEYCODE_BACK, repeat = false)
    }

    /** Position in the event stream before anything is consumed: observes, never swallows. */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (isTouchscreen(ev)) {
            val action = ev.actionMasked
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                val now = SystemClock.uptimeMillis()
                // moves only restart the hide timer (at most once a second), they are not that many posts
                if (action == MotionEvent.ACTION_DOWN || now - lastPoke > 1000L) {
                    lastPoke = now
                    // after this event, so the first tap still reaches what is under the remote
                    post { poke() }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onDetachedFromWindow() {
        hideHandler.removeCallbacksAndMessages(null)
        repeatHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    private fun poke() {
        if (!enabled) {
            hidePanel()
            return
        }
        showPanel()
        hideHandler.removeCallbacks(hideRunnable)
        hideHandler.postDelayed(hideRunnable, timeoutMs)
    }

    private fun showPanel() {
        animGeneration++
        panel.animate().cancel()
        panel.visibility = View.VISIBLE
        panel.animate().alpha(opacity).setDuration(SHOW_DURATION_MS).start()
    }

    private fun hidePanel() {
        val generation = ++animGeneration
        panel.animate().cancel()
        panel.animate().alpha(0f).setDuration(HIDE_DURATION_MS).withEndAction {
            if (generation == animGeneration) panel.visibility = View.INVISIBLE
        }.start()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bind(id: Int, keyCode: Int, repeat: Boolean) {
        panel.findViewById<View>(id)?.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    pressing = true
                    sendKey(keyCode)
                    if (repeat) {
                        repeatKey = keyCode
                        repeatHandler.removeCallbacks(repeatRunnable)
                        repeatHandler.postDelayed(repeatRunnable, REPEAT_DELAY_MS)
                    }
                    poke()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.isPressed = false
                    endPress()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    endPress()
                    true
                }
                else -> true
            }
        }
    }

    private fun endPress() {
        pressing = false
        repeatHandler.removeCallbacks(repeatRunnable)
        poke()
    }

    /**
     * Same commands a physical remote sends. D-pad focus movement is done by the
     * framework inside ViewRootImpl, so when nothing handles the event the focus
     * search is repeated here (identical to the platform behaviour).
     */
    private fun sendKey(keyCode: Int) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            val owner = activity as? androidx.activity.OnBackPressedDispatcherOwner
            if (owner != null) owner.onBackPressedDispatcher.onBackPressed()
            else @Suppress("DEPRECATION") activity.onBackPressed()
            return
        }
        // decorView is the same entry point real remote keys use (views, then the activity)
        val root = activity.window?.decorView ?: return
        val handled = root.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        root.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        if (!handled) moveFocus(keyCode)
    }

    private fun moveFocus(keyCode: Int) {
        val direction = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            else -> return
        }
        val root = activity.window?.decorView ?: return
        val focused = root.findFocus() ?: return
        val next = focused.focusSearch(direction) ?: return
        if (next !== focused) next.requestFocus(direction)
    }

    private fun isTouchscreen(ev: MotionEvent): Boolean =
        ev.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) ||
            ev.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER

    private val enabled: Boolean
        get() = context.prefs().getBoolean(KEY_ENABLED, true)

    private val opacity: Float
        get() = context.prefs().getInt(KEY_OPACITY, DEFAULT_OPACITY).coerceIn(5, 100) / 100f

    private val timeoutMs: Long
        get() = context.prefs().getInt(KEY_TIMEOUT, DEFAULT_TIMEOUT_SECONDS).coerceIn(1, 15) * 1000L

    companion object {
        const val TAG = "virtual_remote_overlay"

        // keys of the TV settings screen (tv_settings_interface.xml), in the app's default prefs
        const val KEY_ENABLED = "virtual_remote_enabled"
        const val KEY_OPACITY = "virtual_remote_opacity"
        const val KEY_TIMEOUT = "virtual_remote_timeout"

        const val DEFAULT_OPACITY = 80
        const val DEFAULT_TIMEOUT_SECONDS = 4

        private const val REPEAT_DELAY_MS = 400L
        private const val REPEAT_INTERVAL_MS = 110L
        private const val SHOW_DURATION_MS = 150L
        private const val HIDE_DURATION_MS = 200L
    }
}

/** Installs the floating remote on every Smart TV activity (mobile never gets it). */
object VirtualRemote {

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (!TvUi.isTv(activity)) return
                val decor = activity.window?.decorView as? ViewGroup ?: return
                if (decor.findViewWithTag<View>(VirtualRemoteOverlay.TAG) != null) return
                val overlay = VirtualRemoteOverlay(activity)
                overlay.tag = VirtualRemoteOverlay.TAG
                decor.addView(
                    overlay,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
