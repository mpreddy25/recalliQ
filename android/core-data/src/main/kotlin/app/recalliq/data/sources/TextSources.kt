package app.recalliq.data.sources

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.provider.Telephony
import android.util.Log
import app.recalliq.domain.answer.PeopleInQuestion
import app.recalliq.domain.model.FamilyMember
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.IngestItemUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The extra on-phone sources, each off until the user switches it on in Privacy → Sources. */
enum class TextSource { CONTACTS, SMS, CHATS }

fun savedAt(millis: Long): String =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).truncatedTo(ChronoUnit.SECONDS).toString()

/**
 * Contacts, SMS and chat messages, read on the phone through Android's own providers and indexed like
 * any file. Nothing is sent anywhere. Each source remembers how far it got, so a run only reads what is new.
 */
class TextSources(private val context: Context, private val ingest: IngestItemUseCase) {
    private val prefs = context.getSharedPreferences("text_sources", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    fun enabled(source: TextSource) = prefs.getBoolean("on_$source", false)
    fun count(source: TextSource) = prefs.getInt("count_$source", 0)

    fun setEnabled(source: TextSource, on: Boolean) {
        prefs.edit().putBoolean("on_$source", on).apply { if (on) putLong("since_$source", 0) }.apply()
    }

    fun permitted(source: TextSource): Boolean = when (source) {
        TextSource.CONTACTS -> granted(Manifest.permission.READ_CONTACTS)
        TextSource.SMS -> granted(Manifest.permission.READ_SMS)
        TextSource.CHATS -> android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?.contains(context.packageName) == true
    }

    private fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Reads whatever is new in contacts and SMS. Chat messages arrive one by one through [addMessage]. */
    suspend fun run() = mutex.withLock {
        withContext(Dispatchers.IO) {
            for (source in listOf(TextSource.CONTACTS, TextSource.SMS)) {
                if (!enabled(source) || !permitted(source)) continue
                val since = prefs.getLong("since_$source", 0)
                val started = System.currentTimeMillis()
                val items = runCatching { if (source == TextSource.CONTACTS) contacts(since) else sms(since) }
                    .onFailure { Log.w(TAG, "$source unreadable: ${it.javaClass.simpleName}") }.getOrNull() ?: continue
                var added = 0
                for (raw in items) if (ingest(raw, OcrResult(raw.text.orEmpty(), emptyList())) is IngestItemUseCase.Result.Indexed) added++
                prefs.edit().putLong("since_$source", started).putInt("count_$source", count(source) + added).apply()
                Log.i(TAG, "$source read=${items.size} indexed=$added")
            }
        }
    }

    /** One chat message from a notification, or one day of an exported chat. OTPs are dropped by ingest. */
    suspend fun addMessage(id: String, millis: Long, text: String): Boolean {
        val raw = RawItem(id, SourceKind.CHAT, "chat:$id", "text/plain", savedAt(millis), text)
        val indexed = ingest(raw, OcrResult(text, emptyList())) is IngestItemUseCase.Result.Indexed
        if (indexed) prefs.edit().putInt("count_${TextSource.CHATS}", count(TextSource.CHATS) + 1).apply()
        return indexed
    }

    /** One item per contact: name first, then numbers, emails, birthday, organisation, nickname and relations. */
    @SuppressLint("Range")
    private fun contacts(since: Long): List<RawItem> {
        val rows = HashMap<Long, Contact>()
        val projection = arrayOf(
            ContactsContract.Data.CONTACT_ID, ContactsContract.Data.LOOKUP_KEY, ContactsContract.Data.DISPLAY_NAME,
            ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3,
            ContactsContract.Data.CONTACT_LAST_UPDATED_TIMESTAMP,
        )
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI, projection,
            "${ContactsContract.Data.CONTACT_LAST_UPDATED_TIMESTAMP} > ?", arrayOf(since.toString()), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val contact = rows.getOrPut(id) { Contact(c.getString(1) ?: id.toString(), c.getString(2).orEmpty(), c.getLong(7)) }
                val value = c.getString(4)?.trim().orEmpty()
                if (value.isEmpty()) continue
                val type = c.getInt(5)
                when (c.getString(3)) {
                    CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> contact.lines += "Mobile: $value"
                    CommonDataKinds.Email.CONTENT_ITEM_TYPE -> contact.lines += "Email: $value"
                    CommonDataKinds.Event.CONTENT_ITEM_TYPE -> if (type == CommonDataKinds.Event.TYPE_BIRTHDAY) contact.lines += "Birthday: $value"
                    CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> contact.organisation = value
                    CommonDataKinds.Nickname.CONTENT_ITEM_TYPE -> contact.lines += "Nickname: $value"
                    CommonDataKinds.Relation.CONTENT_ITEM_TYPE -> contact.lines += "${relationLabel(type, c.getString(6))}: $value"
                }
            }
        }
        return rows.values.filter { it.name.isNotBlank() }.map { k ->
            val text = (listOf(k.name) + listOfNotNull(k.organisation) + k.lines.distinct()).joinToString("\n")
            RawItem("contact-${k.lookup}", SourceKind.CONTACT, Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, k.lookup).toString(), "text/plain", savedAt(k.updated), text)
        }
    }

    private fun relationLabel(type: Int, custom: String?): String =
        if (type == CommonDataKinds.BaseTypes.TYPE_CUSTOM && !custom.isNullOrBlank()) custom
        else CommonDataKinds.Relation.getTypeLabel(context.resources, type, custom).toString()

    private class Contact(val lookup: String, val name: String, val updated: Long) {
        var organisation: String? = null
        val lines = mutableListOf<String>()
    }

    private fun sms(since: Long): List<RawItem> {
        val out = mutableListOf<RawItem>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} > ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} DESC LIMIT $MAX_SMS",
        )?.use { c ->
            while (c.moveToNext()) {
                val body = c.getString(2)?.trim().orEmpty()
                if (body.isEmpty()) continue
                val id = c.getLong(0)
                out += RawItem("sms-$id", SourceKind.SMS, "content://sms/$id", "text/plain", savedAt(c.getLong(3)), "SMS from ${c.getString(1).orEmpty()}\n$body")
            }
        }
        return out
    }

    /**
     * "My brother" from Contacts: relations saved on the user's own contact card, and contacts saved
     * under a family word, such as "Amma" or "Anna". Names the user typed in About you come first.
     */
    fun familyFromContacts(): List<FamilyMember> {
        if (!enabled(TextSource.CONTACTS) || !permitted(TextSource.CONTACTS)) return emptyList()
        val out = mutableListOf<FamilyMember>()
        runCatching {
            context.contentResolver.query(
                Uri.withAppendedPath(ContactsContract.Profile.CONTENT_URI, ContactsContract.Contacts.Data.CONTENT_DIRECTORY),
                arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3),
                "${ContactsContract.Data.MIMETYPE} = ?", arrayOf(CommonDataKinds.Relation.CONTENT_ITEM_TYPE), null,
            )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { out += FamilyMember(relationLabel(c.getInt(2), c.getString(3)), it) } }
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data.DISPLAY_NAME, ContactsContract.Data.DATA1),
                "${ContactsContract.Data.MIMETYPE} = ?", arrayOf(CommonDataKinds.Nickname.CONTENT_ITEM_TYPE), null,
            )?.use { c -> while (c.moveToNext()) familyWord(c.getString(1))?.let { r -> c.getString(0)?.let { out += FamilyMember(r, it) } } }
            context.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)
                ?.use { c -> while (c.moveToNext()) c.getString(0)?.let { name -> familyWord(name)?.let { out += FamilyMember(it, name) } } }
        }.onFailure { Log.w(TAG, "relations unreadable: ${it.javaClass.simpleName}") }
        // Only a relation that points at one person is used: two contacts called "Bro" would be a guess.
        return out.groupBy { PeopleInQuestion.relationOf(it.relation) }.filterKeys { it != null }
            .mapNotNull { (_, people) -> people.distinctBy { it.name.lowercase() }.singleOrNull() }
    }

    /** "Amma", "Anna Hyd", "Bro": a contact saved under a family word. */
    private fun familyWord(name: String?): String? {
        val first = name?.trim()?.split(Regex("\\s+"))?.firstOrNull() ?: return null
        return PeopleInQuestion.relationOf(first)?.takeIf { (name.trim().split(Regex("\\s+")).size) <= 2 }
    }

    private companion object {
        const val TAG = "TextSources"
        const val MAX_SMS = 20_000
    }
}
