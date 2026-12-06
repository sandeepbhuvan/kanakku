package dev.sandeep.kanakku.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.serialization.Serializable
import dev.sandeep.kanakku.importer.readCapped
import kotlinx.serialization.json.Json

/** A .kanakku file: everything on the phone except the API key and voice clips. */
@Serializable
data class BackupFile(
    val app: String = "kanakku",
    val version: Int = 6,
    val createdAt: String,
    val categories: List<Category>,
    val accounts: List<Account>,
    val budgets: List<Budget>,
    val recurring: List<RecurringRule>,
    val expenses: List<Expense>,
    // Version 2. Older backups have none.
    val people: List<Person> = emptyList(),
    val groups: List<SplitGroup> = emptyList(),
    val groupMembers: List<GroupMember> = emptyList(),
    // Version 3.
    val splits: List<SplitRecord> = emptyList(),
    // Version 4. EMIs are in [recurring]; card details are in [accounts].
    val creditLimitTotal: Long? = null,
    // Version 5.
    val defaultAccountId: Long? = null,
    // Version 6.
    val payeeRules: List<PayeeRule> = emptyList(),
)

object Backup {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false; encodeDefaults = true }

    suspend fun export(context: Context, db: KanakkuDb, to: Uri, creditLimitTotal: Long? = null, defaultAccountId: Long? = null): Int {
        val file = snapshot(db, creditLimitTotal, defaultAccountId)
        context.contentResolver.openOutputStream(to, "wt")!!.use { it.write(encode(file)) }
        return file.expenses.size
    }

    suspend fun snapshot(db: KanakkuDb, creditLimitTotal: Long? = null, defaultAccountId: Long? = null): BackupFile = BackupFile(
            createdAt = java.time.LocalDateTime.now().toString(),
            categories = db.categories().all(),
            accounts = db.accounts().all(),
            budgets = db.budgets().all(),
            recurring = db.recurring().all(),
            expenses = db.expenses().all().map { it.copy(clipPath = null) },
            people = db.people().people(),
            groups = db.people().groups(),
            groupMembers = db.people().members(),
            splits = db.splits().all(),
            creditLimitTotal = creditLimitTotal,
            defaultAccountId = defaultAccountId,
            payeeRules = db.payees().all(),
        )

    fun encode(f: BackupFile): ByteArray = json.encodeToString(BackupFile.serializer(), f).toByteArray()

    fun read(context: Context, from: Uri): BackupFile {
        val text = context.contentResolver.openInputStream(from)!!.use {
            it.readCapped(dev.sandeep.kanakku.importer.MAX_FILE_BYTES, "This backup").decodeToString()
        }
        return parse(text)
    }

    fun parse(text: String): BackupFile {
        val f = json.decodeFromString(BackupFile.serializer(), text.removePrefix("﻿"))
        require(f.app == "kanakku") { "This isn't a Kanakku backup" }
        return f
    }

    /** Replaces everything on this phone with the backup. Ids are kept, so links stay intact. */
    /**
     * A backup's file paths can't be trusted: voice clips are never in backups, and a photo is kept only
     * when it is a file inside this phone's own photo folder.
     */
    fun safePaths(expenses: List<Expense>, photoDir: java.io.File): List<Expense> {
        val root = photoDir.canonicalFile
        return expenses.map { e ->
            val photo = e.photoPath?.let { java.io.File(it).canonicalFile }
                ?.takeIf { it.parentFile == root && it.isFile }?.path
            e.copy(clipPath = null, photoPath = photo)
        }
    }

    suspend fun restore(db: KanakkuDb, f: BackupFile, photoDir: java.io.File) = db.withTransaction {
        db.expenses().deleteAll(); db.budgets().deleteAll(); db.recurring().deleteAll()
        db.accounts().deleteAll(); db.categories().deleteAll()
        db.categories().insertAll(f.categories)
        db.accounts().insertAll(f.accounts)
        db.budgets().insertAll(f.budgets)
        db.recurring().insertAll(f.recurring)
        // Photos aren't in backups: keep the link only when the photo is still on this phone.
        db.expenses().insertAll(safePaths(f.expenses, photoDir))
        db.people().deleteAllMembers(); db.people().deleteAllGroups(); db.people().deleteAllPeople()
        db.people().insertPeople(f.people)
        db.people().insertGroups(f.groups)
        db.people().insertMembers(f.groupMembers)
        db.splits().deleteAll(); db.splits().insertAll(f.splits)
        db.payees().deleteAll(); db.payees().insertAll(f.payeeRules)
    }
}
