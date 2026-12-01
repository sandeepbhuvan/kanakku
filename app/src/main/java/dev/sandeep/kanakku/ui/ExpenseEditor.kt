package dev.sandeep.kanakku.ui

import androidx.compose.foundation.background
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
) {
    var amountText by remember(draft.id, draft.rawText, draft.amountPaise == null) {
        mutableStateOf(draft.amountPaise?.let { Money.inputText(it) } ?: "")
    }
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

        OutlinedTextField(
            value = amountText,
            onValueChange = { v ->
                val clean = v.filter { it.isDigit() || it == '.' || it == ',' }
                amountText = clean
                onChange(draft.copy(amountPaise = Money.parseInput(clean)))
            },
            label = { Text("Amount") },
            prefix = { Text("₹ ") },
            textStyle = Amount.tile,
            isError = highlightMissing && draft.amountPaise == null,
            supportingText = if (highlightMissing && draft.amountPaise == null) ({ Text("Couldn't hear an amount") }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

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

        OutlinedTextField(
            value = draft.note, onValueChange = { onChange(draft.copy(note = it)) },
            label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth(),
        )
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
