package dev.sandeep.kanakku.split

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.GroupMember
import dev.sandeep.kanakku.data.Person
import dev.sandeep.kanakku.data.SplitGroup
import dev.sandeep.kanakku.ui.KCard
import dev.sandeep.kanakku.ui.KTopBar
import dev.sandeep.kanakku.ui.SectionLabel
import dev.sandeep.kanakku.ui.theme.K
import kotlinx.coroutines.launch

/** The people you usually split with, and groups of them. */
@Composable
fun PeopleScreen(onBack: () -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val people by remember { app.db.people().observePeople() }.collectAsState(emptyList())
    val groups by remember { app.db.people().observeGroups() }.collectAsState(emptyList())
    val members by remember { app.db.people().observeMembers() }.collectAsState(emptyList())
    var newName by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Person?>(null) }
    var editingGroup by remember { mutableStateOf<SplitGroup?>(null) }

    Scaffold(containerColor = K.background, topBar = { KTopBar("People and groups", onBack = onBack) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("Used in the Split tab. You're always \"Me\" and don't need adding.", color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
            }
            item { SectionLabel("People") }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newName, { newName = it }, Modifier.weight(1f), singleLine = true, label = { Text("Name") })
                    TextButton(enabled = newName.isNotBlank(), onClick = {
                        val n = Names.title(newName)
                        newName = ""
                        scope.launch { if (people.none { it.name.equals(n, true) }) app.db.people().upsert(Person(name = n)) }
                    }) { Text("Add") }
                }
            }
            items(people, key = { "p${it.id}" }) { p ->
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        IconButton(onClick = { renaming = p }) { Icon(Icons.Rounded.Edit, "Rename", tint = K.inkMuted) }
                        IconButton(onClick = { scope.launch { app.db.people().deletePerson(p.id) } }) { Icon(Icons.Rounded.Delete, "Delete", tint = K.inkMuted) }
                    }
                }
            }
            item { SectionLabel("Groups") }
            items(groups, key = { "g${it.id}" }) { g ->
                val names = members.filter { it.groupId == g.id }.mapNotNull { m -> people.firstOrNull { it.id == m.personId }?.name }
                KCard(onClick = { editingGroup = g }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.name, style = MaterialTheme.typography.titleSmall)
                            Text(names.joinToString(", ").ifBlank { "No one yet" }, color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { scope.launch { app.db.people().deleteGroup(g.id) } }) { Icon(Icons.Rounded.Delete, "Delete group", tint = K.inkMuted) }
                    }
                }
            }
            item {
                OutlinedButton(enabled = people.isNotEmpty(), onClick = { editingGroup = SplitGroup(name = "") }) { Text("New group") }
                if (people.isEmpty()) Text("Add some people first.", color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    renaming?.let { p ->
        var n by remember(p.id) { mutableStateOf(p.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = { OutlinedTextField(n, { n = it }, singleLine = true) },
            confirmButton = { TextButton(enabled = n.isNotBlank(), onClick = { scope.launch { app.db.people().upsert(p.copy(name = n.trim())) }; renaming = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    editingGroup?.let { g ->
        var name by remember(g.id) { mutableStateOf(g.name) }
        var chosen by remember(g.id) { mutableStateOf(members.filter { it.groupId == g.id }.map { it.personId }.toSet()) }
        AlertDialog(
            onDismissRequest = { editingGroup = null },
            title = { Text(if (g.id == 0L) "New group" else "Edit group") },
            text = {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Group name, e.g. Flatmates") })
                    people.forEach { p ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(p.id in chosen, { on -> chosen = if (on) chosen + p.id else chosen - p.id })
                            Text(p.name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch {
                        val id = app.db.people().upsert(g.copy(name = name.trim())).let { if (g.id != 0L) g.id else it }
                        app.db.people().clearGroup(id)
                        chosen.forEach { app.db.people().addMember(GroupMember(id, it)) }
                    }
                    editingGroup = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingGroup = null }) { Text("Cancel") } },
        )
    }
}
