package dev.sandeep.kanakku.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Lang
import dev.sandeep.kanakku.util.Languages
import kotlinx.coroutines.launch

/**
 * Which languages you speak. Voice understands any mix of them with English; the offline recogniser
 * offers only these. English is always on.
 */
@Composable
fun LanguagesScreen(current: Set<String>, onboarding: Boolean = false, onDone: () -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf(current + "en") }
    val main = Languages.all.take(2)
    val more = Languages.all.drop(2)

    fun save() = scope.launch {
        app.settings.setLanguages(picked)
        // Keep the offline recogniser on a language that's still chosen.
        val s = app.settings.current()
        if (Languages.chosen(picked).none { it.speech == s.offlineLanguage }) app.settings.setOfflineLanguage("en-IN")
        onDone()
    }

    Scaffold(
        containerColor = K.background,
        topBar = { if (!onboarding) KTopBar("Languages you speak", onBack = { save() }) },
        bottomBar = {
            Box(Modifier.fillMaxWidth().background(K.background).navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
                Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(if (onboarding) "Continue" else "Done") }
            }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onboarding) item {
                Column(Modifier.padding(top = 32.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Which languages do you speak?", style = MaterialTheme.typography.headlineSmall)
                    Text("Say “lunch 450 yesterday” in any of these, or mix them with English.",
                        style = MaterialTheme.typography.bodyLarge, color = K.inkMuted)
                }
            } else item {
                Text("Voice understands any mix of these with English. You can change this any time.",
                    style = MaterialTheme.typography.bodyMedium, color = K.inkMuted, modifier = Modifier.padding(bottom = 8.dp))
            }
            items(main, key = { it.code }) { l -> LangRow(l, l.code in picked, locked = l.code == "en") { picked = toggle(picked, l.code) } }
            item {
                Text("More Indian languages", style = MaterialTheme.typography.labelLarge, color = K.inkMuted,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            items(more, key = { it.code }) { l -> LangRow(l, l.code in picked, locked = false) { picked = toggle(picked, l.code) } }
        }
    }
}

private fun toggle(s: Set<String>, code: String) = if (code in s) s - code else s + code

@Composable
private fun LangRow(l: Lang, on: Boolean, locked: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape)
            .background(if (on) K.mint else K.surface)
            .border(BorderStroke(1.dp, if (on) K.mintStrong else K.outline), shape)
            .clickable(enabled = !locked, role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (on) Icon(Icons.Rounded.Check, null, tint = K.mintStrong, modifier = Modifier.size(20.dp))
        }
        Text(Languages.label(l), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (locked) Text("Always on", style = MaterialTheme.typography.labelMedium, color = K.inkMuted)
    }
}
