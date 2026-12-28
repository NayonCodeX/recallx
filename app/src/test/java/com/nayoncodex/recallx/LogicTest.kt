package com.nayoncodex.recallx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LogicTest {
    @Test fun pinValidation() {
        assertTrue(Logic.validPin("1234")); assertTrue(Logic.validPin("12345678"))
        assertFalse(Logic.validPin("123")); assertFalse(Logic.validPin("123456789"))
        assertFalse(Logic.validPin("12a4"))
    }
    @Test fun pinVerify() {
        val salt = Logic.newSalt()
        val v = Logic.pinVerifier("4321", salt)
        assertTrue(Logic.verifyPin("4321", salt, v))
        assertFalse(Logic.verifyPin("4322", salt, v))
        assertFalse(Logic.verifyPin("4321", "", ""))
    }
    @Test fun backupRoundtrip() {
        val enc = Logic.encryptBackup("hello vault ✓", "1234")
        assertTrue(enc.startsWith("RCX1."))
        assertEquals("hello vault ✓", Logic.decryptBackup(enc, "1234"))
    }
    @Test fun backupWrongPinFails() {
        val enc = Logic.encryptBackup("secret", "1234")
        try { Logic.decryptBackup(enc, "9999"); fail("should throw") }
        catch (e: Exception) { /* expected: GCM auth failure */ }
    }
    @Test fun dedupeStableAndDistinct() {
        val a = Logic.dedupeKey("sms", "017", "hi", 1000)
        assertEquals(a, Logic.dedupeKey("sms", "017", "hi", 1000))
        assertFalse(a == Logic.dedupeKey("sms", "017", "hi2", 1000))
    }
    @Test fun jsonRoundtrip() {
        val r = Record("id1", "sms", "017\"x", "line1\nline2 ✓", "Inbox", 123456789L, true)
        val json = Json.write(mapOf("records" to listOf(r.toMap())))
        val root = Json.parse(json) as Map<*, *>
        val back = Record.fromMap((root["records"] as List<*>)[0] as Map<*, *>)
        assertEquals(r, back)
    }
    @Test fun pinLockoutEscalates() {
        assertEquals(0L, Logic.lockoutSeconds(0)); assertEquals(0L, Logic.lockoutSeconds(4))
        assertEquals(30L, Logic.lockoutSeconds(5)); assertEquals(60L, Logic.lockoutSeconds(6))
        assertEquals(300L, Logic.lockoutSeconds(7)); assertEquals(3600L, Logic.lockoutSeconds(20))
    }
    @Test fun notificationUpdateDedupesByKey() {
        val id = Logic.notifId("0|com.whatsapp|1|null|1000")
        assertEquals(id, Logic.notifId("0|com.whatsapp|1|null|1000"))
        assertFalse(id == Logic.notifId("0|com.whatsapp|2|null|1000"))
        val first = Record(id, "notif", "WhatsApp: Rahim", "hi", "com.whatsapp", 1000, true)
        val update = Record(id, "notif", "WhatsApp: Rahim", "hi there", "com.whatsapp", 2000)
        val merged = Logic.upsert(listOf(first), update)
        assertEquals(1, merged.size)
        assertEquals("hi there", merged[0].body)
        assertTrue(merged[0].archived) // archived flag preserved on update
        val other = Record(Logic.notifId("k2"), "notif", "X", "y", "com.x", 3000)
        assertEquals(2, Logic.upsert(merged, other).size)
    }
    @Test fun searchAndFormat() {
        assertTrue(Logic.matches("rahim", "Rahim Uddin", "hi"))
        assertTrue(Logic.matches("", "anything"))
        assertFalse(Logic.matches("xyz", "Rahim"))
        assertEquals("1m 5s", Logic.formatDuration(65))
        assertEquals("Incoming", Logic.callTypeName(1))
        assertEquals("Missed", Logic.callTypeName(3))
        assertTrue(Logic.isNewer(2, 1)); assertFalse(Logic.isNewer(1, 1))
    }
}
