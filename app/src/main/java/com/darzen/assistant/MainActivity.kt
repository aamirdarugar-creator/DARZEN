package com.darzen.assistant

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var lockStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(48, 48, 48, 48)

        val title = TextView(this)
        title.text = "DARZEN is running. You can close this screen and just say Nova."
        title.textSize = 20f

        lockStatus = TextView(this)
        lockStatus.textSize = 18f
        lockStatus.setPadding(0, 48, 0, 24)

        val lockButton = Button(this)
        lockButton.text = "Turn on phone lock"
        lockButton.setOnClickListener { askForLock() }

        layout.addView(title)
        layout.addView(lockStatus)
        layout.addView(lockButton)
        setContentView(layout)

        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.ANSWER_PHONE_CALLS,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        requestPermissions(perms.toTypedArray(), 1)
    }

    override fun onResume() {
        super.onResume()
        updateLockStatus()
    }

    private fun adminComponent(): ComponentName =
        ComponentName(this, DarzenAdmin::class.java)

    private fun isAdminActive(): Boolean {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        return dpm != null && dpm.isAdminActive(adminComponent())
    }

    private fun updateLockStatus() {
        lockStatus.text = if (isAdminActive()) {
            "Phone lock: ON. Say Nova, lock the phone."
        } else {
            "Phone lock: OFF. Tap the button below to turn it on."
        }
    }

    private fun askForLock() {
        if (isAdminActive()) {
            updateLockStatus()
            return
        }
        val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent())
        i.putExtra(
            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
            "Nova needs this only to lock your phone when you say so."
        )
        startActivity(i)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            startForegroundService(Intent(this, DarzenService::class.java))
        }
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }
}
