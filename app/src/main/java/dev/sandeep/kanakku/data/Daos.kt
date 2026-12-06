package dev.sandeep.kanakku.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** An entry people repeat (same payee and amount), for the quick-add widget. */
data class Frequent(val payee: String, val amountPaise: Long, val categoryId: Long?, val accountId: Long?, val n: Int)

data class CategoryTotal(val categoryId: Long?, val type: TxType, val totalPaise: Long, val count: Int)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expense WHERE timestamp >= :from AND timestamp < :to ORDER BY timestamp DESC")
    fun between(from: Long, to: Long): Flow<List<Expense>>

    @Query("SELECT * FROM expense WHERE timestamp >= :from AND timestamp < :to ORDER BY timestamp DESC")
    suspend fun betweenOnce(from: Long, to: Long): List<Expense>

    @Query("SELECT * FROM expense WHERE accountId = :accountId AND timestamp >= :from AND timestamp < :to ORDER BY timestamp DESC")
    fun forAccount(accountId: Long, from: Long, to: Long): Flow<List<Expense>>

    @Query(
        "SELECT categoryId, type, SUM(amountPaise) AS totalPaise, COUNT(*) AS count FROM expense " +
            "WHERE timestamp >= :from AND timestamp < :to GROUP BY categoryId, type"
    )
    fun totals(from: Long, to: Long): Flow<List<CategoryTotal>>

    @Query("SELECT COALESCE(SUM(amountPaise),0) FROM expense WHERE type = 'DEBIT' AND timestamp >= :from AND timestamp < :to")
    suspend fun spentBetween(from: Long, to: Long): Long

    @Query("SELECT * FROM expense WHERE id = :id")
    suspend fun get(id: Long): Expense?

    @Query("SELECT * FROM expense WHERE id = :id")
    fun observe(id: Long): Flow<Expense?>

    @Query("SELECT dedupeKey FROM expense WHERE dedupeKey IS NOT NULL")
    suspend fun dedupeKeys(): List<String>

    /** Most recent category picked for a payee: lets the offline parser learn from edits. */
    @Query("SELECT categoryId FROM expense WHERE LOWER(payee) = LOWER(:payee) AND categoryId IS NOT NULL ORDER BY timestamp DESC LIMIT 1")
    suspend fun lastCategoryFor(payee: String): Long?

    @Query("SELECT * FROM expense WHERE clipPath IS NOT NULL AND source = 'VOICE_OFFLINE' AND aiSuggestion IS NULL")
    suspend fun awaitingImprove(): List<Expense>

    @Query("SELECT * FROM expense WHERE clipPath IS NOT NULL AND timestamp < :before")
    suspend fun withOldClips(before: Long): List<Expense>

    @Query("SELECT * FROM expense WHERE timestamp <= :now ORDER BY timestamp DESC LIMIT :limit")
    suspend fun recent(limit: Int, now: Long): List<Expense>

    @Query("SELECT * FROM expense ORDER BY timestamp DESC LIMIT :limit")
    fun recentFlow(limit: Int): Flow<List<Expense>>

    @Query(
        "SELECT payee, amountPaise, categoryId, accountId, COUNT(*) AS n FROM expense " +
            "WHERE type = 'DEBIT' AND payee != '' AND timestamp >= :since " +
            "GROUP BY LOWER(payee), amountPaise HAVING n >= 2 ORDER BY n DESC, MAX(timestamp) DESC LIMIT 3"
    )
    suspend fun frequent(since: Long): List<Frequent>

    @Query(
        "SELECT payee, amountPaise, categoryId, accountId, COUNT(*) AS n FROM expense " +
            "WHERE type = 'DEBIT' AND payee != '' AND timestamp >= :since " +
            "GROUP BY LOWER(payee), amountPaise HAVING n >= 2 ORDER BY n DESC, MAX(timestamp) DESC LIMIT 3"
    )
    fun frequentFlow(since: Long): Flow<List<Frequent>>

    @Query("SELECT * FROM expense ORDER BY timestamp")
    suspend fun all(): List<Expense>

    @Query("SELECT photoPath FROM expense WHERE photoPath IS NOT NULL")
    suspend fun photoPaths(): List<String>

    @Query("SELECT clipPath FROM expense WHERE clipPath IS NOT NULL")
    suspend fun clipPaths(): List<String>

    /** One-off tidy-up for entries saved before notes and payees were capitalised. */
    @Query(
        "UPDATE expense SET note = UPPER(SUBSTR(note, 1, 1)) || SUBSTR(note, 2), " +
            "payee = CASE WHEN INSTR(payee, '@') > 0 THEN payee ELSE UPPER(SUBSTR(payee, 1, 1)) || SUBSTR(payee, 2) END"
    )
    suspend fun capitaliseText()

    @Insert suspend fun insert(e: Expense): Long
    @Insert suspend fun insertAll(e: List<Expense>)
    @Upsert suspend fun upsert(e: Expense): Long
    @Delete suspend fun delete(e: Expense)
    @Query("UPDATE expense SET categoryId = NULL WHERE categoryId = :categoryId") suspend fun clearCategory(categoryId: Long)
    @Query("UPDATE expense SET accountId = NULL WHERE accountId = :accountId") suspend fun clearAccount(accountId: Long)
    @Query("UPDATE expense SET categoryId = :to WHERE categoryId = :from") suspend fun moveCategory(from: Long, to: Long)

    /** Per payee, category and account: how many entries, their total, and the latest (whose spelling is [PayeeStat.name]). */
    @Query(
        "SELECT LOWER(TRIM(payee)) AS `key`, payee AS name, categoryId, accountId, COUNT(*) AS n, SUM(amountPaise) AS total, " +
            "MAX(timestamp) AS lastAt FROM expense WHERE TRIM(payee) != '' GROUP BY LOWER(TRIM(payee)), categoryId, accountId"
    )
    suspend fun payeeStats(): List<PayeeStat>

    @Query(
        "SELECT LOWER(TRIM(payee)) AS `key`, payee AS name, categoryId, accountId, COUNT(*) AS n, SUM(amountPaise) AS total, " +
            "MAX(timestamp) AS lastAt FROM expense WHERE TRIM(payee) != '' GROUP BY LOWER(TRIM(payee)), categoryId, accountId"
    )
    fun payeeStatsFlow(): Flow<List<PayeeStat>>

    @Query("SELECT COUNT(*) FROM expense WHERE LOWER(TRIM(payee)) = :key") suspend fun countPayee(key: String): Int
    @Query("UPDATE expense SET categoryId = :categoryId WHERE LOWER(TRIM(payee)) = :key") suspend fun recategorisePayee(key: String, categoryId: Long)
    @Query("UPDATE expense SET accountId = :accountId WHERE LOWER(TRIM(payee)) = :key") suspend fun reaccountPayee(key: String, accountId: Long)
    @Query("UPDATE expense SET payee = :name WHERE LOWER(TRIM(payee)) = :key") suspend fun renamePayee(key: String, name: String)
    @Query("DELETE FROM expense") suspend fun deleteAll()
    @Query("DELETE FROM expense WHERE timestamp >= :from AND timestamp < :to") suspend fun deleteBetween(from: Long, to: Long)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category ORDER BY sortOrder, name") fun observeAll(): Flow<List<Category>>
    @Query("SELECT * FROM category ORDER BY sortOrder, name") suspend fun all(): List<Category>
    @Insert suspend fun insertAll(c: List<Category>)
    @Upsert suspend fun upsert(c: Category): Long
    @Delete suspend fun delete(c: Category)
    @Query("DELETE FROM category") suspend fun deleteAll()
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM account ORDER BY id") fun observeAll(): Flow<List<Account>>
    @Query("SELECT * FROM account ORDER BY id") suspend fun all(): List<Account>
    @Upsert suspend fun upsert(a: Account): Long
    @Insert suspend fun insertAll(a: List<Account>)
    @Delete suspend fun delete(a: Account)
    @Query("DELETE FROM account") suspend fun deleteAll()
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budget") fun observeAll(): Flow<List<Budget>>
    @Query("SELECT * FROM budget") suspend fun all(): List<Budget>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(b: Budget)
    @Insert suspend fun insertAll(b: List<Budget>)
    @Query("DELETE FROM budget WHERE categoryId IS :categoryId") suspend fun remove(categoryId: Long?)
    @Query("DELETE FROM budget") suspend fun deleteAll()

    /** The unique index ignores NULLs, so the overall budget is replaced by hand. */
    @Transaction
    suspend fun set(categoryId: Long?, amountPaise: Long?) {
        remove(categoryId)
        if (amountPaise != null && amountPaise > 0) put(Budget(categoryId = categoryId, amountPaise = amountPaise))
    }
}

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring ORDER BY nextDueEpochDay") fun observeAll(): Flow<List<RecurringRule>>
    @Query("SELECT * FROM recurring") suspend fun all(): List<RecurringRule>
    @Query("SELECT * FROM recurring WHERE active = 1 AND nextDueEpochDay <= :today") suspend fun due(today: Long): List<RecurringRule>
    @Query("SELECT * FROM recurring WHERE id = :id") suspend fun get(id: Long): RecurringRule?
    @Upsert suspend fun upsert(r: RecurringRule): Long
    @Insert suspend fun insertAll(r: List<RecurringRule>)
    @Delete suspend fun delete(r: RecurringRule)
    /** When a card is deleted: its EMIs go, other rules just lose the account. */
    @Query("DELETE FROM recurring WHERE accountId = :accountId AND isEmi = 1") suspend fun deleteEmisFor(accountId: Long)
    @Query("UPDATE recurring SET accountId = NULL WHERE accountId = :accountId") suspend fun clearAccount(accountId: Long)
    @Query("UPDATE recurring SET categoryId = :to WHERE categoryId = :from") suspend fun moveCategory(from: Long, to: Long)
    @Query("DELETE FROM recurring") suspend fun deleteAll()
}

