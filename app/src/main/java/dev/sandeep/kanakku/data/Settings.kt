package dev.sandeep.kanakku.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.store by preferencesDataStore("settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How often an automatic backup runs. */
enum class BackupEvery(val label: String, val hours: Long) { OFF("Off", 0), HOURLY("Every hour", 1), DAILY("Every day", 24), WEEKLY("Every week", 168) }

/** What the quick-add widget shows. */
enum class QuickMode { FREQUENT, CUSTOM }

/** One of the three chips you set for the quick-add widget. */
@kotlinx.serialization.Serializable
data class QuickChip(val name: String, val amountPaise: Long, val categoryId: Long? = null, val accountId: Long? = null)

data class AppSettings(
    val hasApiKey: Boolean = false,
    val model: String = "",
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val aiForSms: Boolean = true,
    val improveLater: Boolean = true,
    val onboardingDone: Boolean = false,
    val smsImportDone: Boolean = false,
    val offlineLanguage: String = "en-IN",
    /** Language codes the user speaks (see [dev.sandeep.kanakku.util.Languages]); English is always on. */
    val languages: Set<String> = dev.sandeep.kanakku.util.Languages.DEFAULT,
    /** ISO code of the currency amounts are kept in. */
    val currency: String = "INR",
    /** The total limit across all credit cards, in paise; card limits must add up to no more than this. */
    val creditLimitTotal: Long? = null,
    /** The account an entry gets when you don't say how you paid; null = none. */
    val defaultAccountId: Long? = null,
    /** Card bills you marked paid, as "accountId:dueEpochDay". */
    val paidBills: Set<String> = emptySet(),
    /** Budget alerts already sent, as "categoryId|all:yyyyMM:80|100". */
    val budgetAlerts: Set<String> = emptySet(),
    val keepSplitHistory: Boolean = false,
    val quickMode: QuickMode = QuickMode.FREQUENT,
    /** Always 3 slots; null = empty. */
    val quickChips: List<QuickChip?> = listOf(null, null, null),
    val localEvery: BackupEvery = BackupEvery.OFF,
    /** A folder tree Uri the user picked, with persisted access. */
    val localFolder: String? = null,
    val driveEvery: BackupEvery = BackupEvery.OFF,
    /** The Google account Drive backups go to; null = not connected. */
    val driveEmail: String? = null,
    val driveFolderId: String? = null,
    /** "time · ok" or "time · failed: why", for Settings. */
    val lastLocal: String? = null,
    val lastDrive: String? = null,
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
        val languages = stringSetPreferencesKey("languages")
        val currency = stringPreferencesKey("currency")
        val creditLimitTotal = androidx.datastore.preferences.core.longPreferencesKey("credit_limit_total")
        val splitHistory = booleanPreferencesKey("split_history")
        val defaultAccount = androidx.datastore.preferences.core.longPreferencesKey("default_account")
        val travelMerged = booleanPreferencesKey("travel_merged")
        val paidBills = stringSetPreferencesKey("paid_bills")
        val budgetAlerts = stringSetPreferencesKey("budget_alerts")
        val quickMode = stringPreferencesKey("quick_mode")
        val quickChips = stringPreferencesKey("quick_chips")
        val localEvery = stringPreferencesKey("backup_local_every")
        val localFolder = stringPreferencesKey("backup_local_folder")
        val driveEvery = stringPreferencesKey("backup_drive_every")
        val driveEmail = stringPreferencesKey("backup_drive_email")
        val driveFolder = stringPreferencesKey("backup_drive_folder")
        val lastLocal = stringPreferencesKey("backup_last_local")
        val lastDrive = stringPreferencesKey("backup_last_drive")
    }

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val chipsSer = ListSerializer(QuickChip.serializer().nullable)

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
        languages = this[K.languages] ?: dev.sandeep.kanakku.util.Languages.DEFAULT,
        currency = this[K.currency] ?: "INR",
        creditLimitTotal = this[K.creditLimitTotal],
        defaultAccountId = this[K.defaultAccount],
        paidBills = this[K.paidBills] ?: emptySet(),
        budgetAlerts = this[K.budgetAlerts] ?: emptySet(),
        keepSplitHistory = this[K.splitHistory] ?: false,
        quickMode = this[K.quickMode]?.let { runCatching { QuickMode.valueOf(it) }.getOrNull() } ?: QuickMode.FREQUENT,
        quickChips = this[K.quickChips]?.let { runCatching { json.decodeFromString(chipsSer, it) }.getOrNull() }
            ?.let { (it + listOf(null, null, null)).take(3) } ?: listOf(null, null, null),
        localEvery = every(this[K.localEvery]),
        localFolder = this[K.localFolder],
        driveEvery = every(this[K.driveEvery]),
        driveEmail = this[K.driveEmail],
        driveFolderId = this[K.driveFolder],
        lastLocal = this[K.lastLocal],
        lastDrive = this[K.lastDrive],
    )

    private fun every(v: String?) = v?.let { runCatching { BackupEvery.valueOf(it) }.getOrNull() } ?: BackupEvery.OFF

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
    suspend fun setCurrency(code: String) = context.store.edit { it[K.currency] = code }
    suspend fun setCreditLimitTotal(paise: Long?) = context.store.edit { if (paise == null) it.remove(K.creditLimitTotal) else it[K.creditLimitTotal] = paise }
    suspend fun setLanguages(codes: Set<String>) = context.store.edit { it[K.languages] = codes + "en" }
    suspend fun setDefaultAccount(id: Long?) = context.store.edit { if (id == null) it.remove(K.defaultAccount) else it[K.defaultAccount] = id }
    /** Keeps only the last 24 marks, so the set doesn't grow forever. */
    suspend fun markBillPaid(key: String, paid: Boolean) = context.store.edit {
        val now = it[K.paidBills] ?: emptySet()
        it[K.paidBills] = (if (paid) now + key else now - key).toList().takeLast(24).toSet()
    }
    suspend fun setBudgetAlerts(keys: Set<String>) = context.store.edit { it[K.budgetAlerts] = keys }
    suspend fun travelMerged(): Boolean = context.store.data.first()[K.travelMerged] ?: false
    suspend fun setTravelMerged() = context.store.edit { it[K.travelMerged] = true }
    suspend fun setKeepSplitHistory(v: Boolean) = context.store.edit { it[K.splitHistory] = v }
    suspend fun setQuickMode(m: QuickMode) = context.store.edit { it[K.quickMode] = m.name }
    suspend fun setQuickChips(chips: List<QuickChip?>) = context.store.edit { it[K.quickChips] = json.encodeToString(chipsSer, chips) }
    suspend fun setLocalBackup(every: BackupEvery, folder: String?) = context.store.edit {
        it[K.localEvery] = every.name
        if (folder == null) it.remove(K.localFolder) else it[K.localFolder] = folder
    }
    suspend fun setDriveBackup(every: BackupEvery, email: String?) = context.store.edit {
        it[K.driveEvery] = every.name
        if (email == null) { it.remove(K.driveEmail); it.remove(K.driveFolder) } else it[K.driveEmail] = email
    }
    suspend fun setDriveFolderId(id: String?) = context.store.edit { if (id == null) it.remove(K.driveFolder) else it[K.driveFolder] = id }
    suspend fun setLastBackup(drive: Boolean, status: String) = context.store.edit { it[if (drive) K.lastDrive else K.lastLocal] = status }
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
