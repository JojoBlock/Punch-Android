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

        // Screen-vision: include the live screen when asked about it.
        val lower = text.lowercase()
        val wantsScreen = listOf("screen", "dikha", "kya hai", "padho", "read")
            .any { lower.contains(it) }
        val screenContext = if (wantsScreen) {
            PunchAccessibilityService.instance?.screenText() ?: ""
        } else ""

        history.add("user" to text)
        val reply = GeminiClient.chat(SecurePrefs.apiKey(context), history, screenContext)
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