@Dao
interface PayeeRuleDao {
    @Query("SELECT * FROM payee_rule") fun observeAll(): Flow<List<PayeeRule>>
    @Query("SELECT * FROM payee_rule") suspend fun all(): List<PayeeRule>
    @Query("SELECT * FROM payee_rule WHERE `key` = :key") suspend fun get(key: String): PayeeRule?
    @Upsert suspend fun upsert(r: PayeeRule)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAll(r: List<PayeeRule>)
    @Query("DELETE FROM payee_rule WHERE `key` = :key") suspend fun delete(key: String)
    @Query("UPDATE payee_rule SET categoryId = NULL WHERE categoryId = :categoryId") suspend fun clearCategory(categoryId: Long)
    @Query("UPDATE payee_rule SET accountId = NULL WHERE accountId = :accountId") suspend fun clearAccount(accountId: Long)
    @Query("UPDATE payee_rule SET categoryId = :to WHERE categoryId = :from") suspend fun moveCategory(from: Long, to: Long)
    @Query("DELETE FROM payee_rule") suspend fun deleteAll()
}

@Dao
interface PeopleDao {
    @Query("SELECT * FROM person ORDER BY name COLLATE NOCASE") fun observePeople(): Flow<List<Person>>
    @Query("SELECT * FROM person ORDER BY name COLLATE NOCASE") suspend fun people(): List<Person>
    @Query("SELECT * FROM split_group ORDER BY name COLLATE NOCASE") fun observeGroups(): Flow<List<SplitGroup>>
    @Query("SELECT * FROM split_group ORDER BY name COLLATE NOCASE") suspend fun groups(): List<SplitGroup>
    @Query("SELECT * FROM group_member") fun observeMembers(): Flow<List<GroupMember>>
    @Query("SELECT * FROM group_member") suspend fun members(): List<GroupMember>

