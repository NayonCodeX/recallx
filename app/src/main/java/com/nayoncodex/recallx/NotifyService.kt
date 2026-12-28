package com.nayoncodex.recallx

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Saves only notification content Android actually exposes, only for apps the
 * user selected in RECALLX. No private database access, no deleted-chat claims.
 */
class NotifyService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        try {
            if (n.packageName == packageName) return
            val prefs = Prefs(this)
            if (n.packageName !in prefs.selectedApps) return
            val extras = n.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            if (title.isBlank() && text.isBlank()) return
            val appName = try {
                packageManager.getApplicationLabel(
                    packageManager.getApplicationInfo(n.packageName, 0)
                ).toString()
            } catch (e: Exception) { n.packageName }
            val ts = if (n.postTime > 0) n.postTime else System.currentTimeMillis()
            val conv = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""
            Vault.upsert(this, Record(
                id = Logic.notifId(n.key ?: (n.packageName + "|" + n.id + "|" + n.tag)),
                type = "notif",
                title = "$appName: $title" + if (conv.isNotBlank()) " ($conv)" else "",
                body = text, extra = n.packageName, ts = ts))
        } catch (e: Exception) { /* never crash the listener */ }
    }
}
