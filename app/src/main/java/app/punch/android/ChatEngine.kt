package app.punch.android

import android.content.Context

/**
 * One brain for the main screen and the floating bubble:
 * offline Hinglish command first, Gemini chat for everything else.
 */
object ChatEngine {

    private val history = mutableListOf<Pair<String, String>>()

    /** Blocking — call from a background thread. */
    fun reply(context: Context, message: String): String {
        val text = message.trim()
        if (text.isEmpty()) return "Kuch bolo ya likho."

        Commands.tryOffline(context, text)?.let { local ->
            remember(text, local)
            return local
        }

        // Hybrid screen-vision (Stardive pattern): visible labels
        // first; a compressed screenshot is attached ONLY when the
        // UI text tree is sparse (needsVision) — saves slow data.
        val lower = text.lowercase()
        val wantsScreen = listOf("screen", "dikha", "kya hai", "padho", "read")
            .any { lower.contains(it) }
        var screenContext = ""
        var imageBase64: String? = null
        val service = PunchAccessibilityService.instance
        if (wantsScreen && service != null) {
            val observation = service.buildObservation(text)
            screenContext = observation.optString("elements")
            if (observation.optBoolean("needsVision")) {
                StatusPillOverlay.show(context, "Screen dekh raha hu…")
                imageBase64 = service.captureScreenshotBase64()
            }
        }

        StatusPillOverlay.show(context, "Soch raha hu…", autoHideMs = 0)
        history.add("user" to text)
        val reply = GeminiClient.chat(
            SecurePrefs.apiKey(context), history, screenContext, imageBase64
        )
        StatusPillOverlay.hide()
        history.add("assistant" to reply)
        trim()
        return reply
    }

    private fun remember(user: String, assistant: String) {
        history.add("user" to user)
        history.add("assistant" to assistant)
        trim()
    }

    private fun trim() {
        while (history.size > 40) history.removeAt(0)
    }
}
