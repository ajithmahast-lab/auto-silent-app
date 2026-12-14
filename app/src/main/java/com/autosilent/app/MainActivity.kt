package com.autosilent.app

import android.Manifest
import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.ContactsContract
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.media.AudioManager
import java.util.Locale

class MainActivity : Activity() {
    companion object {
        private const val REQUEST_CONTACT = 301
        private const val REQUEST_CALL_PERMISSIONS = 302
        private const val READ_PHONE_STATE = Manifest.permission.READ_PHONE_STATE
        private const val READ_CALL_LOG = Manifest.permission.READ_CALL_LOG
    }

    private lateinit var statusCard: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var masterSwitch: Switch
    private lateinit var repeatSwitch: Switch
    private lateinit var noDndVibrateSwitch: Switch
    private lateinit var lastCallDebugText: TextView
    private lateinit var startValue: TextView
    private lateinit var endValue: TextView
    private lateinit var vipList: LinearLayout
    private lateinit var nameInput: EditText
    private lateinit var phoneInput: EditText
    private lateinit var alarmStatus: TextView
    private lateinit var callStatus: TextView
    private lateinit var batteryStatus: TextView
    private lateinit var updateCard: LinearLayout
    private lateinit var updateStatus: TextView
    private lateinit var updateNotes: TextView
    private lateinit var updateButton: Button
    private var availableRelease: UpdateManager.Release? = null
    private val callDebugHandler = Handler(Looper.getMainLooper())
    private val callDebugRefresh = object : Runnable {
        override fun run() {
            if (this@MainActivity::lastCallDebugText.isInitialized) {
                lastCallDebugText.text = SettingsStore.lastCallDebug(this@MainActivity)
                    .ifBlank { "No incoming call diagnostics yet." }
                callDebugHandler.postDelayed(this, 1_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildDashboard()
        checkForUpdate()
    }

    override fun onResume() {
        super.onResume()
        if (::statusText.isInitialized) refreshDashboard()
        callDebugHandler.removeCallbacks(callDebugRefresh)
        callDebugHandler.post(callDebugRefresh)
    }

    override fun onPause() {
        callDebugHandler.removeCallbacks(callDebugRefresh)
        super.onPause()
    }

    private fun buildDashboard() {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.rgb(245, 247, 250))
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
        }
        scroll.addView(page)
        setContentView(scroll)

        page.addView(label("Auto Silent Dashboard", 27, "#172033", true))
        page.addView(label("Version v" + UpdateManager.installedVersionName(this), 13, "#667085"))
        page.addView(label("Your schedule, VIP callers and safeguards in one place.", 14, "#667085"))
        page.addView(space(12))
        updateCard = card("#EEF4FF")
        updateCard.addView(sectionTitle("App Updates"))
        updateStatus = label("Checking GitHub Releases…", 13, "#344054")
        updateCard.addView(updateStatus)
        updateNotes = label("", 12, "#667085")
        updateCard.addView(updateNotes)
        updateButton = actionButton("Check for Update") { checkForUpdate() }
        updateCard.addView(updateButton)
        page.addView(updateCard)
        page.addView(space(4))

        statusCard = card("#FFF3E0")
        statusText = label("Checking status…", 15, "#8A4B08", true)
        statusCard.addView(statusText)
        page.addView(statusCard)

        val masterCard = card()
        masterCard.addView(sectionTitle("Master Control"))
        masterSwitch = Switch(this).apply {
            text = "Auto Silent Schedule"
            textSize = 16f
            isChecked = SettingsStore.isEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, enabled ->
                SettingsStore.setEnabled(this@MainActivity, enabled)
                val audio = getSystemService(AudioManager::class.java)
                if (!enabled) {
                    AlarmScheduler.cancelAll(this@MainActivity)
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    EmergencyRinger.stopRinging(this@MainActivity)
                } else {
                    AlarmScheduler.scheduleAll(this@MainActivity)
                    if (AlarmScheduler.isWithinSilentHours(this@MainActivity)) {
                        applySilentMode(this@MainActivity)
                    }
                }
                refreshDashboard()
            }
        }
        masterCard.addView(masterSwitch)
        noDndVibrateSwitch = Switch(this).apply {
            text = "Vibrate Silent (No DND banner)"
            textSize = 15f
            isChecked = SettingsStore.noDndVibrateMode(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                SettingsStore.setNoDndVibrateMode(this@MainActivity, checked)
                if (SettingsStore.isEnabled(this@MainActivity) &&
                    AlarmScheduler.isWithinSilentHours(this@MainActivity)) {
                    applySilentMode(this@MainActivity)
                }
            }
        }
        masterCard.addView(noDndVibrateSwitch)
        page.addView(masterCard)

        val scheduleCard = card()
        scheduleCard.addView(sectionTitle("Schedule Time"))
        startValue = timeRow(scheduleCard, "Silent Start Time", true)
        endValue = timeRow(scheduleCard, "Silent End Time", false)
        page.addView(scheduleCard)

        val vipCard = card()
        vipCard.addView(sectionTitle("VIP Contacts"))
        vipCard.addView(label("Ring Even in Silent", 13, "#667085"))
        vipCard.addView(actionButton("Pick from Contacts") { openContactPicker() })
        nameInput = EditText(this).apply {
            hint = "Contact name"
            textSize = 15f
            setSingleLine(true)
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded("#F4F6F8", 12)
        }
        phoneInput = EditText(this).apply {
            hint = "Phone number"
            textSize = 15f
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setSingleLine(true)
            setPadding(dp(12), 0, dp(12), 0)
            background = rounded("#F4F6F8", 12)
        }
        vipCard.addView(nameInput, fieldParams())
        vipCard.addView(phoneInput, fieldParams())
        vipCard.addView(actionButton("Add VIP Contact") {
            val phone = phoneInput.text.toString().trim()
            if (phone.isBlank()) {
                toast("Enter a phone number")
            } else {
                SettingsStore.addVipContact(this, nameInput.text.toString(), phone)
                nameInput.text.clear()
                phoneInput.text.clear()
                renderVipContacts()
                toast("VIP contact saved")
            }
        })
        vipList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        vipCard.addView(vipList)
        page.addView(vipCard)

        val safeguardCard = card()
        safeguardCard.addView(sectionTitle("Safeguards & Quick Test"))
        repeatSwitch = Switch(this).apply {
            text = "Emergency Repeat Call (3rd call in 5 mins)"
            textSize = 15f
            isChecked = SettingsStore.isRepeatCallBreakthrough(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                SettingsStore.setRepeatCallBreakthrough(this@MainActivity, checked)
            }
        }
        safeguardCard.addView(repeatSwitch)
        safeguardCard.addView(label("Ring on the third or later call from the same number within 5 minutes.", 12, "#667085"))
        lastCallDebugText = label("No incoming call diagnostics yet.", 12, "#344054").apply {
            setSingleLine(true)
        }
        safeguardCard.addView(lastCallDebugText)
        val testButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        testButtons.addView(actionButton("Test Vibrate / Normal Toggle") {
            val audio = getSystemService(AudioManager::class.java)
            if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                applySilentMode(this@MainActivity)
            } else {
                audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            }
            toast("Ringer mode: " + when (audio.ringerMode) {
                AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
                AudioManager.RINGER_MODE_SILENT -> "Silent"
                else -> "Normal"
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        testButtons.addView(actionButton("Test Emergency Ring (3s)") {
            EmergencyRinger.startRinging(this@MainActivity)
            Handler(Looper.getMainLooper()).postDelayed({
                EmergencyRinger.stopRinging(this@MainActivity)
            }, 3_000L)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        safeguardCard.addView(testButtons)
        page.addView(safeguardCard)

        val permissionCard = card()
        permissionCard.addView(sectionTitle("Permissions & Battery"))
        alarmStatus = permissionRow(permissionCard, "Exact Alarm Access") {
            requestExactAlarmPermission()
        }
        callStatus = permissionRow(permissionCard, "Call Detection") {
            requestCallPermissions()
        }
        batteryStatus = permissionRow(permissionCard, "Unrestricted Battery") {
            requestBatteryExemption()
        }
        page.addView(permissionCard)

        refreshDashboard()
    }

    private fun checkForUpdate() {
        updateButton.isEnabled = false
        updateStatus.text = "Checking latest GitHub Release…"
        updateNotes.text = ""
        updateButton.setOnClickListener { checkForUpdate() }
        UpdateManager.check(this, object : UpdateManager.Callback {
            override fun onChecking() { updateStatus.text = "Checking latest GitHub Release…" }
            override fun onNoUpdate() {
                availableRelease = null
                updateCard.background = rounded("#EEF4FF", 18)
                updateStatus.text = "You are using the latest available version."
                updateNotes.text = ""
                updateButton.text = "Check for Update"
                updateButton.isEnabled = true
                updateButton.setOnClickListener { checkForUpdate() }
            }
            override fun onUpdateAvailable(release: UpdateManager.Release) {
                availableRelease = release
                updateCard.background = rounded("#E8F5E9", 18)
                updateStatus.text = "Update available: " + release.tag
                updateNotes.text = release.notes.ifBlank { "No release notes provided." }
                updateButton.text = "Install Update (v" + release.tag.removePrefix("v") + ")"
                updateButton.isEnabled = true
                updateButton.setOnClickListener { installAvailableUpdate() }
            }
            override fun onProgress(percent: Int) { updateStatus.text = "Downloading update… " + percent + "%" }
            override fun onReadyToInstall() {
                updateStatus.text = "Verified APK handed to Android installer."
                updateButton.isEnabled = true
            }
            override fun onError(message: String) {
                updateStatus.text = message.ifBlank { "Update check unavailable. Tap to retry." }
                updateButton.text = "Check for Update"
                updateButton.isEnabled = true
                updateButton.setOnClickListener { checkForUpdate() }
            }
        })
    }

    private fun installAvailableUpdate() {
        val release = availableRelease ?: run { checkForUpdate(); return }
        updateButton.isEnabled = false
        updateStatus.text = "Preparing secure APK download…"
        UpdateManager.downloadAndInstall(this, release, object : UpdateManager.Callback {
            override fun onChecking() {}
            override fun onNoUpdate() {}
            override fun onUpdateAvailable(release: UpdateManager.Release) {}
            override fun onProgress(percent: Int) { updateStatus.text = "Downloading update… " + percent + "%" }
            override fun onReadyToInstall() { updateStatus.text = "Verified APK handed to Android installer."; updateButton.isEnabled = true }
            override fun onError(message: String) { updateStatus.text = message; updateButton.isEnabled = true }
        })
    }
    private fun refreshDashboard() {
        val alarmOk = AlarmScheduler.canScheduleExactAlarms(this)
        val callOk = hasPermission(READ_PHONE_STATE) && hasPermission(READ_CALL_LOG)
        val batteryOk = getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(packageName)
        val enabled = SettingsStore.isEnabled(this)
        val allOk = alarmOk && callOk && batteryOk

        // Returning from Android's special-access screens must activate the schedule.
        if (enabled && alarmOk) {
            AlarmScheduler.scheduleAll(this)
            if (AlarmScheduler.isWithinSilentHours(this)) applySilentMode(this)
        }

        statusCard.background = rounded(if (enabled && allOk) "#E8F5E9" else "#FFF3E0", 18)
        statusText.setTextColor(Color.parseColor(if (enabled && allOk) "#1B5E20" else "#8A4B08"))
        statusText.text = if (enabled) {
            val state = if (AlarmScheduler.isWithinSilentHours(this)) {
                if (SettingsStore.noDndVibrateMode(this)) "VIBRATE HOURS" else "SILENT HOURS"
            } else "SCHEDULED"
            "$state • ${if (SettingsStore.noDndVibrateMode(this)) "Vibrate" else "Silent"} ${formatTime(SettingsStore.startHour(this), SettingsStore.startMinute(this))} – ${formatTime(SettingsStore.endHour(this), SettingsStore.endMinute(this))}" +
                if (allOk) "\nAll permissions ready" else "\nSome permissions are pending"
        } else {
            "DISABLED • Auto Silent schedule is OFF"
        }

        masterSwitch.isChecked = enabled
        repeatSwitch.isChecked = SettingsStore.isRepeatCallBreakthrough(this)
        noDndVibrateSwitch.isChecked = SettingsStore.noDndVibrateMode(this)
        lastCallDebugText.text = SettingsStore.lastCallDebug(this)
            .ifBlank { "No incoming call diagnostics yet." }
        startValue.text = formatTime(SettingsStore.startHour(this), SettingsStore.startMinute(this))
        endValue.text = formatTime(SettingsStore.endHour(this), SettingsStore.endMinute(this))
        setPermissionStatus(alarmStatus, alarmOk)
        setPermissionStatus(callStatus, callOk)
        setPermissionStatus(batteryStatus, batteryOk)
        renderVipContacts()
    }

    private fun timeRow(parent: LinearLayout, title: String, isStart: Boolean): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded("#F4F6F8", 12)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            isClickable = true
            isFocusable = true
        }
        row.addView(label(title, 14, "#344054"), LinearLayout.LayoutParams(0, dp(44), 1f))
        val value = label("", 16, "#175CD3", true)
        row.addView(value)
        row.setOnClickListener { showTimePicker(isStart) }
        parent.addView(row, cardChildParams())
        return value
    }

    private fun showTimePicker(isStart: Boolean) {
        val hour = if (isStart) SettingsStore.startHour(this) else SettingsStore.endHour(this)
        val minute = if (isStart) SettingsStore.startMinute(this) else SettingsStore.endMinute(this)
        TimePickerDialog(this, { _, selectedHour, selectedMinute ->
            if (isStart) SettingsStore.setStartTime(this, selectedHour, selectedMinute)
            else SettingsStore.setEndTime(this, selectedHour, selectedMinute)
            if (SettingsStore.isEnabled(this)) {
                AlarmScheduler.scheduleAll(this)
                if (AlarmScheduler.isWithinSilentHours(this)) applySilentMode(this)
            }
            refreshDashboard()
        }, hour, minute, false).show()
    }

    private fun openContactPicker() {
        val pick = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
        startActivityForResult(pick, REQUEST_CONTACT)
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the framework-only app")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CONTACT || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        var cursor: Cursor? = null
        try {
            cursor = contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )
            if (cursor != null && cursor.moveToFirst()) {
                val name = cursor.getString(0) ?: ""
                val number = cursor.getString(1) ?: ""
                SettingsStore.addVipContact(this, name, number)
                renderVipContacts()
                toast("VIP contact added")
            }
        } finally {
            cursor?.close()
        }
    }

    private fun renderVipContacts() {
        if (!::vipList.isInitialized) return
        vipList.removeAllViews()
        val contacts = SettingsStore.vipContacts(this)
        if (contacts.isEmpty()) {
            vipList.addView(label("No VIP contacts added yet.", 13, "#98A2B3"))
            return
        }
        contacts.forEach { (name, phone) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(4))
            }
            val info = label("$name\n$phone", 13, "#344054")
            row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(actionButton("Remove") {
                SettingsStore.removeVipContact(this, phone)
                renderVipContacts()
            })
            vipList.addView(row)
        }
    }

