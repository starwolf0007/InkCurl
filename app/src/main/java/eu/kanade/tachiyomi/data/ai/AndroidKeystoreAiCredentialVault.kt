package eu.kanade.tachiyomi.data.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.ai.AiCredentialVault
import tachiyomi.domain.ai.AiPreferences
import tachiyomi.domain.ai.AiProviderId
import tachiyomi.domain.ai.normalizeAiApiKey
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Device-local API key vault backed by Android Keystore (AES-256-GCM) and a
 * dedicated MODE_PRIVATE SharedPreferences file (`inkcurl_ai_vault`) completely
 * isolated from default preferences so backups and Drive sync never touch keys.
 *
 * Fail-closed: if the Keystore is unavailable or a blob cannot be decrypted,
 * returns an empty string and never falls back to plaintext storage.
 */
@Inject
@SingleIn(AppScope::class)
class AndroidKeystoreAiCredentialVault(
    context: Context,
    aiPreferences: AiPreferences,
) : AiCredentialVault {

    private val prefs = context.applicationContext.getSharedPreferences(
        VAULT_PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    private val lock = Any()

    init {
        migrateLegacyGeminiKeyIfNeeded(aiPreferences)
    }

    override fun getApiKey(provider: AiProviderId): String = synchronized(lock) {
        val encoded = prefs.getString(entryKey(provider), null) ?: return ""
        return try {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            if (payload.size <= 1) return ""
            val ivLen = payload[0].toInt() and 0xFF
            if (ivLen !in 12..16 || payload.size <= 1 + ivLen) {
                prefs.edit().remove(entryKey(provider)).apply()
                return ""
            }
            val iv = payload.copyOfRange(1, 1 + ivLen)
            val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            logcat(LogPriority.WARN) {
                "Failed to decrypt stored API key for ${provider.id}; clearing invalid entry (${e.javaClass.simpleName})"
            }
            prefs.edit().remove(entryKey(provider)).apply()
            ""
        }
    }

    override fun setApiKey(provider: AiProviderId, apiKey: String): Unit = synchronized(lock) {
        val normalized = normalizeAiApiKey(apiKey)
        if (normalized.isEmpty()) {
            prefs.edit().remove(entryKey(provider)).apply()
            return
        }
        try {
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(normalized.toByteArray(Charsets.UTF_8))
            val payload = ByteArray(1 + iv.size + ciphertext.size)
            payload[0] = iv.size.toByte()
            System.arraycopy(iv, 0, payload, 1, iv.size)
            System.arraycopy(ciphertext, 0, payload, 1 + iv.size, ciphertext.size)
            val encoded = Base64.encodeToString(payload, Base64.NO_WRAP)
            prefs.edit().putString(entryKey(provider), encoded).apply()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR) {
                "Failed to encrypt API key for ${provider.id}; refusing plaintext fallback (${e.javaClass.simpleName})"
            }
        }
    }

    override fun clearApiKey(provider: AiProviderId): Unit = synchronized(lock) {
        prefs.edit().remove(entryKey(provider)).apply()
    }

    override fun hasApiKey(provider: AiProviderId): Boolean = getApiKey(provider).isNotBlank()

    override fun allConfiguredSecrets(): Set<String> = synchronized(lock) {
        AiProviderId.entries.mapNotNull { provider ->
            getApiKey(provider).takeIf { it.isNotBlank() }
        }.toSet()
    }

    private fun entryKey(provider: AiProviderId): String = "key_${provider.id}"

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val VAULT_PREFS_NAME = "inkcurl_ai_vault"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "inkcurl_ai_credential_vault_v1"
        private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val AES_KEY_BITS = 256
    }
}
