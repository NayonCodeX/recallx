package com.nayoncodex.recallx

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Android Keystore AES-256-GCM encryption for the local vault + imported audio. */
object KeyCrypto {
    private const val ALIAS = "recallx_vault_key"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build()
        )
        return gen.generateKey()
    }
    fun encrypt(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(data)
    }
    fun decrypt(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return c.doFinal(data.copyOfRange(12, data.size))
    }
}

class Prefs(context: Context) {
    private val p: SharedPreferences =
        context.getSharedPreferences("recallx_prefs", Context.MODE_PRIVATE)
    var pinSalt: String get() = p.getString("pin_salt", "")!!
        set(v) = p.edit().putString("pin_salt", v).apply()
    var pinVerifier: String get() = p.getString("pin_verifier", "")!!
        set(v) = p.edit().putString("pin_verifier", v).apply()
    var selectedApps: Set<String>
        get() = p.getStringSet("apps", setOf("com.whatsapp", "com.facebook.orca"))!!.toSet()
        set(v) = p.edit().putStringSet("apps", v).apply()
    var lastBackup: Long get() = p.getLong("last_backup", 0)
        set(v) = p.edit().putLong("last_backup", v).apply()
    var lang: String get() = p.getString("lang", "en")!!
        set(v) = p.edit().putString("lang", v).apply()
    var failedAttempts: Int get() = p.getInt("failed", 0)
        set(v) = p.edit().putInt("failed", v).apply()
    var lockUntil: Long get() = p.getLong("lock_until", 0)
        set(v) = p.edit().putLong("lock_until", v).apply()
    var biometric: Boolean get() = p.getBoolean("biometric", false)
        set(v) = p.edit().putBoolean("biometric", v).apply()
    var reminder: Boolean get() = p.getBoolean("reminder", false)
        set(v) = p.edit().putBoolean("reminder", v).apply()
}

/**
 * Encrypted local vault. Records are independent snapshots: deleting the
 * original call/SMS/notification on the phone does not delete the vault copy,
 * and the vault never claims to recover anything Android did not expose.
 */
object Vault {
    private var cache: MutableList<Record>? = null

    @Synchronized
    fun all(context: Context): MutableList<Record> {
        cache?.let { return it }
        val f = File(context.filesDir, "vault.enc")
        val list = mutableListOf<Record>()
        if (f.exists()) {
            try {
                val plain = String(KeyCrypto.decrypt(f.readBytes()), Charsets.UTF_8)
                val root = Json.parse(plain) as? Map<*, *>
                (root?.get("records") as? List<*>)?.forEach {
                    (it as? Map<*, *>)?.let { m -> list.add(Record.fromMap(m)) }
                }
            } catch (e: Exception) {
                // Never silently destroy: keep corrupted vault aside for manual recovery
                try { f.renameTo(File(context.filesDir, "vault.corrupt-${System.currentTimeMillis()}.enc")) }
                catch (_: Exception) { }
            }
        }
        cache = list
        return list
    }

    @Synchronized
    fun save(context: Context) {
        val records = cache ?: return
        val json = Json.write(mapOf("v" to 1, "records" to records.map { it.toMap() }))
        File(context.filesDir, "vault.enc")
            .writeBytes(KeyCrypto.encrypt(json.toByteArray(Charsets.UTF_8)))
    }

    /** Adds records, skipping duplicates. Returns how many were new. */
    @Synchronized
    fun addAll(context: Context, new: List<Record>): Int {
        val records = all(context)
        val ids = records.map { it.id }.toHashSet()
        var added = 0
        for (r in new) if (ids.add(r.id)) { records.add(r); added++ }
        if (added > 0) { records.sortByDescending { it.ts }; save(context) }
        return added
    }

    /** Notification upsert by stable key id (updates replace, no duplicates). */
    @Synchronized
    fun upsert(context: Context, r: Record) {
        val merged = Logic.upsert(all(context), r)
        cache = merged.toMutableList(); save(context)
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        all(context).removeAll { it.id == id }; save(context)
    }

    fun storageBytes(context: Context): Long {
        var total = File(context.filesDir, "vault.enc").length()
        File(context.filesDir, "audio").listFiles()?.forEach { total += it.length() }
        return total
    }

    /** Full export payload (records + imported audio as base64) for encrypted backup. */
    fun exportJson(context: Context): String {
        val audio = HashMap<String, String>()
        all(context).filter { it.type == "audio" }.forEach { r ->
            val f = File(context.filesDir, "audio/${r.id}.enc")
            if (f.exists()) try {
                audio[r.id] = Base64.getEncoder().encodeToString(KeyCrypto.decrypt(f.readBytes()))
            } catch (e: Exception) { /* skip unreadable */ }
        }
        return Json.write(
            mapOf("app" to "RECALLX", "v" to 1,
                "records" to all(context).map { it.toMap() }, "audio" to audio)
        )
    }

    /** Imports a decrypted backup payload, merging with dedupe. Returns new record count. */
    @Synchronized
    fun importJson(context: Context, json: String): Int {
        val root = Json.parse(json) as? Map<*, *> ?: throw Exception("Bad backup file")
        val records = (root["records"] as? List<*>)?.mapNotNull {
            (it as? Map<*, *>)?.let { m -> Record.fromMap(m) }
        } ?: emptyList()
        val added = addAll(context, records)
        val audio = root["audio"] as? Map<*, *>
        audio?.forEach { (k, v) ->
            if (!k.toString().matches(Regex("[A-Za-z0-9_-]{1,64}"))) return@forEach
            try {
                val dir = File(context.filesDir, "audio").apply { mkdirs() }
                val bytes = Base64.getDecoder().decode(v.toString())
                File(dir, "$k.enc").writeBytes(KeyCrypto.encrypt(bytes))
            } catch (e: Exception) { /* skip */ }
        }
        return added
    }
}
