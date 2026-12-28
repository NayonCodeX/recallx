package com.nayoncodex.recallx

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Pure logic (unit-testable on JVM): PIN KDF, backup crypto, dedupe, search, JSON. */
object Logic {
    fun isNewer(remote: Int, local: Int) = remote > local
    fun validPin(pin: String) = pin.length in 4..8 && pin.all { it.isDigit() }

    fun newSalt(): String {
        val b = ByteArray(16); SecureRandom().nextBytes(b)
        return Base64.getEncoder().encodeToString(b)
    }

    private fun pbkdf2(pin: String, saltB64: String, bits: Int): ByteArray {
        val salt = Base64.getDecoder().decode(saltB64)
        val spec = PBEKeySpec(pin.toCharArray(), salt, 120_000, bits)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun pinVerifier(pin: String, saltB64: String): String =
        Base64.getEncoder().encodeToString(pbkdf2(pin, saltB64, 256))

    fun verifyPin(pin: String, saltB64: String, verifier: String): Boolean {
        if (saltB64.isBlank() || verifier.isBlank()) return false
        return MessageDigest.isEqual(
            pinVerifier(pin, saltB64).toByteArray(), verifier.toByteArray()
        )
    }

    /** Encrypted backup: "RCX1." + b64(salt) + "." + b64(iv+ciphertext), AES-256-GCM, PBKDF2 key. */
    fun encryptBackup(plain: String, pin: String): String {
        val salt = newSalt()
        val key = SecretKeySpec(pbkdf2(pin, salt, 256), "AES")
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "RCX1." + salt + "." + Base64.getEncoder().encodeToString(iv + ct)
    }

    fun decryptBackup(data: String, pin: String): String {
        val parts = data.trim().split(".")
        require(parts.size == 3 && parts[0] == "RCX1") { "Not a RECALLX backup" }
        val key = SecretKeySpec(pbkdf2(pin, parts[1], 256), "AES")
        val raw = Base64.getDecoder().decode(parts[2])
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        return String(cipher.doFinal(raw.copyOfRange(12, raw.size)), Charsets.UTF_8)
    }

    fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** Wrong-PIN lockout: 5 free tries, then escalating wait (seconds). */
    fun lockoutSeconds(failedAttempts: Int): Long = when {
        failedAttempts < 5 -> 0
        failedAttempts == 5 -> 30
        failedAttempts == 6 -> 60
        failedAttempts == 7 -> 300
        failedAttempts == 8 -> 900
        else -> 3600
    }
    /** Stable id from Android notification key: updates replace, never duplicate. */
    fun notifId(notificationKey: String): String = "notif-" + sha256Hex(notificationKey).substring(0, 24)
    /** Pure upsert: same id replaces content, keeps archived flag. Returns new list. */
    fun upsert(records: List<Record>, r: Record): List<Record> {
        val old = records.firstOrNull { it.id == r.id }
        val merged = if (old != null) r.copy(archived = old.archived) else r
        return (records.filter { it.id != r.id } + merged).sortedByDescending { it.ts }
    }
    fun dedupeKey(type: String, title: String, body: String, ts: Long): String =
        sha256Hex("$type|$title|$body|$ts").substring(0, 24)

    fun formatDuration(sec: Long): String = when {
        sec < 60 -> "${sec}s"
        sec < 3600 -> "${sec / 60}m ${sec % 60}s"
        else -> "${sec / 3600}h ${(sec % 3600) / 60}m"
    }

    fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / 1048576.0)
    }

    fun formatDate(ts: Long): String =
        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(ts))

    fun callTypeName(type: Int): String = when (type) {
        1 -> "Incoming"; 2 -> "Outgoing"; 3 -> "Missed"; 5 -> "Rejected"; 6 -> "Blocked"
        else -> "Call"
    }

    fun matches(query: String, vararg fields: String): Boolean {
        if (query.isBlank()) return true
        val q = query.trim().lowercase()
        return fields.any { it.lowercase().contains(q) }
    }
}

data class Record(
    val id: String, val type: String, val title: String, val body: String,
    val extra: String, val ts: Long, var archived: Boolean = false
) {
    fun toMap(): Map<String, Any?> = mapOf(
        "id" to id, "type" to type, "title" to title, "body" to body,
        "extra" to extra, "ts" to ts, "archived" to archived
    )
    companion object {
        fun fromMap(m: Map<*, *>): Record = Record(
            m["id"]?.toString() ?: "", m["type"]?.toString() ?: "",
            m["title"]?.toString() ?: "", m["body"]?.toString() ?: "",
            m["extra"]?.toString() ?: "",
            (m["ts"] as? Number)?.toLong() ?: 0L,
            m["archived"] == true
        )
    }
}

/** Minimal JSON writer/parser (no dependency; unit-testable). */
object Json {
    fun write(v: Any?): String = when (v) {
        null -> "null"
        is String -> quote(v)
        is Number, is Boolean -> v.toString()
        is Map<*, *> -> v.entries.joinToString(",", "{", "}") { quote(it.key.toString()) + ":" + write(it.value) }
        is List<*> -> v.joinToString(",", "[", "]") { write(it) }
        else -> quote(v.toString())
    }
    private fun quote(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        return sb.append('"').toString()
    }
    fun parse(text: String): Any? = Parser(text).parseValue()

    private class Parser(private val s: String) {
        private var i = 0
        fun parseValue(): Any? { skip(); return value() }
        private fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun value(): Any? {
            skip(); if (i >= s.length) return null
            return when (s[i]) {
                '{' -> obj(); '[' -> arr(); '"' -> str()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> num()
            }
        }
        private fun expect(w: String) { require(s.startsWith(w, i)) { "bad json" }; i += w.length }
        private fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>(); i++; skip()
            if (i < s.length && s[i] == '}') { i++; return m }
            while (true) {
                skip(); val k = str(); skip(); require(i < s.length && s[i] == ':'); i++
                m[k] = value(); skip()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == '}') { i++; break }
            }
            return m
        }
        private fun arr(): List<Any?> {
            val l = ArrayList<Any?>(); i++; skip()
            if (i < s.length && s[i] == ']') { i++; return l }
            while (true) {
                l.add(value()); skip()
                if (i < s.length && s[i] == ',') { i++; continue }
                if (i < s.length && s[i] == ']') { i++; break }
            }
            return l
        }
        private fun str(): String {
            require(s[i] == '"'); i++; val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                if (c == '"') break
                if (c == '\\' && i < s.length) {
                    when (val e = s[i++]) {
                        'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                } else sb.append(c)
            }
            return sb.toString()
        }
        private fun num(): Number {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: 0
        }
    }
}
