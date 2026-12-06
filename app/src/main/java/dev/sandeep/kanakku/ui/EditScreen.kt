package dev.sandeep.kanakku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.Draft
import dev.sandeep.kanakku.ai.GeminiClient
import dev.sandeep.kanakku.ai.ParsedExpense
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.launch
import java.io.File
import java.time.format.DateTimeFormatter

/** Add (id = 0) or edit an entry. */
@Composable
fun EditScreen(id: Long, onDelete: (dev.sandeep.kanakku.data.Expense) -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var draft by remember { mutableStateOf<Draft?>(null) }
    var tried by remember { mutableStateOf(false) }
    // The category the entry had when opened, and the "change all of this payee's entries?" question.
    var openedCategory by remember { mutableStateOf<Long?>(null) }
    var askAll by remember { mutableStateOf<Pair<Draft, Int>?>(null) }

    LaunchedEffect(id) {
        draft = (if (id != 0L) app.db.expenses().get(id)?.let { Draft.from(it) } else null) ?: app.newDraft()
        openedCategory = draft?.categoryId
    }

    Scaffold(
        containerColor = K.background,
        topBar = {
            KTopBar(if (id == 0L) "New entry" else "Edit entry", onBack = onDone) {
                if (id != 0L) IconButton(onClick = { scope.launch { app.db.expenses().get(id)?.let(onDelete); onDone() } }) { Icon(Icons.Rounded.Delete, "Delete") }
            }
        },
    ) { pad ->
        val d = draft ?: return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            d.aiSuggestion?.let { json ->
                val p = runCatching { GeminiClient.json.decodeFromString(ParsedExpense.serializer(), json) }.getOrNull()
                if (p != null) {
                    val s = app.fromAi(p, categories, accounts, d.dateTime)
                    val desc = listOfNotNull(
                        s.amountPaise?.let { Money.format(it) },
                        categories.firstOrNull { it.id == s.categoryId }?.name,
                        s.dateTime.format(DateTimeFormatter.ofPattern("d MMM, h:mm a")),
                        p.transcript?.let { "“$it”" },
                    ).joinToString(" · ")
                    SuggestionBanner(desc,
                        onApply = {
                            draft = d.copy(
                                amountPaise = s.amountPaise ?: d.amountPaise, type = s.type,
                                payee = s.payee.ifBlank { d.payee }, categoryId = s.categoryId ?: d.categoryId,
                                accountId = s.accountId ?: d.accountId,
                                dateTime = if (p.date != null || p.time != null) s.dateTime else d.dateTime,
                                aiSuggestion = null, clipPath = null,
                            )
                            d.clipPath?.let { File(it).delete() }
                        },
                        onDismiss = { draft = d.copy(aiSuggestion = null, clipPath = null); d.clipPath?.let { File(it).delete() } },
                    )
                }
            }
            if (d.rawText.isNotBlank()) {
                Text("From: “${d.rawText.take(300)}”", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
            }
            ExpenseEditor(d, categories, accounts, { draft = it }, highlightMissing = tried)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = {
                    tried = true
                    if (d.amountPaise == null || d.categoryId == null) return@Button
                    scope.launch {
                        app.save(d); Widgets.refresh(ctx)
                        // Changed the category of an existing entry: offer to do the same for the payee's other entries.
                        val key = dev.sandeep.kanakku.data.PayeeMemory.key(d.payee)
                        val others = if (id != 0L && d.payee.isNotBlank() && d.categoryId != openedCategory)
                            app.db.expenses().payeeStats().filter { it.key == key && it.categoryId != d.categoryId }.sumOf { it.n } else 0
                        if (others > 0) askAll = d to others else onDone()
                    }
                }) { Text("Save") }
            }
            askAll?.let { (saved, n) ->
                val catName = categories.firstOrNull { it.id == saved.categoryId }?.name ?: "this category"
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { askAll = null; onDone() },
                    title = { Text("Change ${saved.payee}'s other entries?") },
                    text = { Text("$n more ${if (n == 1) "entry" else "entries"} from ${saved.payee} ${if (n == 1) "is" else "are"} in another category. " +
                        "Move ${if (n == 1) "it" else "them"} to $catName too? New entries from ${saved.payee} will go there as well.") },
                    confirmButton = {
                        TextButton(onClick = {
                            askAll = null
                            scope.launch {
                                val key = dev.sandeep.kanakku.data.PayeeMemory.key(saved.payee)
                                val rule = app.db.payees().get(key)
                                app.db.expenses().recategorisePayee(key, saved.categoryId!!)
                                app.db.payees().upsert(dev.sandeep.kanakku.data.PayeeRule(key, rule?.name ?: saved.payee.trim(), saved.categoryId, rule?.accountId))
                                Widgets.refresh(ctx); onDone()
                            }
                        }) { Text("Change all") }
                    },
                    dismissButton = { TextButton(onClick = { askAll = null; onDone() }) { Text("Just this one") } },
                )
            }
            if (tried && d.amountPaise == null) Text("Add an amount first.", color = K.negative)
            else if (tried && d.categoryId == null) Text("Pick a category.", color = K.negative)
        }
    }
}
