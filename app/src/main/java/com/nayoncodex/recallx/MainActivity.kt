package com.nayoncodex.recallx

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.OpenableColumns
import android.provider.Settings
import android.provider.Telephony
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import java.io.File
import kotlin.concurrent.thread

/**
 * RECALLX — own-device, user-authorized communication backup vault.
 * Premium Cyber Dark UI (programmatic views, light on Galaxy A10s / Android 10).
 * Honest limits: no automatic two-way call recording, no deleted-chat recovery,
 * SMS restore only if RECALLX is the default SMS app (it is not), notifications
 * only what Android exposes for user-selected apps.
 */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private var unlocked = false
    private var sessionPin = ""
    private var tab = "home"
    private var query = ""
    private var filter = "All"
    private var pickerOpen = false
    private var player: MediaPlayer? = null
    private var playingId = ""

    companion object {
        val BG = Color.parseColor("#090B12")
        val CARD = Color.parseColor("#151827")
        val PURPLE = Color.parseColor("#8B5CF6")
        val CYAN = Color.parseColor("#22D3EE")
        val TEXT = Color.WHITE
        val MUTED = Color.parseColor("#9AA3B2")
        const val REQ_PERM = 41
        const val REQ_AUDIO = 42
        const val REQ_EXPORT = 43
        const val REQ_IMPORT = 44
        val KNOWN_APPS = listOf(
            "WhatsApp" to "com.whatsapp",
            "Facebook Lite" to "com.facebook.lite",
            "TikTok" to "com.zhiliaoapp.musically",
            "Messenger" to "com.facebook.orca"
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        render()
    }

    override fun onStop() {
        super.onStop()
        if (!pickerOpen) { unlocked = false; sessionPin = "" }
    }

    override fun onResume() { super.onResume(); pickerOpen = false; render() }

    // ---------- UI helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(CARD); cornerRadius = dp(16).toFloat()
            setStroke(dp(1), Color.parseColor("#262B40"))
        }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(12)) }
    }
    private fun text(s: String, size: Float = 15f, color: Int = TEXT, bold: Boolean = false) =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(2))
        }
    private fun btn(label: String, primary: Boolean = false, onClick: () -> Unit) =
        Button(this).apply {
            text = label; isAllCaps = false; textSize = 14f
            setTextColor(if (primary) Color.WHITE else CYAN)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                if (primary) colors = intArrayOf(PURPLE, CYAN)
                else { setColor(Color.parseColor("#1C2033")); setStroke(dp(1), PURPLE) }
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(6)) }
            setOnClickListener { onClick() }
        }
    private fun input(hint: String, pin: Boolean = false) = EditText(this).apply {
        this.hint = hint; setHintTextColor(MUTED); setTextColor(TEXT); textSize = 16f
        inputType = if (pin) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#10131F")); cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.parseColor("#2A2F47"))
        }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(6), 0, dp(6)) }
    }
    private fun bn() = prefs.lang == "bn"
    private fun t(en: String, bnText: String) = if (bn()) bnText else en
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun screen(content: LinearLayout, showNav: Boolean = true) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
        }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            addView(content.apply { setPadding(dp(16), dp(18), dp(16), dp(18)) })
        }
        root.addView(scroll)
        if (showNav) root.addView(navBar())
        setContentView(root)
    }
    private fun navBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.parseColor("#0E1019"))
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        listOf("home" to t("Home","হোম"), "call" to t("Calls","কল"), "sms" to "SMS",
            "notif" to t("Notify","নোটিফাই"), "audio" to t("Audio","অডিও"), "more" to t("More","আরও")).forEach { (id, label) ->
            bar.addView(Button(this).apply {
                text = label; isAllCaps = false; textSize = 12f
                setTextColor(if (tab == id) CYAN else MUTED)
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener { tab = id; query = ""; filter = "All"; render() }
            })
        }
        return bar
    }
    private fun header(c: LinearLayout, title: String, sub: String = "") {
        c.addView(text("RECALLX", 13f, CYAN, true))
        c.addView(text(title, 26f, TEXT, true))
        if (sub.isNotBlank()) c.addView(text(sub, 13f, MUTED))
    }

    // ---------- Render ----------
    private fun render() {
        if (prefs.pinVerifier.isBlank()) return renderPinSetup()
        if (!unlocked) return renderPinLock()
        when (tab) {
            "home" -> renderHome()
            "call" -> renderList("call", "Call Vault",
                "Snapshot of your own call log. Automatic two-way call recording is not available on most Android phones — import recordings you already have in Audio Vault.",
                listOf("All", "Incoming", "Outgoing", "Missed"))
            "sms" -> renderList("sms", "SMS Vault",
                "Backup of SMS on this phone. Restore into the SMS app is only possible for the default SMS app — RECALLX keeps a safe encrypted copy you can read/export.",
                listOf("All", "Inbox", "Sent"))
            "notif" -> renderList("notif", "Notification Vault",
                "Only notification text Android shows, only for apps you select. This does not recover deleted chats.",
                listOf("All", "Archived"))
            "audio" -> renderList("audio", "Audio Vault",
                "Imported audio, encrypted on this phone. Tap Play to listen.",
                listOf("All"))
            else -> renderMore()
        }
    }

    private fun renderPinSetup() {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        header(c, "Welcome to RECALLX", "Your Communication. Your Memories. Your Privacy.")
        val card = card()
        card.addView(text("Create your PIN (4–8 digits)", 16f, TEXT, true))
        card.addView(text("The PIN locks the app and encrypts your backup files. If you forget it, backups cannot be opened.", 13f, MUTED))
        val pin1 = input("New PIN", true); val pin2 = input("Confirm PIN", true)
        card.addView(pin1); card.addView(pin2)
        card.addView(btn("Create PIN", true) {
            val a = pin1.text.toString(); val b = pin2.text.toString()
            when {
                !Logic.validPin(a) -> toast("PIN must be 4–8 digits")
                a != b -> toast("PINs do not match")
                else -> {
                    prefs.pinSalt = Logic.newSalt()
                    prefs.pinVerifier = Logic.pinVerifier(a, prefs.pinSalt)
                    sessionPin = a; unlocked = true; tab = "more"; render()
                    toast("PIN set. Now allow permissions you want.")
                }
            }
        })
        c.addView(card); screen(c, false)
    }

    private fun renderPinLock() {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        header(c, t("Locked", "লক করা"), t("Enter your PIN to open RECALLX", "RECALLX খুলতে PIN দিন"))
        val card = card()
        val waitSec = ((prefs.lockUntil - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        if (waitSec > 0) card.addView(text(
            t("Too many wrong PINs. Wait $waitSec seconds.", "ভুল PIN বেশি হয়েছে। $waitSec সেকেন্ড অপেক্ষা করুন।"),
            14f, CYAN, true))
        val pin = input("PIN", true); card.addView(pin)
        card.addView(btn(t("Unlock", "খুলুন"), true) {
            val now = System.currentTimeMillis()
            if (now < prefs.lockUntil) {
                toast(t("Wait ${((prefs.lockUntil - now) / 1000).coerceAtLeast(1)}s",
                    "${((prefs.lockUntil - now) / 1000).coerceAtLeast(1)} সেকেন্ড অপেক্ষা করুন")); render()
            } else {
                val a = pin.text.toString()
                if (Logic.verifyPin(a, prefs.pinSalt, prefs.pinVerifier)) {
                    prefs.failedAttempts = 0; prefs.lockUntil = 0
                    sessionPin = a; unlocked = true; render()
                } else {
                    val failed = prefs.failedAttempts + 1
                    prefs.failedAttempts = failed
                    val lock = Logic.lockoutSeconds(failed)
                    if (lock > 0) prefs.lockUntil = now + lock * 1000
                    toast(t("Wrong PIN", "ভুল PIN")); render()
                }
            }
        })
        if (prefs.biometric) card.addView(btn(t("Use fingerprint / face", "ফিঙ্গারপ্রিন্ট / ফেস ব্যবহার করুন")) { biometricUnlock() })
        card.addView(text(t(
            "Forgot PIN? There is no reset and no server copy. Encrypted backups cannot be opened without the PIN. Uninstalling deletes the vault on this phone.",
            "PIN ভুলে গেছেন? রিসেট নেই, সার্ভারেও কপি নেই। PIN ছাড়া এনক্রিপ্টেড ব্যাকআপ খুলবে না। আনইনস্টল করলে এই ফোনের ভল্ট মুছে যাবে।"),
            12f, MUTED))
        card.addView(btn(if (bn()) "English" else "বাংলা") {
            prefs.lang = if (bn()) "en" else "bn"; render()
        })
        c.addView(card); screen(c, false)
    }

    private fun biometricUnlock() {
        try {
            val bm = getSystemService(BiometricManager::class.java)
            if (bm == null || bm.canAuthenticate() != BiometricManager.BIOMETRIC_SUCCESS) {
                toast(t("Biometric not available on this phone", "এই ফোনে বায়োমেট্রিক নেই")); return
            }
            val prompt = BiometricPrompt.Builder(this)
                .setTitle("RECALLX")
                .setSubtitle(t("Unlock vault", "ভল্ট খুলুন"))
                .setNegativeButton(t("Use PIN", "PIN ব্যবহার করুন"), mainExecutor) { _, _ -> }
                .build()
            prompt.authenticate(CancellationSignal(), mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        prefs.failedAttempts = 0; prefs.lockUntil = 0
                        unlocked = true; render()
                        if (sessionPin.isBlank()) toast(t(
                            "Unlocked. Enter PIN once before exporting a backup.",
                            "খুলেছে। ব্যাকআপ এক্সপোর্টের আগে একবার PIN লাগবে।"))
                    }
                    override fun onAuthenticationError(code: Int, msg: CharSequence?) {
                        toast(msg?.toString() ?: t("Biometric failed", "বায়োমেট্রিক ব্যর্থ"))
                    }
                })
        } catch (e: Exception) {
            toast(t("Biometric not available", "বায়োমেট্রিক পাওয়া যাচ্ছে না"))
        }
    }

    private fun count(type: String) = Vault.all(this).count { it.type == type }

    private fun renderHome() {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header(c, "Dashboard", "Your Communication. Your Memories. Your Privacy.")
        val grid = card()
        grid.addView(text("📞 Calls saved: ${count("call")}", 16f))
        grid.addView(text("✉️ SMS saved: ${count("sms")}", 16f))
        grid.addView(text("🔔 Notifications saved: ${count("notif")}", 16f))
        grid.addView(text("🎧 Audio files: ${count("audio")}", 16f))
        grid.addView(text("💾 Vault storage: ${Logic.formatSize(Vault.storageBytes(this))}", 16f))
        grid.addView(text(
            "🛡 Last backup: " + if (prefs.lastBackup == 0L) "never"
            else Logic.formatDate(prefs.lastBackup), 16f))
        c.addView(grid)
        val act = card()
        act.addView(text("Quick backup", 16f, TEXT, true))
        act.addView(btn("Backup call log now", true) { snapshotCalls() })
        act.addView(btn("Backup SMS now") { snapshotSms() })
        act.addView(btn("Permissions & notification apps") { tab = "more"; render() })
        c.addView(act)
        val note = card()
        note.addView(text("Honest limits", 16f, CYAN, true))
        note.addView(text("• No automatic two-way call recording (Android restricts it).\n• No deleted-chat recovery.\n• Notifications: only visible text, only apps you select.\n• Everything stays encrypted on this phone. No server upload.", 13f, MUTED))
        c.addView(note)
        screen(c)
    }

    private fun renderList(type: String, title: String, sub: String, filters: List<String>) {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header(c, title, sub)
        val search = input("Search…"); search.setText(query)
        search.setOnEditorActionListener { _, _, _ -> query = search.text.toString(); render(); true }
        c.addView(search)
        c.addView(btn("Search") { query = search.text.toString(); render() })
        if (filters.size > 1) c.addView(btn("Filter: $filter (tap to change)") {
            filter = filters[(filters.indexOf(filter) + 1) % filters.size]; render()
        })
        when (type) {
            "call" -> c.addView(btn("Backup call log now", true) { snapshotCalls() })
            "sms" -> c.addView(btn("Backup SMS now", true) { snapshotSms() })
            "audio" -> c.addView(btn("Import audio file", true) { pickAudio() })
            "notif" -> c.addView(btn("Choose notification apps") { tab = "more"; render() })
        }
        val items = Vault.all(this).filter { r ->
            r.type == type &&
                (if (filter == "Archived") r.archived else !r.archived) &&
                (filter == "All" || filter == "Archived" ||
                    r.body.startsWith(filter) || r.extra == filter) &&
                Logic.matches(query, r.title, r.body, r.extra)
        }.sortedByDescending { it.ts }
        if (items.isEmpty()) {
            val e = card(); e.addView(text("Nothing here yet.", 15f, MUTED)); c.addView(e)
        }
        items.take(200).forEach { r ->
            val card = card()
            card.addView(text(r.title.ifBlank { "(no title)" }, 16f, TEXT, true))
            if (r.body.isNotBlank()) card.addView(text(r.body, 14f))
            card.addView(text(Logic.formatDate(r.ts) +
                if (type == "notif") " • ${r.extra}" else "", 12f, MUTED))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun small(label: String, fn: () -> Unit) = Button(this).apply {
                text = label; isAllCaps = false; textSize = 12f; setTextColor(CYAN)
                setBackgroundColor(Color.TRANSPARENT)
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnClickListener { fn() }
            }
            if (type == "audio") row.addView(small(if (playingId == r.id) "Stop" else "Play") { playAudio(r) })
            if (type == "notif") row.addView(small(if (r.archived) "Unarchive" else "Archive") {
                r.archived = !r.archived; Vault.save(this); render()
            })
            row.addView(small("Delete") {
                AlertDialog.Builder(this).setTitle("Delete this record?")
                    .setMessage("Only the vault copy is deleted.")
                    .setPositiveButton("Delete") { _, _ ->
                        Vault.remove(this, r.id)
                        File(filesDir, "audio/${r.id}.enc").delete(); render()
                    }.setNegativeButton("Cancel", null).show()
            })
            card.addView(row); c.addView(card)
        }
        if (items.size > 200) c.addView(text("Showing latest 200 of ${items.size}. Use search.", 12f, MUTED))
        screen(c)
    }

    private fun granted(perm: String) =
        checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    private fun notifAccess(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        return flat.split(":").any { it.startsWith(packageName) }
    }

    private fun renderMore() {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header(c, "More", "Permissions, backup, security, about")
        // Permission wizard
        val wiz = card()
        wiz.addView(text("Permission setup", 17f, TEXT, true))
        wiz.addView(text("Call log: " + if (granted(Manifest.permission.READ_CALL_LOG)) "allowed ✓" else "not allowed", 14f))
        wiz.addView(btn("Allow call log") { requestPerms(arrayOf(Manifest.permission.READ_CALL_LOG)) })
        wiz.addView(text("SMS: " + if (granted(Manifest.permission.READ_SMS)) "allowed ✓" else "not allowed", 14f))
        wiz.addView(btn("Allow SMS reading") { requestPerms(arrayOf(Manifest.permission.READ_SMS)) })
        wiz.addView(text("Notification access: " + if (notifAccess()) "on ✓" else "off", 14f))
        wiz.addView(btn("Open notification access settings") {
            pickerOpen = true
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            catch (e: Exception) { toast("Settings could not be opened") }
        })
        if (Build.VERSION.SDK_INT >= 33) {
            wiz.addView(text("App notifications: " +
                if (granted(Manifest.permission.POST_NOTIFICATIONS)) "allowed ✓" else "not allowed", 14f))
            wiz.addView(btn("Allow app notifications") {
                requestPerms(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            })
        }
        wiz.addView(text("Audio import uses the system file picker — no permission needed. If a permission was denied permanently, enable it in Android Settings → Apps → RECALLX.", 12f, MUTED))
        c.addView(wiz)
        // Notification apps
        val apps = card()
        apps.addView(text("Notification apps to save", 17f, TEXT, true))
        KNOWN_APPS.forEach { (name, pkg) ->
            val on = pkg in prefs.selectedApps
            apps.addView(btn("$name: " + if (on) "ON ✓" else "OFF") {
                val s = prefs.selectedApps.toMutableSet()
                if (on) s.remove(pkg) else s.add(pkg)
                prefs.selectedApps = s; render()
            })
        }
        val custom = input("Other app package, e.g. com.example.app")
        apps.addView(custom)
        apps.addView(btn("Add custom app") {
            val pkg = custom.text.toString().trim()
            if (pkg.contains(".")) {
                prefs.selectedApps = prefs.selectedApps + pkg; render(); toast("Added $pkg")
            } else toast("Enter a valid package name")
        })
        prefs.selectedApps.filter { s -> KNOWN_APPS.none { it.second == s } }.forEach { pkg ->
            apps.addView(btn("$pkg: ON ✓ (tap to remove)") {
                prefs.selectedApps = prefs.selectedApps - pkg; render()
            })
        }
        c.addView(apps)
        // Backup
        val bk = card()
        bk.addView(text("Encrypted backup", 17f, TEXT, true))
        bk.addView(text("Export creates one encrypted .rcx file (AES-256, your PIN). Keep it safe — without the PIN it cannot be opened.", 13f, MUTED))
        bk.addView(btn("Export encrypted backup", true) {
            if (sessionPin.isBlank()) {
                toast(t("Lock and unlock with PIN first to export",
                    "এক্সপোর্টের আগে লক করে PIN দিয়ে খুলুন")); return@btn
            }
            pickerOpen = true
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                type = "application/octet-stream"; addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_TITLE, "recallx-backup.rcx")
            }, REQ_EXPORT)
        })
        bk.addView(btn("Import encrypted backup") {
            pickerOpen = true
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "*/*"; addCategory(Intent.CATEGORY_OPENABLE)
            }, REQ_IMPORT)
        })
        c.addView(bk)
        // Security
        val sec = card()
        sec.addView(text("Security", 17f, TEXT, true))
        sec.addView(btn("Change PIN") { changePin() })
        sec.addView(btn("Lock now") { unlocked = false; sessionPin = ""; render() })
        c.addView(sec)
        // Language / biometric / reminder
        val prefCard = card()
        prefCard.addView(text(t("Language & extras", "ভাষা ও অন্যান্য"), 17f, TEXT, true))
        prefCard.addView(btn(if (bn()) "Language: বাংলা (tap for English)" else "Language: English (বাংলার জন্য ট্যাপ করুন)") {
            prefs.lang = if (bn()) "en" else "bn"; render()
        })
        prefCard.addView(btn(t("Biometric unlock: ", "বায়োমেট্রিক আনলক: ") +
            if (prefs.biometric) t("ON ✓", "চালু ✓") else t("OFF", "বন্ধ")) {
            prefs.biometric = !prefs.biometric; render()
        })
        prefCard.addView(btn(t("Weekly backup reminder: ", "সাপ্তাহিক ব্যাকআপ রিমাইন্ডার: ") +
            if (prefs.reminder) t("ON ✓", "চালু ✓") else t("OFF", "বন্ধ")) {
            prefs.reminder = !prefs.reminder
            if (prefs.reminder) Reminder.schedule(this) else Reminder.cancel(this)
            render()
        })
        prefCard.addView(text(t(
            "Reminder only notifies you weekly to export a backup yourself. Nothing is uploaded. Android battery limits may delay it.",
            "রিমাইন্ডার শুধু সপ্তাহে একবার মনে করিয়ে দেয় নিজে ব্যাকআপ এক্সপোর্ট করতে। কিছুই আপলোড হয় না। ব্যাটারি সীমায় দেরি হতে পারে।"),
            12f, MUTED))
        c.addView(prefCard)
        // Platform limits
        val lim = card()
        lim.addView(text(t("Platform limits (honest)", "প্ল্যাটফর্ম সীমা (সৎ তথ্য)"), 17f, CYAN, true))
        lim.addView(text(t(
            "• No INTERNET permission: fully offline, no upload, no auto-update check. New versions are manual APK installs.\n• Android 13+ restricted settings may block notification/SMS access for sideloaded APKs — allow RECALLX in App info → ⋮ → Allow restricted settings.\n• Android 15+ may hide sensitive notification text (e.g. OTPs).\n• Google Play restricts SMS/call-log permissions; RECALLX targets direct APK install.\n• Forgot PIN = no reset; encrypted backups stay locked.",
            "• INTERNET পারমিশন নেই: পুরোপুরি অফলাইন, আপলোড নেই, অটো-আপডেট চেক নেই। নতুন সংস্করণ হাতে APK ইনস্টল।\n• Android 13+ restricted settings সাইডলোড APK-তে নোটিফিকেশন/SMS আটকাতে পারে — App info → ⋮ → Allow restricted settings দিন।\n• Android 15+ সংবেদনশীল নোটিফিকেশন টেক্সট (যেমন OTP) লুকাতে পারে।\n• Google Play SMS/কল-লগ পারমিশন সীমিত করে; RECALLX সরাসরি APK ইনস্টলের জন্য।\n• PIN ভুললে রিসেট নেই; এনক্রিপ্টেড ব্যাকআপ লকই থাকবে।"),
            12f, MUTED))
        c.addView(lim)
        // About
        val about = card()
        about.addView(text("About RECALLX v1.1.0", 17f, TEXT, true))
        about.addView(text("Your Communication. Your Memories. Your Privacy.\n\nMade by Nayon Ahamed (NayonCodeX)\nGitHub: https://github.com/NayonCodeX\nFacebook: https://www.facebook.com/NayonAhamedOfficial\n\nLocal only. No server, no upload, no stealth recording.", 13f, MUTED))
        c.addView(about)
        screen(c)
    }

    private fun changePin() {
        val old = input("Current PIN", true); val new1 = input("New PIN (4–8 digits)", true)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), dp(10))
            addView(old); addView(new1)
        }
        AlertDialog.Builder(this).setTitle("Change PIN").setView(box)
            .setPositiveButton("Change") { _, _ ->
                val o = old.text.toString(); val n = new1.text.toString()
                when {
                    !Logic.verifyPin(o, prefs.pinSalt, prefs.pinVerifier) -> toast("Current PIN is wrong")
                    !Logic.validPin(n) -> toast("New PIN must be 4–8 digits")
                    else -> {
                        prefs.pinSalt = Logic.newSalt()
                        prefs.pinVerifier = Logic.pinVerifier(n, prefs.pinSalt)
                        sessionPin = n; toast("PIN changed. Old backup files still need the old PIN.")
                    }
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun requestPerms(perms: Array<String>) {
        pickerOpen = true
        requestPermissions(perms, REQ_PERM)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        pickerOpen = false; render()
    }

    // ---------- Snapshots ----------
    private fun snapshotCalls() {
        if (!granted(Manifest.permission.READ_CALL_LOG)) {
            toast("Allow call log permission first"); tab = "more"; render(); return
        }
        thread {
            try {
                val records = mutableListOf<Record>()
                contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME,
                        CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE),
                    null, null, CallLog.Calls.DATE + " DESC"
                )?.use { cur ->
                    var n = 0
                    while (cur.moveToNext() && n < 2000) {
                        val number = cur.getString(0) ?: ""
                        val name = cur.getString(1) ?: ""
                        val date = cur.getLong(2); val dur = cur.getLong(3); val type = cur.getInt(4)
                        val typeName = Logic.callTypeName(type)
                        records.add(Record(
                            id = Logic.dedupeKey("call", number, "$typeName$dur", date),
                            type = "call",
                            title = if (name.isNotBlank()) "$name ($number)" else number,
                            body = "$typeName • ${Logic.formatDuration(dur)}",
                            extra = typeName, ts = date))
                        n++
                    }
                }
                val added = Vault.addAll(this, records)
                runOnUiThread { toast("Call backup done: $added new records"); render() }
            } catch (e: Exception) {
                runOnUiThread { toast("Call backup failed: ${e.message}") }
            }
        }
    }

    private fun snapshotSms() {
        if (!granted(Manifest.permission.READ_SMS)) {
            toast("Allow SMS permission first"); tab = "more"; render(); return
        }
        thread {
            try {
                val records = mutableListOf<Record>()
                contentResolver.query(
                    Telephony.Sms.CONTENT_URI,
                    arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
                        Telephony.Sms.DATE, Telephony.Sms.TYPE),
                    null, null, Telephony.Sms.DATE + " DESC"
                )?.use { cur ->
                    var n = 0
                    while (cur.moveToNext() && n < 2000) {
                        val addr = cur.getString(0) ?: ""
                        val body = cur.getString(1) ?: ""
                        val date = cur.getLong(2); val type = cur.getInt(3)
                        val box = if (type == Telephony.Sms.MESSAGE_TYPE_SENT) "Sent" else "Inbox"
                        records.add(Record(
                            id = Logic.dedupeKey("sms", addr, body, date),
                            type = "sms", title = addr, body = body, extra = box, ts = date))
                        n++
                    }
                }
                val added = Vault.addAll(this, records)
                runOnUiThread { toast("SMS backup done: $added new records"); render() }
            } catch (e: Exception) {
                runOnUiThread { toast("SMS backup failed: ${e.message}") }
            }
        }
    }

    // ---------- Audio ----------
    private fun pickAudio() {
        pickerOpen = true
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "audio/*"; addCategory(Intent.CATEGORY_OPENABLE)
        }, REQ_AUDIO)
    }

    private fun playAudio(r: Record) {
        try {
            if (playingId == r.id) {
                player?.stop(); player?.release(); player = null; playingId = ""
                File(cacheDir, "play_${r.id}.tmp").delete(); render(); return
            }
            player?.release()
            val enc = File(filesDir, "audio/${r.id}.enc")
            if (!enc.exists()) { toast("Audio file missing"); return }
            val tmp = File(cacheDir, "play_${r.id}.tmp")
            tmp.writeBytes(KeyCrypto.decrypt(enc.readBytes()))
            player = MediaPlayer().apply {
                setDataSource(tmp.absolutePath); prepare(); start()
                setOnCompletionListener { playingId = ""; tmp.delete(); render() }
            }
            playingId = r.id; render()
        } catch (e: Exception) { toast("Cannot play: ${e.message}") }
    }

    // ---------- Activity results ----------
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        pickerOpen = false
        val uri: Uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_AUDIO -> thread {
                try {
                    var name = "audio"
                    contentResolver.query(uri, null, null, null, null)?.use { cur ->
                        if (cur.moveToFirst()) {
                            val i = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (i >= 0) name = cur.getString(i) ?: name
                        }
                    }
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw Exception("Could not read file")
                    val id = Logic.dedupeKey("audio", name, bytes.size.toString(),
                        System.currentTimeMillis())
                    val dir = File(filesDir, "audio").apply { mkdirs() }
                    File(dir, "$id.enc").writeBytes(KeyCrypto.encrypt(bytes))
                    Vault.addAll(this, listOf(Record(
                        id = id, type = "audio", title = name,
                        body = Logic.formatSize(bytes.size.toLong()),
                        extra = name.substringAfterLast('.', ""), ts = System.currentTimeMillis())))
                    runOnUiThread { toast("Audio imported & encrypted"); render() }
                } catch (e: Exception) {
                    runOnUiThread { toast("Import failed: ${e.message}") }
                }
            }
            REQ_EXPORT -> thread {
                try {
                    val encrypted = Logic.encryptBackup(Vault.exportJson(this), sessionPin)
                    contentResolver.openOutputStream(uri)?.use {
                        it.write(encrypted.toByteArray(Charsets.UTF_8))
                    } ?: throw Exception("Could not write file")
                    prefs.lastBackup = System.currentTimeMillis()
                    runOnUiThread { toast("Encrypted backup exported"); render() }
                } catch (e: Exception) {
                    runOnUiThread { toast("Export failed: ${e.message}") }
                }
            }
            REQ_IMPORT -> {
                val pinInput = input("Backup PIN", true)
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(10), dp(20), dp(10)); addView(pinInput)
                }
                AlertDialog.Builder(this).setTitle("Enter backup PIN").setView(box)
                    .setPositiveButton("Import") { _, _ ->
                        val pin = pinInput.text.toString()
                        thread {
                            try {
                                val text = contentResolver.openInputStream(uri)?.use {
                                    it.readBytes().toString(Charsets.UTF_8)
                                } ?: throw Exception("Could not read file")
                                val plain = Logic.decryptBackup(text, pin)
                                val added = Vault.importJson(this, plain)
                                runOnUiThread { toast("Backup imported: $added new records"); render() }
                            } catch (e: Exception) {
                                runOnUiThread { toast("Import failed — wrong PIN or bad file") }
                            }
                        }
                    }.setNegativeButton("Cancel", null).show()
            }
        }
    }
}
