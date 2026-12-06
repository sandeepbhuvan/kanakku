package dev.sandeep.kanakku.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import dev.sandeep.kanakku.AppContainer
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.capFirst
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.PayeeInfo
import dev.sandeep.kanakku.data.PayeeMemory
import dev.sandeep.kanakku.data.PayeeRule
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Every payee you've used, with its usual category and account. Fix one and its past entries follow. */
@Composable
fun PayeesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val payees by remember {
        app.db.expenses().payeeStatsFlow().combine(app.db.payees().observeAll()) { s, r -> PayeeMemory.summarise(s, r) }
    }.collectAsState(null)
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<PayeeInfo?>(null) }

    Scaffold(containerColor = K.background, topBar = { KTopBar("Payees", onBack = onBack) }) { pad ->
        val list = payees.orEmpty().filter { query.isBlank() || it.displayName.contains(query.trim(), true) }
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
            item {
                Text("Set a payee's category and account once. New entries from it use them, and you can change its past entries too.",
                    style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
                OutlinedTextField(query, { query = it }, placeholder = { Text("Search payees") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp))
            }
            if (payees != null && list.isEmpty()) item {
                Text(if (query.isBlank()) "No payees yet. They show up once your entries have one." else "No payee matches.",
                    color = K.inkMuted, modifier = Modifier.padding(vertical = 24.dp))
            }
            items(list, key = { it.key }) { p ->
                val cat = categories.firstOrNull { it.id == p.categoryId }
                val acc = accounts.firstOrNull { it.id == p.accountId }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).clickable { editing = p }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CategoryBadge(cat)
                    Column(Modifier.weight(1f)) {
                        Text(p.displayName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                "${p.count} ${if (p.count == 1) "entry" else "entries"} · ${Money.format(p.totalPaise)}",
                                cat?.name ?: "No usual category", acc?.displayName(),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = K.inkMuted, maxLines = 2,
                        )
                    }
                    if (p.rule != null) Pill("Set", K.mint, K.ink)
                }
            }
        }
    }
    editing?.let { p ->
        PayeeDialog(p, categories, accounts, onDismiss = { editing = null }) { name, catId, accId, past ->
            editing = null
            scope.launch { savePayee(app, p, name, catId, accId, past); Widgets.refresh(ctx) }
        }
    }
}

/** Saves your rule for [p] and, when [past] is on, changes its existing entries (a new name merges with a payee of that name). */
suspend fun savePayee(app: AppContainer, p: PayeeInfo, name: String, categoryId: Long?, accountId: Long?, past: Boolean) {
    val clean = name.trim().capFirst().ifBlank { p.displayName }
    val newKey = PayeeMemory.key(clean)
    app.db.withTransaction {
        if (past) {
            if (clean != p.name) app.db.expenses().renamePayee(p.key, clean)
            categoryId?.let { app.db.expenses().recategorisePayee(newKey, it) }
            accountId?.let { app.db.expenses().reaccountPayee(newKey, it) }
        }
        if (newKey != p.key) app.db.payees().delete(p.key)
        app.db.payees().upsert(PayeeRule(newKey, clean, categoryId, accountId))
    }
}

@Composable
private fun PayeeDialog(
    p: PayeeInfo, categories: List<Category>, accounts: List<Account>, onDismiss: () -> Unit,
    onSave: (name: String, categoryId: Long?, accountId: Long?, past: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(p.displayName) }
    var catId by remember { mutableStateOf(p.categoryId) }
    var accId by remember { mutableStateOf(p.accountId) }
    var past by remember { mutableStateOf(p.count > 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(p.displayName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name on entries") }, singleLine = true,
                    supportingText = { Text("Use the same name as another payee to merge them.") })
                Picker("Category", categories.firstOrNull { it.id == catId }?.name ?: "Not set",
                    listOf<Pair<String, Long?>>("Not set" to null) + categories.map { it.name to it.id }) { catId = it }
                Picker("Account", accounts.firstOrNull { it.id == accId }?.displayName() ?: "Not set (default account)",
                    listOf<Pair<String, Long?>>("Not set (default account)" to null) + accounts.map { it.displayName() to it.id }) { accId = it }
                if (p.count > 0) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { past = !past }) {
                    Checkbox(past, { past = it })
                    Text("Also change its ${p.count} past ${if (p.count == 1) "entry" else "entries"}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, catId, accId, past) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Picker(label: String, value: String, options: List<Pair<String, Long?>>, onPick: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { open = true }.padding(vertical = 6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = K.inkMuted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.ArrowDropDown, null, tint = K.inkMuted)
            }
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 320.dp)) {
            options.forEach { (n, id) -> DropdownMenuItem({ Text(n) }, { onPick(id); open = false }) }
        }
    }
}
