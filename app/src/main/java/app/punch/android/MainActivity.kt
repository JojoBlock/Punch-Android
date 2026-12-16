package app.punch.android

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Punch home screen: setup status (Accessibility / overlay / mic / API key),
 * inline chat, voice button, and quick offline commands.
 */
class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    private lateinit var input: EditText
    private lateinit var apiKeyInput: EditText
    private var recognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val scroll = ScrollView(this).apply { addView(root) }

        root.addView(TextView(this).apply {
            text = "🐵 Punch"
            textSize = 28f
        })
        root.addView(TextView(this).apply {
            text = "Aapka dost, phone par. Bolo ya likho — whatsapp kholo, niche scroll karo, volume badhao."
            textSize = 14f
            setPadding(0, dp(4), 0, dp(12))
        })

        statusView = TextView(this).apply { textSize = 14f }
        root.addView(statusView)

        root.addView(button("1. Accessibility on karo") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("2. Floating bubble ki permission do") {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        })
        root.addView(button("3. Mic permission do") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        })
        root.addView(button("Bubble chalu karo") {
            if (Settings.canDrawOverlays(this)) {
                startService(Intent(this, BubbleService::class.java))
                toast("Bubble chalu! Kisi bhi app ke upar dikhega.")
            } else {
                toast("Pehle step 2 se bubble permission do.")
            }
        })
        root.addView(button("Bubble band karo") {
            stopService(Intent(this, BubbleService::class.java))
            toast("Bubble band.")
        })
        root.addView(button("Update check karo") {
            toast("Update check ho raha hai...")
            checkForUpdate(manual = true)
        })

        root.addView(TextView(this).apply {
            text = "Gemini API key (sirf is phone me encrypted save hoti hai)"
            setPadding(0, dp(16), 0, dp(4))
        })
        apiKeyInput = EditText(this).apply {
            hint = if (SecurePrefs.hasApiKey(this@MainActivity)) "•••••••• Saved — badalne ke liye nayi daalo"
            else "Apni Gemini API key yahan daalo"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        root.addView(apiKeyInput)
        root.addView(button("API key save karo") {
            val key = apiKeyInput.text.toString().trim()
            if (key.isNotEmpty()) {
                SecurePrefs.saveApiKey(this, key)
                apiKeyInput.text.clear()
                toast("API key save ho gayi.")
                refreshStatus()
            }
        })

        logView = TextView(this).apply {
            text = "Punch: Hello Aarif! Batao kya kaam karna hai?\n"
            textSize = 15f
            setPadding(0, dp(16), 0, dp(8))
        }
        root.addView(logView)

        input = EditText(this).apply {
            hint = "Ask anything or give a command..."
        }
        root.addView(input)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Send") { send(input.text.toString()) }, weightParams())
        row.addView(button("🎤 Bolo") { startVoice() }, weightParams())
        root.addView(row)

        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        quick.addView(button("WhatsApp") { send("whatsapp kholo") }, weightParams())
        quick.addView(button("YouTube") { send("youtube kholo") }, weightParams())
        quick.addView(button("Scroll") { send("niche scroll karo") }, weightParams())
        root.addView(quick)

        setContentView(scroll)

        // Silent auto-update check on launch; only speaks up when a newer
        // APK has finished downloading and is ready to install.
        checkForUpdate(manual = false)
    }

    private fun checkForUpdate(manual: Boolean) {
        UpdateChecker.check(
            this,
            onUpdateReady = { versionName, install ->
                if (!isFinishing && !isDestroyed) {
                    AlertDialog.Builder(this)
                        .setTitle("🐵 Punch $versionName aa gaya!")
                        .setMessage(
                            "Naya version download ho gaya hai. " +
                                "Install karne par Android ek baar permission mangega."
                        )
                        .setPositiveButton("Install karo") { _, _ -> install() }
                        .setNegativeButton("Baad me", null)
                        .show()
                }
            },
            onNoUpdate = if (manual) {
                { toast("Punch up to date hai. ✅") }
            } else {
                null
            },
        )
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onDestroy() {
        recognizer?.destroy()
        super.onDestroy()
    }

    private fun refreshStatus() {
        val accessibility = if (PunchAccessibilityService.isRunning) "✅" else "❌"
        val overlay = if (Settings.canDrawOverlays(this)) "✅" else "❌"
        val mic = if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) "✅" else "❌"
        val key = if (SecurePrefs.hasApiKey(this)) "✅" else "❌"
        statusView.text =
            "$accessibility Accessibility   $overlay Bubble   $mic Mic   $key API key\n"
    }

    private fun send(message: String) {
        val text = message.trim()
        if (text.isEmpty()) return
        input.text.clear()
        appendLog("Aap: $text")
        appendLog("Punch: ...")
        Thread {
            val reply = ChatEngine.reply(this, text)
            runOnUiThread {
                logView.text = logView.text.toString()
                    .replace("Punch: ...\n", "Punch: $reply\n")
            }
        }.start()
    }

    private fun startVoice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Is phone me voice recognition available nahi hai.")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    val heard = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!heard.isNullOrBlank()) send(heard)
                }
                override fun onError(error: Int) { toast("Awaz samajh nahi aayi, dobara bolo.") }
                override fun onReadyForSpeech(params: Bundle?) { toast("Sun raha hu... bolo") }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo, Punch sun raha hai")
        }
        recognizer?.startListening(intent)
    }

    private fun appendLog(line: String) {
        logView.text = logView.text.toString() + line + "\n"
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }

    private fun weightParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
