package com.genivibe.apps.sandguard.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.genivibe.apps.sandguard.core.CredentialMatcher
import com.genivibe.apps.sandguard.core.SiteCredential
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Saved logins, encrypted at rest with a key held in the Android Keystore.
 *
 * The key never leaves the keystore, so the file on disk is useless on its own.
 * Access to what is inside is gated by [com.genivibe.apps.sandguard.security.BiometricGate]
 * in the UI rather than by the key itself: a key that demands authentication per
 * operation cannot be used to render the list at all, and a session that has to
 * re-prompt mid-login is a session people work around.
 */
class CredentialStore(context: Context) {

    private val file = File(context.filesDir, "credentials.bin")
    private val lock = Any()

    private val _credentials = MutableStateFlow(read())
    val credentials: StateFlow<List<SiteCredential>> = _credentials.asStateFlow()

    fun all(): List<SiteCredential> = _credentials.value

    /** The saved logins for a page, best match first. */
    fun candidatesFor(url: String): List<SiteCredential> =
        CredentialMatcher.candidatesFor(url, all())

    fun upsert(credential: SiteCredential): SiteCredential = synchronized(lock) {
        val stored = credential.copy(
            id = credential.id.ifBlank { UUID.randomUUID().toString() },
            host = CredentialMatcher.normaliseHost(credential.host),
        )
        val existing = all().indexOfFirst { it.id == stored.id }
        val updated = if (existing >= 0) {
            all().toMutableList().also { it[existing] = stored }
        } else {
            all() + stored
        }
        write(updated)
        stored
    }

    fun delete(id: String): Unit = synchronized(lock) {
        write(all().filterNot { it.id == id })
    }

    /** Records that a login was used, so the chooser can offer it first. */
    fun markUsed(id: String, now: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        write(all().map { if (it.id == id) it.copy(lastUsedAt = now) else it })
    }

    private fun read(): List<SiteCredential> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val raw = file.readBytes()
            if (raw.size <= IV_LENGTH) return emptyList()

            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, raw, 0, IV_LENGTH))
            }
            val json = String(cipher.doFinal(raw, IV_LENGTH, raw.size - IV_LENGTH), Charsets.UTF_8)

            val array = JSONArray(json)
            (0 until array.length()).map { position ->
                val entry = array.getJSONObject(position)
                SiteCredential(
                    id = entry.getString("id"),
                    host = entry.getString("host"),
                    username = entry.optString("username"),
                    password = entry.optString("password"),
                    totpSecret = entry.optString("totpSecret"),
                    label = entry.optString("label"),
                    lastUsedAt = entry.optLong("lastUsedAt"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun write(credentials: List<SiteCredential>) {
        val array = JSONArray()
        for (credential in credentials) {
            array.put(
                JSONObject()
                    .put("id", credential.id)
                    .put("host", credential.host)
                    .put("username", credential.username)
                    .put("password", credential.password)
                    .put("totpSecret", credential.totpSecret)
                    .put("label", credential.label)
                    .put("lastUsedAt", credential.lastUsedAt),
            )
        }

        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(array.toString().toByteArray(Charsets.UTF_8))
        file.writeBytes(cipher.iv + encrypted)

        _credentials.value = credentials
    }

    private fun key(): SecretKey {
        val keystore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (keystore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "sandguard.credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_BITS = 128
    }
}
