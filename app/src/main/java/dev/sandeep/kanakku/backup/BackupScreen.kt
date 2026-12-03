package dev.sandeep.kanakku.backup

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.Identity
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.BackupEvery
import dev.sandeep.kanakku.ui.ChoiceRow
import dev.sandeep.kanakku.ui.KCard
import dev.sandeep.kanakku.ui.KTopBar
import dev.sandeep.kanakku.ui.NavRow
import dev.sandeep.kanakku.ui.SectionLabel
import dev.sandeep.kanakku.ui.theme.K
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Automatic backups: a folder on the phone and/or Google Drive, each on its own schedule. */
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val settings by app.settings.flow.collectAsState(null)
    var connecting by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        scope.launch {
            val every = app.settings.current().localEvery.takeIf { it != BackupEvery.OFF } ?: BackupEvery.DAILY
            app.settings.setLocalBackup(every, uri.toString())
            AutoBackup.schedule(ctx, AutoBackup.LOCAL, every)
            AutoBackup.runNow(ctx, AutoBackup.LOCAL)
        }
    }

    /** Signed in and agreed: remember the account, schedule, and back up once now. */
    fun connected(token: String?) {
        scope.launch {
            val email = token?.let { t -> withContext(Dispatchers.IO) { DriveApi(t).email() } }
            if (token == null) { connecting = false; Toast.makeText(ctx, "Google Drive didn't connect", Toast.LENGTH_LONG).show(); return@launch }
            val every = app.settings.current().driveEvery.takeIf { it != BackupEvery.OFF } ?: BackupEvery.DAILY
            app.settings.setDriveBackup(every, email ?: "your Google account")
            AutoBackup.schedule(ctx, AutoBackup.DRIVE, every)
            AutoBackup.runNow(ctx, AutoBackup.DRIVE)
            connecting = false
        }
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val token = runCatching { AutoBackup.resultFrom(ctx, r.data).accessToken }.getOrNull()
        connected(token)
    }

    fun connectDrive() {
        connecting = true
        Identity.getAuthorizationClient(ctx).authorize(AutoBackup.request())
            .addOnSuccessListener { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) consent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                else connected(r.accessToken)
            }
            .addOnFailureListener { e ->
                connecting = false
                Toast.makeText(ctx, "Google Drive sign-in isn't set up for this app yet (${e.message ?: "error"}).", Toast.LENGTH_LONG).show()
            }
    }

    Scaffold(containerColor = K.background, topBar = { KTopBar("Automatic backups", onBack = onBack) }) { pad ->
        val s = settings ?: return@Scaffold
        val options = BackupEvery.entries.map { it.name to it.label }
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("Backups hold your entries, categories, accounts, budgets, recurring items, people and split history. " +
                    "Expense photos and voice clips aren't included. Each place keeps the newest ${AutoBackup.KEEP}.",
                    style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
            }

            item { SectionLabel("Folder on this phone") }
            item {
                NavRow("Folder", s.localFolder?.let { AutoBackup.folderLabel(it) } ?: "Not chosen: pick one, e.g. Documents") { folderPicker.launch(null) }
            }
            if (s.localFolder != null) {
                item {
                    ChoiceRow("How often", options, s.localEvery.name) { v ->
                        scope.launch {
                            val e = BackupEvery.valueOf(v)
                            app.settings.setLocalBackup(e, s.localFolder); AutoBackup.schedule(ctx, AutoBackup.LOCAL, e)
                        }
                    }
                }
                item { Status(s.lastLocal, onNow = { AutoBackup.runNow(ctx, AutoBackup.LOCAL) }) }
            }

            item { SectionLabel("Google Drive") }
            if (s.driveEmail == null) {
                item {
                    NavRow(if (connecting) "Connecting…" else "Connect Google Drive",
                        "Backups go to a \"${DriveApi.FOLDER}\" folder. Kanakku can only see files it made.") { if (!connecting) connectDrive() }
                }
            } else {
                item {
                    KCard {
                        Text("Connected", style = MaterialTheme.typography.titleSmall)
                        Text("${s.driveEmail} · Drive › ${DriveApi.FOLDER}", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                        Row {
                            TextButton(onClick = { connectDrive() }) { Text("Reconnect") }
                            TextButton(onClick = {
                                scope.launch {
                                    app.settings.setDriveBackup(BackupEvery.OFF, null)
                                    AutoBackup.schedule(ctx, AutoBackup.DRIVE, BackupEvery.OFF)
                                }
                            }) { Text("Disconnect", color = K.negative) }
                        }
                    }
                }
                item {
                    ChoiceRow("How often", options, s.driveEvery.name) { v ->
                        scope.launch {
                            val e = BackupEvery.valueOf(v)
                            app.settings.setDriveBackup(e, s.driveEmail); AutoBackup.schedule(ctx, AutoBackup.DRIVE, e)
                        }
                    }
                }
                item { Status(s.lastDrive, onNow = { AutoBackup.runNow(ctx, AutoBackup.DRIVE) }) }
            }

            item {
                Text("To restore, use Settings › Restore from a file and pick a backup from the folder or from Drive. " +
                    "The phone may run hourly backups late to save battery.",
                    style = MaterialTheme.typography.bodySmall, color = K.inkMuted, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

@Composable
private fun Status(last: String?, onNow: () -> Unit) {
    KCard {
        Text("Last backup", style = MaterialTheme.typography.titleSmall)
        Text(last ?: "None yet", style = MaterialTheme.typography.bodySmall,
            color = if (last?.contains("failed") == true) K.negative else K.inkMuted)
        OutlinedButton(onClick = onNow, modifier = Modifier.padding(top = 4.dp)) { Text("Back up now") }
    }
}
