package dev.sandeep.kanakku.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A .kanakku file: everything on the phone except the API key and voice clips. */
@Serializable
data class BackupFile(
    val app: String = "kanakku",
    val version: Int = 1,
    val createdAt: String,
    val categories: List<Category>,
    val accounts: List<Account>,
    val budgets: List<Budget>,
    val recurring: List<RecurringRule>,
    val expenses: List<Expense>,
)

object Backup {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false; encodeDefaults = true }

    suspend fun export(context: Context, db: KanakkuDb, to: Uri): Int {
        val file = BackupFile(
            createdAt = java.time.LocalDateTime.now().toString(),
            categories = db.categories().all(),
            accounts = db.accounts().all(),
            budgets = db.budgets().all(),
            recurring = db.recurring().all(),
            expenses = db.expenses().all().map { it.copy(clipPath = null) },
        )
        context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(json.encodeToString(BackupFile.serializer(), file).toByteArray()) }
        return file.expenses.size
    }

    fun read(context: Context, from: Uri): BackupFile {
        val text = context.contentResolver.openInputStream(from)!!.use { it.readBytes().decodeToString() }
        val f = json.decodeFromString(BackupFile.serializer(), text)
        require(f.app == "kanakku") { "This isn't a Kanakku backup" }
        return f
    }

    /** Replaces everything on this phone with the backup. Ids are kept, so links stay intact. */
    suspend fun restore(db: KanakkuDb, f: BackupFile) = db.withTransaction {
        db.expenses().deleteAll(); db.budgets().deleteAll(); db.recurring().deleteAll()
        db.accounts().deleteAll(); db.categories().deleteAll()
        db.categories().insertAll(f.categories)
        db.accounts().insertAll(f.accounts)
        db.budgets().insertAll(f.budgets)
        db.recurring().insertAll(f.recurring)
        db.expenses().insertAll(f.expenses)
    }
}
