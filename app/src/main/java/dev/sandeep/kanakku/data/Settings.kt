package dev.sandeep.kanakku.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.store by preferencesDataStore("settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val hasApiKey: Boolean = false,
    val model: String = "",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val aiForSms: Boolean = true,
    val improveLater: Boolean = true,
    val onboardingDone: Boolean = false,
    val smsImportDone: Boolean = false,
    val offlineLanguage: String = "en-IN",
)

class Settings(private val context: Context) {
    private object K {
        val apiKey = stringPreferencesKey("api_key_enc")
        val model = stringPreferencesKey("model")
        val modelManual = booleanPreferencesKey("model_manual")
        val theme = stringPreferencesKey("theme")
        val aiForSms = booleanPreferencesKey("ai_for_sms")
        val improveLater = booleanPreferencesKey("improve_later")
        val onboarding = booleanPreferencesKey("onboarding_done")
        val smsDone = booleanPreferencesKey("sms_import_done")
        val offlineLang = stringPreferencesKey("offline_lang")
    }

    val flow: Flow<AppSettings> = context.store.data.map { p -> p.toSettings() }

    suspend fun current(): AppSettings = flow.first()

    private fun Preferences.toSettings() = AppSettings(
        hasApiKey = this[K.apiKey] != null,
        model = this[K.model] ?: "",
        theme = this[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        aiForSms = this[K.aiForSms] ?: true,
        improveLater = this[K.improveLater] ?: true,
        onboardingDone = this[K.onboarding] ?: false,
        smsImportDone = this[K.smsDone] ?: false,
        offlineLanguage = this[K.offlineLang] ?: "en-IN",
    )

    suspend fun apiKey(): String? = context.store.data.first()[K.apiKey]?.let { KeyCipher.decrypt(it) }

    suspend fun setApiKey(key: String?) = context.store.edit {
        if (key.isNullOrBlank()) it.remove(K.apiKey) else it[K.apiKey] = KeyCipher.encrypt(key.trim())
    }

    /** [manual] = picked by hand in Settings; an automatic pick never overrides that. */
    suspend fun setModel(m: String, manual: Boolean = false) = context.store.edit { it[K.model] = m; it[K.modelManual] = manual }
    suspend fun modelIsManual(): Boolean = context.store.data.first()[K.modelManual] ?: false
    suspend fun setTheme(t: ThemeMode) = context.store.edit { it[K.theme] = t.name }
    suspend fun setAiForSms(v: Boolean) = context.store.edit { it[K.aiForSms] = v }
    suspend fun setImproveLater(v: Boolean) = context.store.edit { it[K.improveLater] = v }
    suspend fun setOnboardingDone() = context.store.edit { it[K.onboarding] = true }
    suspend fun setSmsImportDone() = context.store.edit { it[K.smsDone] = true }
    suspend fun setOfflineLanguage(tag: String) = context.store.edit { it[K.offlineLang] = tag }
}

/** AES-GCM with a key that never leaves the Android Keystore. */
object KeyCipher {
    private const val ALIAS = "kanakku_api_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(enc: String): String? = runCatching {
        val bytes = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(c.doFinal(bytes, 12, bytes.size - 12))
    }.getOrNull()
}
