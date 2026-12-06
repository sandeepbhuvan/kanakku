package dev.sandeep.kanakku.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction

@Database(
    entities = [
        Expense::class, Category::class, Account::class, Budget::class, RecurringRule::class,
        Person::class, SplitGroup::class, GroupMember::class, SplitRecord::class, PayeeRule::class,
    ],
    version = 5,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), // 2: people and groups for splits
        AutoMigration(from = 2, to = 3), // 3: expense photos, split history
        AutoMigration(from = 3, to = 4), // 4: credit card statement day, due day and limit; EMIs
        AutoMigration(from = 4, to = 5), // 5: payee rules
    ],
)
abstract class KanakkuDb : RoomDatabase() {
    abstract fun expenses(): ExpenseDao
    abstract fun categories(): CategoryDao
    abstract fun accounts(): AccountDao
    abstract fun budgets(): BudgetDao
    abstract fun recurring(): RecurringDao
    abstract fun people(): PeopleDao
    abstract fun splits(): SplitRecordDao
    abstract fun payees(): PayeeRuleDao

    /** Adds the default categories and a Cash account on first run. */
    suspend fun seedIfEmpty() = withTransaction {
        if (categories().all().isEmpty()) categories().insertAll(DefaultCategories.list)
        if (accounts().all().isEmpty()) accounts().upsert(Account(mode = AccountMode.CASH, nickname = "Cash"))
    }

    companion object {
        @Volatile private var instance: KanakkuDb? = null
        fun get(context: Context): KanakkuDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, KanakkuDb::class.java, "kanakku.db")
                .build().also { instance = it }
        }
    }
}

/** Colours come from the Kanakku design system (cat-* tokens). */
object DefaultCategories {
    val list = listOf(
        Category(name = "Food", color = 0xFFF7C8B6, colorDark = 0xFFC98A72, icon = "food", sortOrder = 0),
        Category(name = "Groceries", color = 0xFFC6E6C1, colorDark = 0xFF86B27F, icon = "groceries", sortOrder = 1),
        Category(name = "Transport", color = 0xFFBFD9F2, colorDark = 0xFF7EA4C9, icon = "transport", sortOrder = 2),
        Category(name = "Fuel", color = 0xFFF3DC9B, colorDark = 0xFFC2A657, icon = "fuel", sortOrder = 3),
        Category(name = "Shopping", color = 0xFFF2C4DD, colorDark = 0xFFC2849F, icon = "shopping", sortOrder = 4),
        Category(name = "Bills & Utilities", color = 0xFFD6CCF2, colorDark = 0xFF9A8CC8, icon = "bills", sortOrder = 5),
        Category(name = "Rent", color = 0xFFC9D3DC, colorDark = 0xFF8C98A4, icon = "rent", sortOrder = 6),
        Category(name = "Health", color = 0xFFB9E4DE, colorDark = 0xFF73ADA5, icon = "health", sortOrder = 7),
        Category(name = "Entertainment", color = 0xFFF5CFA8, colorDark = 0xFFC79563, icon = "entertainment", sortOrder = 8),
        Category(name = "Education", color = 0xFFE3E1A8, colorDark = 0xFFA9A660, icon = "education", sortOrder = 9),
        Category(name = "Income", color = 0xFFD4EEDC, colorDark = 0xFF5FA67C, icon = "income", sortOrder = 10),
        Category(name = "Others", color = 0xFFDCDCDC, colorDark = 0xFF9A9A9A, icon = "others", sortOrder = 11),
    )

    /** Names of the built-in categories; anything else is one the user added. "Travel" was folded into Transport. */
    val names = list.map { it.name } + "Travel"

    /** Categories offered in Settings › Categories, added only when you pick them. Colour is set when added. */
    val optional: List<Pair<String, String>> = listOf(
        "Coffee & Snacks" to "coffee", "Drinks" to "drinks", "Personal care" to "personal_care", "Clothing" to "clothing",
        "Electronics" to "electronics", "Mobile & Internet" to "phone", "Subscriptions" to "subscriptions",
        "Insurance" to "insurance", "EMI & Loans" to "loan", "Investments" to "invest", "Taxes & Fees" to "tax",
        "Gifts & Donations" to "gift", "Family" to "family", "Kids" to "kids", "Pets" to "pets", "Fitness" to "fitness",
        "Home & Repairs" to "home_repair", "Domestic help" to "help", "Laundry" to "laundry",
    )

    /** Extra colours offered when someone adds a category. */
    val palette = listOf(
        0xFFF7C8B6 to 0xFFC98A72, 0xFFC6E6C1 to 0xFF86B27F, 0xFFBFD9F2 to 0xFF7EA4C9, 0xFFF3DC9B to 0xFFC2A657,
        0xFFF2C4DD to 0xFFC2849F, 0xFFD6CCF2 to 0xFF9A8CC8, 0xFFC9D3DC to 0xFF8C98A4, 0xFFB9E4DE to 0xFF73ADA5,
        0xFFF5CFA8 to 0xFFC79563, 0xFFB7DCEB to 0xFF6FA3B8, 0xFFE3E1A8 to 0xFFA9A660, 0xFFDCDCDC to 0xFF9A9A9A,
    )
}
