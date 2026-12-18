package app.punch.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.graphics.Bitmap
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Punch's hands and eyes on the phone — no root needed.
 *
 * Reads the live screen (buttons/text with coordinates), taps, scrolls,
 * types into the focused field, presses Back/Home and opens apps.
 * Everything here runs only when the user gives a command.
 */
class PunchAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // v0.1 is command-driven; we read the screen on demand, not on events.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---------- Screen reading ----------

    data class UiItem(
        val text: String,
        val className: String,
        val clickable: Boolean,
        val editable: Boolean,
        val bounds: Rect
    ) {
        val centerX: Int get() = bounds.centerX()
        val centerY: Int get() = bounds.centerY()
        fun line(): String =
            "${if (clickable) "Button" else className.substringAfterLast('.')}|$text|$centerX,$centerY"
    }

    /** All visible labelled items on the current screen (max 60). */
    fun uiMap(): List<UiItem> {
        val root = rootInActiveWindow ?: return emptyList()
        val out = mutableListOf<UiItem>()
        collect(root, out)
        return out.take(60)
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<UiItem>) {
        if (out.size >= 80) return
        val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "").trim()
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (label.isNotEmpty() && bounds.width() > 2 && bounds.height() > 2) {
            out.add(
                UiItem(
                    text = label.replace("\n", " ").take(80),
                    className = node.className?.toString() ?: "",
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    bounds = bounds
                )
            )
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collect(it, out) }
        }
    }

    /** Plain text of the current screen, for Gemini screen-vision context. */
    fun screenText(maxChars: Int = 3000): String =
        uiMap().joinToString("\n") { it.line() }.take(maxChars)

    fun currentPackage(): String = rootInActiveWindow?.packageName?.toString() ?: ""

    /** Visible labelled elements as text lines (max [maxItems]). */
    fun readScreenElements(maxItems: Int = 40): String =
        uiMap().take(maxItems).joinToString("\n") { it.line() }

    /**
     * Hybrid observation (Stardive pattern): structured visible
     * buttons/labels first — cheap and fast on slow data. Only when
     * the UI text tree is sparse (< 3 elements) is a compressed
     * screenshot needed (needsVision=true).
     */
    fun buildObservation(goal: String): JSONObject {
        val elements = readScreenElements(maxItems = 40)
        val needsVision = elements.lines().count { it.isNotBlank() } < 3
        return JSONObject()
            .put("goal", goal)
            .put("package", currentPackage())
            .put("needsVision", needsVision)
            .put("elements", elements)
    }

    /**
     * Compressed JPEG screenshot as base64 (API 30+), or null.
     * Blocking up to ~3s — call from a background thread.
     * Only used when buildObservation says needsVision.
     */
    fun captureScreenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val latch = CountDownLatch(1)
        var result: String? = null
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                Executors.newSingleThreadExecutor(),
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hw = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer, screenshot.colorSpace
                            )
                            val bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
                            if (bmp != null) {
                                val scale = 720f / bmp.width.coerceAtLeast(1)
                                val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
                                    bmp, 720, (bmp.height * scale).toInt().coerceAtLeast(1), true
                                ) else bmp
                                val out = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 60, out)
                                result = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                            }
                        } catch (_: Exception) { result = null }
                        latch.countDown()
                    }
                    override fun onFailure(errorCode: Int) { latch.countDown() }
                }
            )
            latch.await(3, TimeUnit.SECONDS)
        } catch (_: Exception) { return null }
        return result
    }

    // ---------- Actions ----------

    fun tap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Tap the first item whose label contains [label] (case-insensitive). */
    fun tapText(label: String): Boolean {
        StatusPillOverlay.show(this, "Tapping $label…")
        val item = uiMap().firstOrNull { it.text.contains(label, ignoreCase = true) }
            ?: return false
        // Prefer the accessibility click when the node itself is clickable.
        val root = rootInActiveWindow
        if (root != null) {
            val nodes = root.findAccessibilityNodeInfosByText(label)
            for (node in nodes) {
                var n: AccessibilityNodeInfo? = node
                while (n != null) {
                    if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return true
                    }
                    n = n.parent
                }
            }
        }
        return tap(item.centerX, item.centerY)
    }

    fun scroll(down: Boolean): Boolean {
        StatusPillOverlay.show(this, if (down) "Scroll niche…" else "Scroll upar…")
        // Try the scrollable node first; fall back to a swipe gesture.
        val root = rootInActiveWindow
        if (root != null && scrollNode(root, down)) return true
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels / 2f
        val fromY = metrics.heightPixels * if (down) 0.75f else 0.30f
        val toY = metrics.heightPixels * if (down) 0.30f else 0.75f
        val path = Path().apply {
            moveTo(x, fromY)
            lineTo(x, toY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun scrollNode(node: AccessibilityNodeInfo, down: Boolean): Boolean {
        if (node.isScrollable) {
            val action = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (node.performAction(action)) return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (scrollNode(child, down)) return true
        }
        return false
    }

    /** Type into the currently focused editable field. */
    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findEditable(root) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findEditable(child)?.let { return it }
        }
        return null
    }

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun notifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun lockScreen(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)

    fun screenshot(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)

    /** Open an app by package name. */
    fun openApp(packageName: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Open any installed launcher app by (partial) name, e.g. "whatsapp", "tally". */
    fun openAppByName(name: String): String? {
        StatusPillOverlay.show(this, "Opening $name…")
        val query = name.trim().lowercase()
        if (query.isEmpty()) return null
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(main, 0)
        val match = apps.firstOrNull {
            it.loadLabel(packageManager).toString().lowercase() == query
        } ?: apps.firstOrNull {
            it.loadLabel(packageManager).toString().lowercase().contains(query)
        } ?: return null
        val label = match.loadLabel(packageManager).toString()
        return if (openApp(match.activityInfo.packageName)) label else null
    }

    companion object {
        @Volatile
        var instance: PunchAccessibilityService? = null
            private set

        val isRunning: Boolean get() = instance != null
    }
}
