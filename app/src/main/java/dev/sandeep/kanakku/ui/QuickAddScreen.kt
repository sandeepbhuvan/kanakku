package dev.sandeep.kanakku.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.capFirst
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.QuickChip
import dev.sandeep.kanakku.data.QuickMode
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.launch

/** What the quick-add widget shows: your most frequent entries, or three chips you set. */
@Composable
fun QuickAddScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val settings by app.settings.flow.collectAsState(null)
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var editing by remember { mutableStateOf<Int?>(null) }
    val s = settings

    fun saveChips(chips: List<QuickChip?>) = scope.launch { app.settings.setQuickChips(chips); Widgets.updateAllNow(ctx) }

    Scaffold(containerColor = K.background, topBar = { KTopBar("Quick add widget", onBack = onBack) }) { pad ->
        if (s == null) return@Scaffold
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("The 4×1 Kanakku quick add widget saves an entry in one tap.", color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
            }
            item {
                ChoiceRow("The widget shows", listOf(QuickMode.FREQUENT.name to "Your most frequent", QuickMode.CUSTOM.name to "My 3 chips"), s.quickMode.name) {
                    scope.launch { app.settings.setQuickMode(QuickMode.valueOf(it)); Widgets.updateAllNow(ctx) }
                }
            }
            if (s.quickMode == QuickMode.FREQUENT) item {
                Text("Entries you've made at least twice in the last 90 days with the same payee and amount, most used first.",
                    color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                item { SectionLabel("My chips") }
                s.quickChips.forEachIndexed { i, chip ->
                    item {
                        KCard(onClick = { editing = i }) {
                            if (chip == null) {
                                Text("Chip ${i + 1}: empty", style = MaterialTheme.typography.titleSmall, color = K.inkMuted)
                                Text("Tap to set it", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(chip.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Text(Money.format(chip.amountPaise), style = MaterialTheme.typography.titleSmall)
                                }
                                Text(listOfNotNull(
                                    categories.firstOrNull { it.id == chip.categoryId }?.name,
                                    accounts.firstOrNull { it.id == chip.accountId }?.displayName(),
                                ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                            }
                        }
                    }
                }
            }
        }
    }

    val i = editing
    if (s != null && i != null) ChipDialog(
        initial = s.quickChips[i], categories = categories, accounts = accounts,
        onSave = { c -> saveChips(s.quickChips.toMutableList().also { it[i] = c }); editing = null },
        onClear = { saveChips(s.quickChips.toMutableList().also { it[i] = null }); editing = null },
        onDismiss = { editing = null },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipDialog(
    initial: QuickChip?, categories: List<Category>, accounts: List<Account>,
    onSave: (QuickChip) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var amount by remember { mutableStateOf(initial?.amountPaise?.let { Money.inputText(it) }.orEmpty()) }
    var categoryId by remember { mutableStateOf(initial?.categoryId ?: dev.sandeep.kanakku.CategoryPick.others(categories)?.id) }
    var accountId by remember { mutableStateOf(initial?.accountId) }
    val paise = Money.parseInput(amount)
    val ok = name.isNotBlank() && paise != null && paise > 0 && categoryId != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New chip" else "Edit chip") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name, e.g. Tea") })
                OutlinedTextField(amount, { v -> amount = v.filter { it.isDigit() || it == '.' || it == ',' } }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("Amount") }, prefix = { Text(Money.symbol + " ") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Text("Category", style = MaterialTheme.typography.labelLarge, color = if (categoryId == null) K.negative else K.inkMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c -> FilterChip(categoryId == c.id, { categoryId = c.id }, { Text(c.name) }) }
                }
                Text("Paid with (optional)", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(accountId == null, { accountId = null }, { Text("None") })
                    accounts.forEach { a -> FilterChip(accountId == a.id, { accountId = a.id }, { Text(a.displayName()) }) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { onSave(QuickChip(name.trim().capFirst(), paise!!, categoryId, accountId)) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (initial != null) TextButton(onClick = onClear) { Text("Clear", color = K.negative) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
