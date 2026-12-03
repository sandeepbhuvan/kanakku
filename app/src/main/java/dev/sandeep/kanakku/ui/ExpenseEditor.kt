package dev.sandeep.kanakku.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.util.Images
import dev.sandeep.kanakku.util.Currencies
import dev.sandeep.kanakku.util.Foreign
import dev.sandeep.kanakku.util.Rates
import dev.sandeep.kanakku.util.CardCycle
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import android.content.Intent
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.Draft
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The form behind manual add, edit, and the voice confirm sheet. Missing fields are highlighted. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditor(
    draft: Draft,
    categories: List<Category>,
    accounts: List<Account>,
    onChange: (Draft) -> Unit,
    highlightMissing: Boolean = false,
    allowPhoto: Boolean = true,
) {
    val f = draft.foreign
    val shownMinor = f?.minor ?: draft.amountPaise
    var amountText by remember(draft.id, draft.rawText, f?.code, shownMinor == null) {
        mutableStateOf(shownMinor?.let { Money.inputText(it) } ?: "")
    }
    var currencyMenu by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var accountMenu by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(TxType.DEBIT to "Spent", TxType.CREDIT to "Received").forEachIndexed { i, (t, label) ->
                SegmentedButton(
                    selected = draft.type == t, onClick = { onChange(draft.copy(type = t)) },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text(label) }
            }
        }

        val paidIn = f?.let { Currencies.any(it.code) } ?: Money.currency
        OutlinedTextField(
            value = amountText,
            onValueChange = { v ->
                val clean = v.filter { it.isDigit() || it == '.' || it == ',' }
                amountText = clean
                val minor = Money.parseInput(clean)
                onChange(
                    if (f != null) f.copy(minor = minor).let { nf -> draft.copy(foreign = nf, amountPaise = nf.converted) }
                    else draft.copy(amountPaise = minor)
                )
            },
            label = { Text(if (f != null) "Amount in ${paidIn.code}" else "Amount") },
            prefix = { Text(paidIn.symbol.trim() + " ") },
            trailingIcon = {
                Box {
                    TextButton(onClick = { currencyMenu = true }, contentPadding = PaddingValues(start = 8.dp, end = 4.dp)) {
                        Text(paidIn.code)
                        Icon(Icons.Rounded.ArrowDropDown, "Change the currency", Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = currencyMenu, onDismissRequest = { currencyMenu = false }, modifier = Modifier.heightIn(max = 280.dp)) {
                        (listOf(Money.currency) + Currencies.all.filter { it.code != Money.currency.code }).forEach { c ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(c.code, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(48.dp))
                                        Text(c.symbol.trim(), style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                onClick = {
                                    currencyMenu = false
                                    val minor = Money.parseInput(amountText)
                                    onChange(
                                        if (c.code == Money.currency.code) draft.copy(foreign = null, amountPaise = minor)
                                        else draft.copy(foreign = Foreign(c.code, minor, null), amountPaise = null)
                                    )
                                },
                            )
                        }
                    }
                }
            },
            textStyle = Amount.tile,
            isError = highlightMissing && shownMinor == null,
            supportingText = if (highlightMissing && shownMinor == null) ({ Text("Couldn't hear an amount") }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (f != null) ForeignRate(draft, f, highlightMissing, onChange)

        OutlinedTextField(
            value = draft.payee, onValueChange = { onChange(draft.copy(payee = it)) },
            label = { Text(if (draft.type == TxType.CREDIT) "From" else "Where / to whom") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )

        Text("Category", style = MaterialTheme.typography.labelLarge,
            color = if (highlightMissing && draft.categoryId == null) K.negative else K.inkMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            categories.forEach { c ->
                FilterChip(
                    selected = draft.categoryId == c.id,
                    onClick = { onChange(draft.copy(categoryId = c.id)) },
                    label = { Text(c.name) },
                    leadingIcon = { Icon(categoryIcon(c.icon), null, Modifier.size(18.dp)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = c.tint(K.dark),
                        selectedLabelColor = if (K.dark) K.background else K.ink,
                        selectedLeadingIconColor = if (K.dark) K.background else K.ink,
                    ),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PickerField(Icons.Rounded.CalendarMonth, draft.dateTime.toLocalDate().let { d ->
                when (d) { LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"; else -> d.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")) }
            }, Modifier.weight(1.4f)) { showDate = true }
            PickerField(Icons.Rounded.Schedule, draft.dateTime.toLocalTime().format(DateTimeFormatter.ofPattern("h:mm a")), Modifier.weight(1f)) { showTime = true }
        }
        if (draft.dateTime.isAfter(LocalDateTime.now().plusMinutes(5))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.WarningAmber, null, tint = K.peachStrong, modifier = Modifier.size(18.dp))
                Text("This is in the future. Check the date.", color = K.peachStrong, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Box {
            PickerField(null, accounts.firstOrNull { it.id == draft.accountId }?.displayName() ?: "No account", Modifier.fillMaxWidth(), label = "Paid with") { accountMenu = true }
            DropdownMenu(expanded = accountMenu, onDismissRequest = { accountMenu = false }) {
                DropdownMenuItem(text = { Text("No account") }, onClick = { onChange(draft.copy(accountId = null)); accountMenu = false })
                accounts.forEach { a ->
                    DropdownMenuItem(text = { Text(a.displayName()) }, onClick = { onChange(draft.copy(accountId = a.id)); accountMenu = false })
                }
            }
        }

        accounts.firstOrNull { it.id == draft.accountId && it.isCard }?.let { card ->
            CardCycle.billFor(draft.dateTime.toLocalDate(), card)?.let { b ->
                Text("Goes on the ${b.name} · due ${b.due.format(DateTimeFormatter.ofPattern("d MMM"))}",
                    style = MaterialTheme.typography.bodySmall, color = K.inkMuted, modifier = Modifier.padding(start = 4.dp))
            }
        }

        OutlinedTextField(
            value = draft.note, onValueChange = { onChange(draft.copy(note = it)) },
            label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth(),
        )

        if (allowPhoto) PhotoField(draft.photoPath) { onChange(draft.copy(photoPath = it)) }
    }

    if (showDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = draft.dateTime.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        onChange(draft.copy(dateTime = LocalDateTime.of(d, draft.dateTime.toLocalTime())))
                    }
                    showDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (showTime) {
        val t = draft.dateTime.toLocalTime()
        val state = rememberTimePickerState(t.hour, t.minute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { showTime = false },
            confirmButton = {
                TextButton(onClick = {
                    onChange(draft.copy(dateTime = LocalDateTime.of(draft.dateTime.toLocalDate(), LocalTime.of(state.hour, state.minute))))
                    showTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}

@Composable
private fun PickerField(icon: androidx.compose.ui.graphics.vector.ImageVector?, text: String, modifier: Modifier, label: String? = null, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(K.surfaceSunk).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        if (label != null) Text(label, style = MaterialTheme.typography.labelMedium, color = K.inkMuted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, tint = K.inkMuted, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge, color = K.ink)
        }
    }
}

/**
 * The rate for an amount paid in another currency: type it, fetch the latest, or check Google.
 * Picking a new currency fetches its rate straight away.
 */
@Composable
private fun ForeignRate(draft: Draft, f: Foreign, highlightMissing: Boolean, onChange: (Draft) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val home = Money.currency
    var rateText by remember(f.code) { mutableStateOf(f.rate?.let { Rates.text(it) } ?: "") }
    var status by remember(f.code) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // The fetch finishes after later edits, so it applies the rate to the newest draft.
    val latest by rememberUpdatedState(draft)

    fun setRate(r: Double?) {
        val d = latest
        val nf = (d.foreign ?: f).copy(rate = r)
        onChange(d.copy(foreign = nf, amountPaise = nf.converted))
    }
    fun fetch() {
        busy = true
        status = "Getting the latest rate…"
        scope.launch {
            val q = withContext(Dispatchers.IO) { runCatching { ctx.app.rates.quote(f.code, home.code, force = true) }.getOrNull() }
            busy = false
            if (q == null) { status = "Couldn't get a rate. Check your internet, or type the rate."; return@launch }
            rateText = Rates.text(q.rate)
            setRate(q.rate)
            val day = Instant.ofEpochMilli(q.asOfMillis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                .format(DateTimeFormatter.ofPattern("d MMM"))
            status = if (q.fresh) "Latest rate, updated $day" else "No internet: the last rate saved on this phone, from $day"
        }
    }
    LaunchedEffect(f.code) { if (f.rate == null) fetch() }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = rateText,
                onValueChange = { v ->
                    val clean = v.filter { it.isDigit() || it == '.' }
                    rateText = clean
                    status = "Your own rate"
                    setRate(clean.toDoubleOrNull()?.takeIf { it > 0 })
                },
                label = { Text("1 ${f.code} in ${home.code}") },
                prefix = { Text(home.symbol.trim() + " ") },
                isError = highlightMissing && f.rate == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { fetch() }, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Get the latest rate", tint = K.mintStrong) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                draft.amountPaise?.let { "= ${Money.format(it)}" } ?: "Enter the amount and the rate",
                style = MaterialTheme.typography.titleSmall, color = if (draft.amountPaise != null) K.ink else K.inkMuted,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = {
                val q = Uri.encode("1 ${f.code} to ${home.code}")
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$q"))) }
            }) { Text("Check on Google") }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = K.inkMuted) }
    }
}

/** Shown when Gemini later disagrees with an offline save. */
@Composable
fun SuggestionBanner(text: String, onApply: () -> Unit, onDismiss: () -> Unit) {
    KCard(color = K.lavender) {
        Text("Gemini heard it differently", style = MaterialTheme.typography.titleSmall, color = K.lavenderStrong)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = K.ink)
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onDismiss) { Text("Keep mine", color = K.lavenderStrong) }
            TextButton(onClick = onApply) { Text("Use Gemini's", color = K.lavenderStrong) }
        }
    }
}

/** An optional photo of the bill or receipt: camera or gallery, kept small in the app's own storage. */
@Composable
fun PhotoField(path: String?, onChange: (String?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<Uri?>(null) }
    var full by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun keep(uri: Uri) {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(ctx.app.photoDir(), "photo_${System.currentTimeMillis()}.jpg")
                    f.writeBytes(Images.shrink(ctx, uri))
                    f.path
                }
            }
            r.fold({ onChange(it); error = null }, { error = "Couldn't add that photo: ${it.message}" })
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) pending?.let { keep(it) } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { keep(it) } }
    fun takePhoto() {
        val dir = File(ctx.cacheDir, "bills").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(dir, "photo_${System.currentTimeMillis()}.jpg"))
        pending = uri
        camera.launch(uri)
    }
    val thumb by produceState<Bitmap?>(null, path) { value = path?.let { withContext(Dispatchers.IO) { Images.load(it, 400) } } }

    Text("Photo (optional)", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
    if (path == null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { takePhoto() }) {
                Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(18.dp)); Text("  Camera")
            }
            OutlinedButton(onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Rounded.Image, null, Modifier.size(18.dp)); Text("  Gallery")
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val t = thumb
            if (t != null) {
                Image(t.asImageBitmap(), "Photo", Modifier.size(88.dp).clip(RoundedCornerShape(12.dp)).clickable { full = true }, contentScale = ContentScale.Crop)
            } else {
                Text("The photo isn't on this phone.", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
            }
            Column {
                if (t != null) TextButton(onClick = { full = true }) { Text("View") }
                TextButton(onClick = { onChange(null) }) { Text("Remove", color = K.negative) }
            }
        }
    }
    error?.let { Text(it, color = K.negative, style = MaterialTheme.typography.bodySmall) }

    if (full && path != null) {
        val big by produceState<Bitmap?>(null, path) { value = withContext(Dispatchers.IO) { Images.load(path, 2000) } }
        Dialog(onDismissRequest = { full = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { full = false }, contentAlignment = Alignment.Center) {
                big?.let { Image(it.asImageBitmap(), "Photo", Modifier.fillMaxWidth(), contentScale = ContentScale.Fit) }
            }
        }
    }
}
