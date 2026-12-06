package dev.sandeep.kanakku.split

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.SplitRecord
import dev.sandeep.kanakku.data.SplitShare
import dev.sandeep.kanakku.ui.KCard
import dev.sandeep.kanakku.ui.KTopBar
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.format.DateTimeFormatter

object SplitHistory {
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = ListSerializer(SplitShare.serializer())
    fun shares(r: SplitRecord): List<SplitShare> = runCatching { json.decodeFromString(ser, r.sharesJson) }.getOrDefault(emptyList())
    fun encode(s: List<SplitShare>): String = json.encodeToString(ser, s)

    /** What others still owe on a split: shares not ticked as settled, leaving out your own. */
    fun outstanding(s: List<SplitShare>): Long = s.filter { it.name != ME && !it.settled }.sumOf { it.paise }
}

/** Past splits, kept only while "Keep split history" is on. Tick people off as they settle. */
@Composable
fun SplitHistoryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val records by remember { app.db.splits().observeAll() }.collectAsState(emptyList())

    Scaffold(containerColor = K.background, topBar = { KTopBar("Past splits", onBack = onBack) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (records.isEmpty()) item {
                Text("No saved splits yet. With \"Keep split history\" on, each split is saved here when you tap Done.",
                    color = K.inkMuted, style = MaterialTheme.typography.bodyMedium)
            }
            val owed = records.sumOf { SplitHistory.outstanding(SplitHistory.shares(it)) }
            if (owed > 0) item {
                Text("Not settled yet: ${Money.format(owed)}", style = MaterialTheme.typography.titleSmall, color = K.peachStrong)
            }
            items(records, key = { it.id }) { r ->
                val shares = SplitHistory.shares(r)
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                            Text(r.title, style = MaterialTheme.typography.titleSmall)
                            Text("${Time.dateTime(r.timestamp).format(DateTimeFormatter.ofPattern("d MMM yyyy"))} · ${Money.format(r.totalPaise)}",
                                style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                        }
                        IconButton(onClick = { scope.launch { app.db.splits().delete(r) } }) { Icon(Icons.Rounded.Delete, "Delete this split", tint = K.inkMuted) }
                    }
                    shares.forEachIndexed { i, s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (s.name == ME) {
                                Text("You", Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
                            } else {
                                Checkbox(s.settled, { on ->
                                    val next = shares.toMutableList().also { it[i] = s.copy(settled = on) }
                                    scope.launch { app.db.splits().upsert(r.copy(sharesJson = SplitHistory.encode(next))) }
                                })
                                Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                    textDecoration = if (s.settled) TextDecoration.LineThrough else null)
                            }
                            Text(Money.format(s.paise), style = MaterialTheme.typography.bodyMedium, color = if (s.settled) K.inkMuted else K.ink)
                            if (s.name != ME && !s.settled && s.paise > 0) androidx.compose.material3.TextButton(onClick = {
                                ShareText.send(ctx, ShareText.reminder(s.name, r.title, Time.dateTime(r.timestamp).toLocalDate(), s.paise))
                            }) { Text("Remind") }
                        }
                    }
                }
            }
        }
    }
}
