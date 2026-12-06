package dev.sandeep.kanakku.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class TxType { DEBIT, CREDIT }

enum class Source { MANUAL, VOICE_AI, VOICE_OFFLINE, SMS, RECURRING, IMPORT }

enum class AccountMode(val label: String, val needsBank: Boolean) {
    CASH("Cash", false),
    SAVINGS_UPI("Savings / UPI", true),
    DEBIT_CARD("Debit card", true),
    CREDIT_CARD("Credit card", true),
    NET_BANKING("Net banking", true),
    WALLET("Wallet", false),
    PREPAID("Prepaid card", false),
}

enum class Frequency(val label: String) { WEEKLY("Every week"), MONTHLY("Every month"), YEARLY("Every year") }

/** Amounts are always paise (₹1 = 100) so sums never drift. */
@Serializable
@Entity(tableName = "expense", indices = [Index("timestamp"), Index("categoryId"), Index("accountId")])
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountPaise: Long,
    val type: TxType = TxType.DEBIT,
    val payee: String = "",
    val note: String = "",
    val categoryId: Long? = null,
    val accountId: Long? = null,
    /** Local time as epoch millis (Asia/Kolkata on the phone). */
    val timestamp: Long,
    val source: Source = Source.MANUAL,
    /** What was said or the SMS text, kept so the entry can be checked later. */
    val rawText: String = "",
    /** Kept WAV for "Improve with AI later"; deleted after 7 days. */
    val clipPath: String? = null,
    /** JSON of a [dev.sandeep.kanakku.ai.ParsedExpense] Gemini proposed after an offline save. */
    val aiSuggestion: String? = null,
    /** Duplicate guard for SMS imports. */
    val dedupeKey: String? = null,
    /** A photo of the bill or receipt, in filesDir/photos. Backups keep the path but not the photo. */
    val photoPath: String? = null,
)

@Serializable
@Entity(tableName = "category")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** ARGB colour, light theme value. Dark theme uses [colorDark]. */
    val color: Long,
    val colorDark: Long,
    val icon: String = "others",
    val sortOrder: Int = 0,
)

@Serializable
@Entity(tableName = "account")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mode: AccountMode,
    val bankName: String? = null,
    val nickname: String = "",
    val last4: String? = null,
    // Credit cards only.
    /** Day of the month the statement is made (1..31; short months use their last day). */
    val statementDay: Int? = null,
    /** Day of the month the bill is due; null = 20 days after the statement. */
    val dueDay: Int? = null,
    val limitPaise: Long? = null,
) {
    val isCard: Boolean get() = mode == AccountMode.CREDIT_CARD

    fun displayName(): String = buildString {
        if (nickname.isNotBlank()) append(nickname) else {
            if (bankName != null) append(bankName).append(' ')
            append(mode.label)
        }
        if (!last4.isNullOrBlank()) append(" ··").append(last4)
    }
}

/** A standing monthly budget. categoryId null = the overall budget. */
@Serializable
@Entity(tableName = "budget", indices = [Index(value = ["categoryId"], unique = true)])
data class Budget(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long? = null,
    val amountPaise: Long,
)

@Serializable
@Entity(tableName = "recurring")
data class RecurringRule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountPaise: Long,
    val type: TxType = TxType.DEBIT,
    val payee: String,
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val frequency: Frequency = Frequency.MONTHLY,
    /** Day of month (1..31) the rule was set up on; months shorter than this use their last day. */
    val anchorDay: Int,
    /** Next date it is due, as epochDay. */
    val nextDueEpochDay: Long,
    val active: Boolean = true,
    /** Instalments still to add; null = forever. Reaching 0 stops the rule. */
    val remaining: Int? = null,
    /** An EMI: shown on its card, with how many are left and when it ends. */
    @ColumnInfo(defaultValue = "0") val isEmi: Boolean = false,
)

/** Your own rule for a payee, set on the Payees screen. [key] is the payee lowercased and trimmed. */
@Serializable
@Entity(tableName = "payee_rule")
data class PayeeRule(
    @PrimaryKey val key: String,
    /** How the payee is written on new entries. */
    val name: String,
    val categoryId: Long? = null,
    val accountId: Long? = null,
)

/** Someone you split bills with. "Me" is never stored. */
@Serializable
@Entity(tableName = "person")
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

/** A named set of people, e.g. "Flatmates". */
@Serializable
@Entity(tableName = "split_group")
data class SplitGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

@Serializable
@Entity(
    tableName = "group_member",
    primaryKeys = ["groupId", "personId"],
    indices = [Index("personId")],
)
data class GroupMember(val groupId: Long, val personId: Long)

/** A finished split, kept only when "Keep split history" is on. [sharesJson] is a list of [SplitShare]. */
@Serializable
@Entity(tableName = "split_record", indices = [Index("timestamp")])
data class SplitRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val title: String,
    val totalPaise: Long,
    val sharesJson: String,
)

/** One person's part of a saved split. */
@Serializable
data class SplitShare(val name: String, val paise: Long, val settled: Boolean = false)
