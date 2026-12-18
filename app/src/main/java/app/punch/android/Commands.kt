package app.punch.android

import android.content.Context
import android.media.AudioManager

/**
 * Offline Hinglish commands — no internet, no API, instant.
 * Returns a reply string when the command was handled locally, else null
 * (meaning: hand it to Gemini chat).
 */
object Commands {

    private val KNOWN_APPS = mapOf(
        "whatsapp" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "brave" to "com.brave.browser",
        "telegram" to "org.telegram.messenger",
        "instagram" to "com.instagram.android",
        "facebook" to "com.facebook.katana",
        "pinterest" to "com.pinterest",
        "gmail" to "com.google.android.gm",
        "canva" to "com.canva.editor",
        "maps" to "com.google.android.apps.maps",
        "drive" to "com.google.android.apps.docs",
        "photos" to "com.google.android.apps.photos",
        "play store" to "com.android.vending",
        "settings" to "com.android.settings"
    )

    fun tryOffline(context: Context, raw: String): String? {
        val text = raw.trim().lowercase().trimEnd('.', '!', '?')
        if (text.isEmpty()) return null
        val service = PunchAccessibilityService.instance

        // Greetings — instant, friendly.
        if (text in setOf("hi", "hello", "hey", "namaste", "hii", "hola")) {
            return "Hello Aarif! Batao kya kaam karna hai?"
        }

        // Navigation
        when (text) {
            "back", "peeche", "peeche jao", "wapas", "wapas jao" ->
                return if (service?.back() == true) "Back ho gaya." else needService()
            "home", "ghar", "home jao", "home screen" ->
                return if (service?.home() == true) "Home screen aa gayi." else needService()
            "recents", "recent apps" ->
                return if (service?.recents() == true) "Recent apps khul gaye." else needService()
            "notifications", "notification kholo", "notification dikhao" ->
                return if (service?.notifications() == true) "Notifications khul gayi." else needService()
            "screenshot", "screenshot lo" ->
                return if (service?.screenshot() == true) "Screenshot le liya." else needService()
            "lock", "phone lock karo", "screen lock karo" ->
                return if (service?.lockScreen() == true) "Phone lock ho gaya." else needService()
        }

        // Scroll
        if (text.contains("scroll")) {
            val up = text.contains("upar") || text.contains("up")
            val ok = service?.scroll(down = !up) == true
            return if (ok) "Scroll kar diya." else needService()
        }
        if (text == "niche" || text == "neeche") {
            return if (service?.scroll(true) == true) "Scroll kar diya." else needService()
        }

        // Volume
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        when {
            text.contains("volume") && (text.contains("badhao") || text.contains("up") || text.contains("tez")) -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                return "Volume badha diya."
            }
            text.contains("volume") && (text.contains("kam") || text.contains("down") || text.contains("dhire")) -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                return "Volume kam kar diya."
            }
            text.contains("mute") || text.contains("awaz band") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                return "Awaz band kar di."
            }
            text.contains("unmute") || text.contains("awaz chalu") -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
                return "Awaz chalu kar di."
            }
        }

        // Type: "type hello" / "likho hello"
        for (prefix in listOf("type ", "likho ", "type karo ")) {
            if (text.startsWith(prefix)) {
                val toType = raw.trim().substring(prefix.length).trim()
                if (toType.isEmpty()) return "Kya likhu?"
                return if (service?.typeText(toType) == true) "Likh diya: $toType" else needService()
            }
        }

        // Tap by label: "tap Send" / "Send par click karo"
        if (text.startsWith("tap ") || text.startsWith("click ")) {
            val label = raw.trim().substringAfter(' ').trim()
            if (service == null) return needService()
            // Risk gate: send/delete/pay/otp/password… never run silently.
            if (RiskGate.isRisky(label)) {
                val shown = StatusPillOverlay.confirm(
                    context,
                    "\"$label\" risky hai — tap karu?",
                    onConfirm = { service.tapText(label) }
                )
                return if (shown) "Upar pill par Confirm karo, tabhi \"$label\" tap karunga."
                else "Ye risky step hai aur pill dikh nahi sakta (overlay permission off hai) — khud tap kar lo, main nahi karunga."
            }
            return if (service.tapText(label)) "$label par tap kar diya."
            else "Screen par \"$label\" nahi mila."
        }

        // Open app: "whatsapp kholo", "open youtube", "youtube chalao"
        val openName = extractOpenName(text)
        if (openName != null) {
            if (service == null) return needService()
            StatusPillOverlay.show(context, "Opening $openName…")
            val pkg = KNOWN_APPS[openName]
            if (pkg != null && service.openApp(pkg)) {
                return "${openName.replaceFirstChar { it.uppercase() }} khul gaya."
            }
            val label = service.openAppByName(openName)
            return if (label != null) "$label khul gaya."
            else "\"$openName\" app phone me nahi mila."
        }

        return null
    }

    private fun extractOpenName(text: String): String? {
        for (suffix in listOf(" kholo", " khol do", " chalao", " open karo", " khol")) {
            if (text.endsWith(suffix)) {
                return text.removeSuffix(suffix).trim().ifEmpty { null }
            }
        }
        if (text.startsWith("open ")) return text.removePrefix("open ").trim().ifEmpty { null }
        // Bare known app name, e.g. just "whatsapp"
        if (text in KNOWN_APPS) return text
        return null
    }

    private fun needService(): String =
        "Pehle Punch Accessibility on karo: Settings > Accessibility > Punch Assistant."
}
