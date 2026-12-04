package com.darzen.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.telecom.TelecomManager
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.net.URL
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var tts: TextToSpeech
    private lateinit var status: TextView

    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        val text = r.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (r.resultCode == RESULT_OK && text != null) handle(text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(48, 48, 48, 48)

        status = TextView(this)
        status.text = "DARZEN is ready"
        status.textSize = 22f
        status.gravity = Gravity.CENTER

        val button = Button(this)
        button.text = "Tap and speak"
        button.setOnClickListener { listen() }

        layout.addView(status)
        layout.addView(button)
        setContentView(layout)

        requestPermissions(
            arrayOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.ANSWER_PHONE_CALLS,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_PHONE_STATE
            ), 1
        )
    }

    override fun onInit(s: Int) {
        tts.language = Locale.getDefault()
    }

    private fun say(msg: String) {
        status.text = msg
        tts.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "darzen")
    }

    private fun has(p: String): Boolean =
        checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        try {
            speechLauncher.launch(i)
        } catch (e: Exception) {
            say("Voice input is not available")
        }
    }

    private fun handle(raw: String) {
        val cmd = raw.lowercase().replace("darzen", "").trim()
        when {
            cmd.contains("answer") || cmd.contains("pick up") -> answerCall()
            cmd.contains("weather") -> weather()
            cmd.startsWith("call ") -> callContact(cmd.removePrefix("call ").trim())
            cmd.startsWith("open ") -> openApp(cmd.removePrefix("open ").trim())
            cmd.contains("lock") -> say("Lock is not added yet")
            else -> say("Sorry, I did not understand: $cmd")
        }
    }

    @SuppressLint("MissingPermission")
    private fun answerCall() {
        if (!has(Manifest.permission.ANSWER_PHONE_CALLS)) {
            say("I need phone permission")
            return
        }
        try {
            val tm = getSystemService(TelecomManager::class.java)
            tm.acceptRingingCall()
            say("Call answered")
        } catch (e: Exception) {
            say("I could not answer the call")
        }
    }

    private fun callContact(name: String) {
        if (!has(Manifest.permission.READ_CONTACTS) || !has(Manifest.permission.CALL_PHONE)) {
            say("I need contacts and phone permission")
            return
        }
        var number: String? = null
        contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%$name%"),
            null
        )?.use { c ->
            if (c.moveToFirst()) number = c.getString(0)
        }
        val n = number
        if (n == null) {
            say("I could not find $name in your contacts")
        } else {
            say("Calling $name")
            startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(n))))
        }
    }

    private fun openApp(name: String) {
        val pm = packageManager
        val app = pm.getInstalledApplications(0).firstOrNull {
            pm.getApplicationLabel(it).toString().lowercase().contains(name)
        }
        val intent = if (app != null) pm.getLaunchIntentForPackage(app.packageName) else null
        if (intent == null) {
            say("I could not find the app $name")
        } else {
            say("Opening $name")
            startActivity(intent)
        }
    }

    private fun weather() {
        say("Checking the weather")
        Thread {
            try {
                val t = URL("https://wttr.in/?format=3").readText()
                runOnUiThread { say("Weather. $t") }
            } catch (e: Exception) {
                runOnUiThread { say("I could not get the weather") }
            }
        }.start()
    }

    override fun onDestroy() {
        tts.shutdown()
        super.onDestroy()
    }
}