    @Upsert suspend fun upsert(p: Person): Long
    @Upsert suspend fun upsert(g: SplitGroup): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addMember(m: GroupMember)
    @Delete suspend fun removeMember(m: GroupMember)
    @Insert suspend fun insertPeople(p: List<Person>)
    @Insert suspend fun insertGroups(g: List<SplitGroup>)
    @Insert suspend fun insertMembers(m: List<GroupMember>)

    @Query("DELETE FROM group_member WHERE personId = :id") suspend fun dropPersonFromGroups(id: Long)
    @Query("DELETE FROM group_member WHERE groupId = :id") suspend fun clearGroup(id: Long)
    @Query("DELETE FROM person WHERE id = :id") suspend fun deletePersonRow(id: Long)
    @Query("DELETE FROM split_group WHERE id = :id") suspend fun deleteGroupRow(id: Long)
    @Query("DELETE FROM person") suspend fun deleteAllPeople()
    @Query("DELETE FROM split_group") suspend fun deleteAllGroups()
    @Query("DELETE FROM group_member") suspend fun deleteAllMembers()

    @Transaction suspend fun deletePerson(id: Long) { dropPersonFromGroups(id); deletePersonRow(id) }
    @Transaction suspend fun deleteGroup(id: Long) { clearGroup(id); deleteGroupRow(id) }
}

@Dao
interface SplitRecordDao {
    @Query("SELECT * FROM split_record ORDER BY timestamp DESC") fun observeAll(): Flow<List<SplitRecord>>
    @Query("SELECT * FROM split_record ORDER BY timestamp") suspend fun all(): List<SplitRecord>
    @Upsert suspend fun upsert(r: SplitRecord): Long
    @Insert suspend fun insertAll(r: List<SplitRecord>)
    @Delete suspend fun delete(r: SplitRecord)
    @Query("DELETE FROM split_record") suspend fun deleteAll()
}
