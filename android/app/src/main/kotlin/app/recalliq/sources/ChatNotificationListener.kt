package app.recalliq.sources

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.recalliq.data.sources.TextSource
import app.recalliq.data.sources.TextSources
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Chat apps give other apps no way to read their messages. With Notification access, which the user
 * grants in Android settings, the text of new chat notifications is indexed on the phone from now on.
 * Only the chat apps below are read; everything else is ignored, and nothing is sent anywhere.
 */
@AndroidEntryPoint
class ChatNotificationListener : NotificationListenerService() {
    @Inject lateinit var sources: TextSources
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val app = CHAT_APPS[sbn.packageName] ?: return
        if (!sources.enabled(TextSource.CHATS)) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        // A conversation notification lists its messages; take the newest, the one that just arrived.
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { (it as? android.os.Bundle)?.getCharSequence("text")?.toString() }
        val text = (messages?.lastOrNull() ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())?.trim().orEmpty()
        if (title.isEmpty() || text.isEmpty() || PLACEHOLDER.containsMatchIn(text) || PLACEHOLDER.containsMatchIn(title)) return
        val id = "${sbn.packageName}-${(title + text).hashCode()}-${sbn.postTime / 60_000}"
        scope.launch { sources.addMessage(id, sbn.postTime, "$app message from $title\n$text") }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        val CHAT_APPS = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "org.telegram.messenger" to "Telegram",
            "org.thoughtcrime.securesms" to "Signal",
            "com.google.android.apps.messaging" to "Messages",
            // Email: the sender, subject and preview shown in the notification, for bills and offers.
            "com.google.android.gm" to "Gmail",
            "com.microsoft.office.outlook" to "Outlook",
            "com.yahoo.mobile.client.android.mail" to "Yahoo Mail",
        )
        /** Notifications that are not a message: counts, call alerts, backups, "checking for new messages". */
        val PLACEHOLDER = Regex(
            """^\d+ new messages?|messages? from \d+ chats|checking for new messages|backup|incoming (?:voice |video )?call|ongoing (?:voice |video )?call|missed (?:voice |video )?call|^this message was deleted$|^📷 photo$|^🎤 voice message|^waiting for this message""",
            RegexOption.IGNORE_CASE,
        )
    }
}
