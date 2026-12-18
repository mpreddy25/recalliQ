package app.recalliq.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.recalliq.domain.model.FamilyMember
import app.recalliq.domain.model.Pick
import app.recalliq.domain.model.Profile
import app.recalliq.domain.port.ProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** About you: the user's name and family, AES-GCM encrypted with a key that stays in the Android Keystore. Never backed up. */
class EncryptedProfileStore(private val context: Context) : ProfileStore {

    @Volatile private var cached: Profile? = null

    override suspend fun load(): Profile = cached ?: withContext(Dispatchers.IO) {
        val file = file()
        val profile = if (!file.exists()) Profile() else runCatching {
            val bytes = file.readBytes()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
            fromJson(String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)))
        }.getOrDefault(Profile())
        profile.also { cached = it }
    }

    override suspend fun save(profile: Profile) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val tmp = File(file().path + ".tmp")
        tmp.writeBytes(cipher.iv + cipher.doFinal(toJson(profile).toByteArray()))
        tmp.renameTo(file())
        cached = profile
    }

    private fun file() = File(context.noBackupFilesDir, FILE_NAME)

    private fun toJson(p: Profile) = JSONObject().put("name", p.name)
        .put("family", JSONArray(p.family.map { JSONObject().put("relation", it.relation).put("name", it.name) }))
        .put("aliases", JSONObject(p.aliases as Map<*, *>))
        .put("picks", JSONObject().also { o -> p.picks.forEach { (k, v) -> o.put(k, JSONObject().put("key", v.key).put("count", v.count)) } })
        .toString()

    private fun fromJson(s: String): Profile {
        val o = JSONObject(s)
        val family = o.optJSONArray("family") ?: JSONArray()
        val aliases = o.optJSONObject("aliases")?.let { a -> a.keys().asSequence().associateWith { a.optString(it) } }.orEmpty()
        val picks = o.optJSONObject("picks")?.let { a -> a.keys().asSequence().associateWith { k -> a.getJSONObject(k).let { Pick(it.optString("key"), it.optInt("count", 1)) } } }.orEmpty()
        return Profile(o.optString("name"), (0 until family.length()).map { family.getJSONObject(it) }.map { FamilyMember(it.optString("relation"), it.optString("name")) }, aliases, picks)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "recalliq_profile_key"
        const val FILE_NAME = "profile.bin"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
