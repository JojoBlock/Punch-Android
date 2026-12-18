package app.punch.android

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Dynamic-Island-style live status pill (pattern adapted from
 * DanielOu1208/stardive, Apache-2.0 — see README attribution).
 *
 * A tiny top capsule showing what Punch is doing right now
 * ("Opening Instagram…", "Tapping Send…"). Risky steps pause here
 * with Confirm / Cancel buttons instead of running silently.
 * No-ops quietly when "Display over other apps" is not granted.
 */
object StatusPillOverlay {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var container: LinearLayout? = null
    private var statusText: TextView? = null
    private var buttonRow: LinearLayout? = null
    private var hideRunnable: Runnable? = null

    fun canShow(context: Context): Boolean =
        try { Settings.canDrawOverlays(context) } catch (_: Exception) { false }

    /** Show/update the pill; auto-hides after [autoHideMs] (0 = stay). */
    fun show(context: Context, text: String, autoHideMs: Long = 2200) {
        if (!canShow(context)) return
        mainHandler.post {
            ensureView(context) ?: return@post
            buttonRow?.visibility = android.view.View.GONE
            statusText?.text = "🐵 Punch · $text"
            scheduleHide(autoHideMs)
        }
    }

    /**
     * Risk gate: show [text] with Confirm / Cancel on the pill.
     * Returns false when the pill cannot be shown (no overlay
     * permission) so the caller can refuse the risky step instead.
     */
    fun confirm(
        context: Context,
        text: String,
        onConfirm: () -> Unit,
        onCancel: () -> Unit = {}
    ): Boolean {
        if (!canShow(context)) return false
        mainHandler.post {
            ensureView(context) ?: run { onCancel(); return@post }
            statusText?.text = "🐵 Punch · $text"
            buttonRow?.let { row ->
                row.removeAllViews()
                row.addView(pillButton(context, "Confirm karo", "#245ED5") {
                    hideNow(); onConfirm()
                })
                row.addView(pillButton(context, "Cancel", "#3A3F4B") {
                    hideNow(); onCancel()
                })
                row.visibility = android.view.View.VISIBLE
            }
            scheduleHide(20000) { onCancel() }
        }
        return true
    }

    fun hide() {
        mainHandler.post { hideNow() }
    }

    // ---------- internals (main thread only) ----------

    private fun pillButton(
        context: Context, label: String, color: String, onClick: () -> Unit
    ): Button = Button(context).apply {
        text = label
        textSize = 12f
        setTextColor(Color.WHITE)
        isAllCaps = false
        background = GradientDrawable().apply {
            setColor(Color.parseColor(color))
            cornerRadius = 999f
        }
        setPadding(28, 6, 28, 6)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(8, 6, 8, 10) }
        setOnClickListener { onClick() }
    }

    private fun ensureView(context: Context): LinearLayout? {
        container?.let { return it }
        return try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val bg = GradientDrawable().apply {
                setColor(Color.parseColor("#E6151B28"))
                cornerRadius = 64f
                setStroke(2, Color.parseColor("#245ED5"))
            }
            val label = TextView(context).apply {
                setTextColor(Color.WHITE)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(36, 18, 36, 18)
            }
            val buttons = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                visibility = android.view.View.GONE
            }
            val box = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = bg
                gravity = Gravity.CENTER_HORIZONTAL
                addView(label)
                addView(buttons)
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 48
            }
            wm.addView(box, params)
            container = box
            statusText = label
            buttonRow = buttons
            box
        } catch (_: Exception) {
            container = null; statusText = null; buttonRow = null
            null
        }
    }

    private fun scheduleHide(delayMs: Long, onTimeout: (() -> Unit)? = null) {
        hideRunnable?.let { mainHandler.removeCallbacks(it) }
        hideRunnable = null
        if (delayMs <= 0) return
        val r = Runnable { hideNow(); onTimeout?.invoke() }
        hideRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun hideNow() {
        hideRunnable?.let { mainHandler.removeCallbacks(it) }
        hideRunnable = null
        val box = container ?: return
        try {
            val wm = box.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(box)
        } catch (_: Exception) { /* already gone */ }
        container = null
        statusText = null
        buttonRow = null
    }
}

/** Same risk words as Punch PC's risk-gate. */
object RiskGate {
    private val RISKY = Regex(
        """\b(send|submit|delete|remove|trash|erase|uninstall|pay|buy|purchase|checkout|transfer|bank|password|passcode|otp|pin|publish|post now|bhejo|bhej do|hatao|mitao)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isRisky(text: String): Boolean = RISKY.containsMatchIn(text)
}