    private fun permissionRow(parent: LinearLayout, title: String, action: () -> Unit): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        row.addView(label(title, 13, "#344054"), LinearLayout.LayoutParams(0, dp(42), 1f))
        val status = label("Pending", 12, "#B54708", true)
        row.addView(status)
        row.addView(actionButton("Grant") { action() })
        parent.addView(row)
        return status
    }

    private fun setPermissionStatus(view: TextView, granted: Boolean) {
        view.text = if (granted) "OK" else "Pending"
        view.setTextColor(Color.parseColor(if (granted) "#027A48" else "#B54708"))
    }

    private fun requestCallPermissions() {
        val missing = arrayOf(READ_PHONE_STATE, READ_CALL_LOG).filterNot { hasPermission(it) }
        if (missing.isEmpty()) toast("Call detection permissions already granted")
        else requestPermissions(missing.toTypedArray(), REQUEST_CALL_PERMISSIONS)
    }

    private fun requestExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            toast("Exact alarm permission is not required on this Android version")
            return
        }
        val request = Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:$packageName")
        )
        if (request.resolveActivity(packageManager) != null) startActivity(request)
        else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
        })
    }

    private fun requestBatteryExemption() {
        val request = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        try {
            startActivity(request)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            })
        }
    }

    private fun hasPermission(permission: String): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun card(color: String = "#FFFFFF") = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(color, 18)
        elevation = dp(2).toFloat()
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) }
    }

    private fun sectionTitle(text: String) =
        label(text, 17, "#172033", true).apply { setPadding(0, 0, 0, dp(12)) }

    private fun label(
        text: String,
        size: Int,
        color: String,
        bold: Boolean = false
    ) = TextView(this).apply {
        this.text = text
        textSize = size.toFloat()
        setTextColor(Color.parseColor(color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun actionButton(text: String, action: () -> Unit) =
        Button(this).apply {
            this.text = text
            textSize = 12f
            isAllCaps = false
            setOnClickListener { action() }
        }

    private fun rounded(color: String, radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(radius).toFloat()
    }

    private fun fieldParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
    ).apply { bottomMargin = dp(8) }

    private fun cardChildParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(9) }

    private fun space(height: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun formatTime(hour: Int, minute: Int): String {
        val amPm = if (hour < 12) "AM" else "PM"
        val displayHour = when (val h = hour % 12) { 0 -> 12; else -> h }
        return String.format(Locale.getDefault(), "%02d:%02d %s", displayHour, minute, amPm)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) =
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
}
