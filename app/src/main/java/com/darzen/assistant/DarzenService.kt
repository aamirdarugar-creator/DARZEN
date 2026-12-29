package com.darzen.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.ContactsContract
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipInputStream

class DarzenService : Service(), TextToSpeech.OnInitListener, RecognitionListener {

    private lateinit var tts: TextToSpeech
    private var ttsReady = false
    private var model: Model? = null
    private var speech: SpeechService? = null
    private var awakeUntil = 0L
    private var wokeThisUtterance = false
    private val main = Handler(Looper.getMainLooper())
    private val wake = listOf(
        "nova", "no va", "novah", "novo", "nover", "noba"
    )
    private val replies = listOf(
        "Yes sir",
        "At your service, sir",
        "Right here, sir",
        "How can I help, sir?",
        "Listening, sir"
    )
    private val appAliases = mapOf(
        "yt" to "youtube",
        "insta" to "instagram",
        "ig" to "instagram",
        "fb" to "facebook"
    )
    private val modelDir = "vosk-model-small-en-us-0.15"
    private val modelUrl =
        "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        START_STICKY

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        showNotification()
        Thread { loadModel() }.start()
    }

    private fun showNotification() {
        val ch = "darzen"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(ch, "DARZEN", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, ch)
            .setContentTitle("Nova is listening")
            .setContentText("Say Nova")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, n)
        }
    }

    override fun onInit(status: Int) {
        tts.language = Locale.getDefault()
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                main.post { speech?.setPause(false) }
            }
            override fun onError(id: String?) {
                main.post { speech?.setPause(false) }
            }
        })
        ttsReady = true
    }

    private fun speak(msg: String) {
        if (!ttsReady) return
        main.post { speech?.setPause(true) }
        tts.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "darzen")
    }

    private fun say(msg: String) {
        speak("$msg, sir")
    }

    private fun has(p: String): Boolean =
        checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun loadModel() {
        try {
            var downloaded = false
            val ready = File(filesDir, "$modelDir/conf/model.conf")
            if (!ready.exists()) {
                say("Downloading my listening brain. Please keep Wi-Fi on")
                downloadModel()
                downloaded = true
            }
            model = Model(File(filesDir, modelDir).absolutePath)
            val firstTime = downloaded
            main.post {
                startListening()
                if (firstTime) speak("Nova is ready, sir")
            }
        } catch (e: Exception) {
            say("I could not load my listening brain")
        }
    }

    private fun downloadModel() {
        val zipFile = File(filesDir, "model.zip")
        URL(modelUrl).openStream().use { input ->
            zipFile.outputStream().use { input.copyTo(it) }
        }
        ZipInputStream(zipFile.inputStream()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                val out = File(filesDir, e.name)
                if (!out.canonicalPath.startsWith(filesDir.canonicalPath)) {
                    throw SecurityException("bad zip")
                }
                if (e.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zis.copyTo(it) }
                }
                e = zis.nextEntry
            }
        }
        zipFile.delete()
    }

    private fun startListening() {
        val m = model ?: return
        try {
            speech?.stop()
            speech?.shutdown()
            val rec = Recognizer(m, 16000.0f)
            speech = SpeechService(rec, 16000.0f)
            speech?.startListening(this)
        } catch (e: Exception) {
            say("I could not start the microphone")
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        if (wokeThisUtterance) return
        val p = try {
            JSONObject(hypothesis ?: "").optString("partial")
        } catch (e: Exception) {
            ""
        }
        if (p.isBlank()) return
        val low = p.lowercase()
        if (wake.any { low.contains(it) }) {
            wokeThisUtterance = true
            awakeUntil = System.currentTimeMillis() + 8000
            speak(replies.random())
        }
    }

    override fun onResult(hypothesis: String?) {
        val text = try {
            JSONObject(hypothesis ?: "").optString("text")
        } catch (e: Exception) {
            ""
        }
        val already = wokeThisUtterance
        wokeThisUtterance = false
        if (text.isBlank()) return
        var cmd = text.lowercase()
        val hit = wake.firstOrNull { cmd.contains(it) }
        if (hit != null) {
            cmd = cmd.substringAfter(hit).trim()
            if (cmd.isEmpty()) {
                awakeUntil = System.currentTimeMillis() + 8000
                if (!already) speak(replies.random())
            } else {
                awakeUntil = 0L
                handle(cmd)
            }
        } else if (System.currentTimeMillis() < awakeUntil) {
            awakeUntil = 0L
            handle(cmd)
        }
    }

    override fun onFinalResult(hypothesis: String?) {}
    override fun onError(exception: Exception?) {}
    override fun onTimeout() {}

    private fun handle(cmd: String) {
        when {
            cmd.contains("answer") || cmd.contains("pick up") -> answerCall()
            cmd.contains("weather") -> weather()
            cmd.startsWith("call ") -> callContact(cmd.removePrefix("call ").trim())
            cmd.startsWith("open ") -> openApp(cmd.removePrefix("open ").trim())
            cmd.contains("unlock") ->
                say("I can only lock the phone. Please unlock it with your fingerprint or PIN")
            cmd.contains(Regex("\\block\\b")) -> lockPhone()
            cmd.contains("time") -> tellTime()
            cmd.contains("date") || cmd.contains("what day") -> tellDate()
            else -> say("Sorry, I did not understand $cmd")
        }
    }

    private fun lockPhone() {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = ComponentName(this, DarzenAdmin::class.java)
        if (dpm == null || !dpm.isAdminActive(admin)) {
            say("Phone lock is off. Please open the Darzen app and turn it on")
            return
        }
        say("Locking the phone")
        main.postDelayed({
            try {
                dpm.lockNow()
            } catch (e: SecurityException) {
                say("I could not lock the phone")
            }
        }, 1500)
    }

    private fun tellTime() {
        val t = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
        say("The time is $t")
    }

    private fun tellDate() {
        val d = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(Date())
        say("Today is $d")
    }

    @SuppressLint("MissingPermission")
    private fun answerCall() {
        if (!has(Manifest.permission.ANSWER_PHONE_CALLS)) {
            say("I need phone permission")
            return
        }
        try {
            getSystemService(TelecomManager::class.java).acceptRingingCall()
            say("Call answered")
        } catch (e: Exception) {
            say("I could not answer the call")
        }
    }

    @SuppressLint("MissingPermission")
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
            try {
                getSystemService(TelecomManager::class.java)
                    .placeCall(Uri.fromParts("tel", n, null), Bundle())
            } catch (e: Exception) {
                say("I could not place the call")
            }
        }
    }

    private fun normalize(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun openApp(rawName: String) {
        val name = rawName.removePrefix("the ").removeSuffix(" app").trim()
        var target = normalize(name)
        target = appAliases[target] ?: target
        if (target.isEmpty()) {
            say("Which app")
            return
        }
        val pm = packageManager
        val apps = pm.getInstalledApplications(0).filter {
            pm.getLaunchIntentForPackage(it.packageName) != null
        }
        val exact = apps.firstOrNull {
            normalize(pm.getApplicationLabel(it).toString()) == target
        }
        val app = exact ?: apps.firstOrNull {
            normalize(pm.getApplicationLabel(it).toString()).contains(target)
        }
        val intent = if (app != null) pm.getLaunchIntentForPackage(app.packageName) else null
        if (intent == null) {
            say("I could not find the app $name")
            return
        }
        say("Opening $name")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            say("Android blocked opening $name")
        }
    }

    private fun weather() {
        say("Checking the weather")
        Thread {
            try {
                val t = URL("https://wttr.in/?format=3").readText()
                say("Weather. $t")
            } catch (e: Exception) {
                say("I could not get the weather")
            }
        }.start()
    }

    override fun onDestroy() {
        speech?.stop()
        speech?.shutdown()
        model?.close()
        tts.shutdown()
        super.onDestroy()
    }
}
