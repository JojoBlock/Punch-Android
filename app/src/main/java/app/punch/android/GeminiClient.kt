package app.punch.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Gemini chat with fast-model-first fallback (same order as Punch desktop):
 * hydrogen first, heavy models last. On 400/403/404/429/503 it silently
 * tries the next model. Uses only the user's own saved API key.
 */
object GeminiClient {

    val MODEL_PRIORITY = listOf(
        "gemini-4-hydrogen",
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite",
        "gemini-4-neon",
        "gemini-4-carbon",
        "gemini-2.5-flash",
        "gemini-2.0-flash"
    )

    private const val SYSTEM =
        "Your name is Punch (with a baby monkey logo). You are Aarif's warm, friendly, " +
            "smart companion on his phone. Talk naturally like a helpful friend in the same " +
            "language the user uses (Hindi, Hinglish, or English). Do NOT sound robotic and " +
            "NEVER repeat phrases like 'I am ready for your next command'. Keep replies short. " +
            "If screen contents are provided, use them to answer about what is on screen; " +
            "never claim you tapped or opened something unless told it succeeded."

    @Volatile
    private var cachedWorkingModel: String? = null

    /** Blocking call — run on a background thread. */
    fun chat(apiKey: String, history: List<Pair<String, String>>, screenContext: String = "", imageBase64: String? = null): String {
        if (apiKey.isBlank()) {
            return "Pehle Settings me apni Gemini API key daalo, fir main chat kar paunga."
        }
        val preferred = cachedWorkingModel
        val candidates = (listOfNotNull(preferred) + MODEL_PRIORITY).distinct()
        var lastStatus = 0
        for (model in candidates) {
            try {
                val (status, body) = request(model, apiKey, history, screenContext, imageBase64)
                if (status == 200) {
                    cachedWorkingModel = model
                    val reply = parseReply(body)
                    if (reply.isNotBlank()) return reply
                }
                lastStatus = status
                if (status in listOf(400, 403, 404, 429, 503)) {
                    cachedWorkingModel = null
                    Thread.sleep(400)
                    continue
                }
                return "Gemini chat failed ($status). API key check karo."
            } catch (e: Exception) {
                // Timeout / network: try next model.
                lastStatus = -1
                continue
            }
        }
        return if (lastStatus == 503) {
            "Gemini servers busy hain (503). Thodi der me dobara try karo."
        } else {
            "Net slow hai ya Gemini jawab nahi de raha. Dobara try karo."
        }
    }

    private fun request(
        model: String,
        apiKey: String,
        history: List<Pair<String, String>>,
        screenContext: String,
        imageBase64: String? = null
    ): Pair<Int, String> {
        val url = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/" +
                URLEncoder.encode(model, "UTF-8") +
                ":generateContent?key=" + URLEncoder.encode(apiKey, "UTF-8")
        )
        val contents = JSONArray()
        val recent = history.takeLast(20)
        for ((index, pair) in recent.withIndex()) {
            val (role, text) = pair
            val parts = JSONArray().put(JSONObject().put("text", text))
            // Hybrid vision: screenshot rides only on the last user turn,
            // and only when the UI text tree was too sparse to read.
            if (index == recent.lastIndex && role != "assistant" && !imageBase64.isNullOrBlank()) {
                parts.put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject()
                            .put("mimeType", "image/jpeg")
                            .put("data", imageBase64)
                    )
                )
            }
            contents.put(
                JSONObject()
                    .put("role", if (role == "assistant") "model" else "user")
                    .put("parts", parts)
            )
        }
        val system = if (screenContext.isBlank()) SYSTEM
        else SYSTEM + "\n\nCurrent phone screen (Type|Label|x,y):\n" + screenContext
        val payload = JSONObject()
            .put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system)))
            )
            .put("contents", contents)

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        val stream = if (status == 200) conn.inputStream else conn.errorStream
        val body = stream?.let {
            BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() }
        } ?: ""
        conn.disconnect()
        return status to body
    }

    private fun parseReply(body: String): String {
        return try {
            val candidates = JSONObject(body).optJSONArray("candidates") ?: return ""
            val parts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                sb.append(parts.optJSONObject(i)?.optString("text") ?: "")
            }
            sb.toString().trim()
        } catch (e: Exception) {
            ""
        }
    }
}
