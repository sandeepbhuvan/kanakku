package dev.sandeep.kanakku.split

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.sandeep.kanakku.Draft
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.ui.ExpenseEditor
import dev.sandeep.kanakku.ui.KCard
import dev.sandeep.kanakku.ui.VSpace
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplitScreen(vm: SplitViewModel, padding: PaddingValues, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val known by remember { app.db.people().observePeople() }.collectAsState(emptyList())
    var addPeople by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf<Draft?>(null) }
    var askAdd by remember { mutableStateOf(false) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }

    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) photoUri?.let { vm.setBill(it) } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { vm.setBill(it) } }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.startRecording() }

    fun takePhoto() {
        val dir = File(ctx.cacheDir, "bills").apply { mkdirs() }
        val f = File(dir, "bill_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        photoUri = uri
        camera.launch(uri)
    }

    val keepHistory by remember { app.settings.flow }.collectAsState(null)
    fun finish() = scope.launch {
        vm.saveHistory()
        val d = vm.myShareDraft()
        if (d == null) vm.reset() else { closing = d; askAdd = true }
    }

    val result = vm.result
    LazyColumn(
        Modifier.fillMaxSize().background(K.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Split a bill", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = K.mintStrong, modifier = Modifier.weight(1f))
                if (keepHistory?.keepSplitHistory == true) IconButton(onClick = { onOpen("splits") }) { Icon(Icons.Rounded.History, "Past splits", tint = K.ink) }
                IconButton(onClick = { onOpen("people") }) { Icon(Icons.Rounded.Groups, "People and groups", tint = K.ink) }
                if (vm.hasResult || vm.text.isNotBlank() || vm.bill != null || vm.people.size > 1) TextButton(onClick = { finish() }) { Text("Done") }
            }
            Text(if (keepHistory?.keepSplitHistory == true) "Done saves this split to Past splits, and you can add your own share to your expenses."
                else "Nothing here is saved. When you're done you can add your own share to your expenses.",
                style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
        }

        // ---------------------------------------------------------------- input
        item {
            KCard {
                if (vm.recording) {
                    val s by animateFloatAsState(1f + vm.level * 0.5f, label = "level")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(48.dp).scale(s).clip(CircleShape).background(K.lavenderStrong.copy(alpha = 0.25f)))
                            Box(Modifier.size(44.dp).clip(CircleShape).background(K.mintStrong).clickable { vm.stopRecording() }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Check, "Done recording", tint = K.onMintStrong)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Listening…", style = MaterialTheme.typography.titleSmall, color = K.lavenderStrong)
                            Text("Say the total or the items, who shared and how. Tap ✓ when done.", style = MaterialTheme.typography.bodySmall, color = K.ink)
                        }
                        TextButton(onClick = { vm.cancelRecording() }) { Text("Cancel") }
                    }
                } else {
                    OutlinedTextField(
                        vm.text, { vm.text = it }, Modifier.fillMaxWidth(), minLines = 2,
                        placeholder = { Text("Dinner at Paragon 2400 with Medha and Arun. Arun didn't have the 600 drinks.") },
                    )
                    VSpace(8.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startRecording()
                            else mic.launch(Manifest.permission.RECORD_AUDIO)
                        }, enabled = !vm.busy) { Icon(Icons.Rounded.Mic, "Say it", tint = K.lavenderStrong) }
                        IconButton(onClick = { takePhoto() }, enabled = !vm.busy) { Icon(Icons.Rounded.PhotoCamera, "Photo of the bill", tint = K.ink) }
                        IconButton(onClick = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !vm.busy) {
                            Icon(Icons.Rounded.Image, "Bill from gallery", tint = K.ink)
                        }
                        Box(Modifier.weight(1f))
                        if (vm.busy) CircularProgressIndicator(Modifier.size(28.dp), color = K.mintStrong)
                        else Button(onClick = { vm.work() }, enabled = vm.text.isNotBlank() || vm.bill != null) {
                            Icon(Icons.AutoMirrored.Rounded.Send, null, Modifier.size(18.dp)); Text("  Work it out")
                        }
                    }
                }
                vm.billPreview?.let { bmp ->
                    VSpace(8.dp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Image(bmp.asImageBitmap(), "Bill", Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                        Text("Bill added. Tap Work it out to read it.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = K.ink)
                        IconButton(onClick = { vm.clearBill() }) { Icon(Icons.Rounded.Close, "Remove the bill", tint = K.inkMuted) }
                    }
                }
            }
        }

        // ---------------------------------------------------------------- people
        item {
            KCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Who's splitting", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { addPeople = true }) { Icon(Icons.Rounded.PersonAdd, null, Modifier.size(18.dp)); Text("  Add") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    vm.people.forEach { p ->
                        val isNew = p != ME && known.none { it.name.equals(p, true) }
                        InputChip(
                            selected = false, onClick = {},
                            label = { Text(if (p == ME) "Me" else p) },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isNew) Text("Save", Modifier.clickable { vm.saveToList(p) }.padding(horizontal = 4.dp),
                                        color = K.mintStrong, style = MaterialTheme.typography.labelMedium)
                                    if (p != ME || vm.people.size > 1) Icon(Icons.Rounded.Close, "Remove $p", Modifier.size(16.dp).clickable { vm.removePerson(p) })
                                }
                            },
                        )
                    }
                }
                if (vm.people.any { p -> p != ME && known.none { it.name.equals(p, true) } })
                    Text("Tap Save on a new name to keep it in your people list.", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
            }
        }

        // ---------------------------------------------------------------- result
        vm.notice?.let { n -> item { KCard(color = K.butter) { Text(n, color = K.ink, style = MaterialTheme.typography.bodyMedium) } } }
        vm.heard?.let { h -> item { Text("“${h.take(300)}”", color = K.inkMuted, style = MaterialTheme.typography.bodySmall) } }

        if (vm.hasResult) {
            item {
                OutlinedTextField(vm.merchant, { vm.merchant = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Where (optional)") })
            }
            item { Text("Items", style = MaterialTheme.typography.titleMedium) }
            itemsIndexed(vm.items) { i, it ->
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(it.name, { v -> vm.items[i] = it.copy(name = v) }, Modifier.weight(1f), singleLine = true)
                        if (it.unitPaise != null) MoneyField(it.unitPaise, Modifier.width(110.dp)) { p -> vm.items[i] = it.withUnitPrice(p ?: 0) }
                        else MoneyField(it.amountPaise, Modifier.width(110.dp)) { p -> vm.items[i] = it.copy(amountPaise = p ?: 0) }
                        IconButton(onClick = { vm.items.removeAt(i) }) { Icon(Icons.Rounded.Delete, "Remove item", tint = K.inkMuted) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!it.byQuantity, { vm.setByQuantity(i, false) }, { Text("Equally") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = K.lavender))
                        FilterChip(it.byQuantity, { vm.setByQuantity(i, true) }, { Text("By quantity") },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = K.lavender))
                        if (it.byQuantity) FilterChip(it.unitPaise != null, {
                            vm.items[i] = if (it.unitPaise != null) it.withUnitPrice(null)
                            else it.withUnitPrice(if (it.totalUnits > 0) Math.round(it.amountPaise / it.totalUnits) else it.amountPaise)
                        }, { Text("Price is for one") }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = K.lavender))
                    }
                    if (!it.byQuantity) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val sharing = it.sharedBy.ifEmpty { vm.people.toSet() }
                        vm.people.forEach { p ->
                            FilterChip(p in sharing, { vm.toggle(i, p) }, { Text(if (p == ME) "Me" else p) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = K.mint))
                        }
                    } else QuantityRows(it, vm.people, onStep = { p, d -> vm.step(i, p, d) }, onSet = { p, q -> vm.setQty(i, p, q) })
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.items += SplitItem("Item ${vm.items.size + 1}", 0) }) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text(" Item") }
                    OutlinedButton(onClick = { vm.extras += SplitExtra("Tax", 0) }) { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Text(" Tax, tip or discount") }
                }
            }
            if (vm.extras.isNotEmpty()) {
                item {
                    Text("Tax, tip, discounts", style = MaterialTheme.typography.titleSmall)
                    Text("Shared in proportion to what each person had. Use a minus amount for a discount.",
                        style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                }
                itemsIndexed(vm.extras) { i, e ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(e.name, { v -> vm.extras[i] = e.copy(name = v) }, Modifier.weight(1f), singleLine = true)
                        MoneyField(e.amountPaise, Modifier.width(110.dp), allowNegative = true) { p -> vm.extras[i] = e.copy(amountPaise = p ?: 0) }
                        IconButton(onClick = { vm.extras.removeAt(i) }) { Icon(Icons.Rounded.Delete, "Remove", tint = K.inkMuted) }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Bill total", style = MaterialTheme.typography.titleSmall)
                        Text(if (vm.items.isEmpty()) "Split between everyone below." else "Optional, to check the items add up.",
                            style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                    }
                    MoneyField(vm.totalPaise, Modifier.width(130.dp)) { vm.totalPaise = it }
                }
            }
            if (vm.items.isEmpty()) item { SharesEditor(vm) }

            // ------------------------------------------------------------ per person
            item {
                KCard(color = K.surfaceSunk) {
                    Text("Each person's share", style = MaterialTheme.typography.titleMedium)
                    VSpace(6.dp)
                    result.perPerson.forEach { (p, paise) ->
                        var open by remember(p) { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (p == ME) "Me" else p, Modifier.weight(1f), fontWeight = if (p == ME) FontWeight.SemiBold else FontWeight.Normal)
                            Text(Money.format(paise), style = Amount.row)
                        }
                        if (open) result.breakdown[p].orEmpty().forEach { (what, v) ->
                            Row(Modifier.padding(start = 12.dp, bottom = 2.dp)) {
                                Text(what, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = K.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(Money.format(v), style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                            }
                        }
                    }
                    VSpace(6.dp)
                    Row {
                        Text("Total", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(Money.format(result.computedTotal), style = Amount.row)
                    }
                    if (result.gapPaise != 0L && (vm.totalPaise != null || vm.items.isEmpty())) {
                        Text(
                            if (result.gapPaise > 0) "${Money.format(result.gapPaise)} of the bill isn't covered yet." else "Shares are ${Money.format(-result.gapPaise)} more than the bill.",
                            color = K.negative, style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    androidx.compose.material3.OutlinedButton(onClick = { ShareText.send(ctx, vm.shareText()) }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Text("  Share")
                    }
                    Button(onClick = { finish() }, Modifier.weight(1f)) { Text("Done") }
                }
            }
        }
    }

    if (addPeople) AddPeopleDialog(vm, onClose = { addPeople = false })

    if (askAdd) closing?.let { d ->
        AlertDialog(
            onDismissRequest = { askAdd = false; closing = null },
            title = { Text("Add your share to your expenses?") },
            text = { Text("Your share is ${Money.format(d.amountPaise ?: 0)}. You can check it before it's saved.") },
            confirmButton = { TextButton(onClick = { askAdd = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { askAdd = false; closing = null; vm.reset() }) { Text("No, just close") } },
        )
    }
    if (!askAdd) closing?.let { start -> AddShareDialog(start, onCancel = { closing = null }, onSaved = { closing = null; vm.reset(); Widgets.refresh(ctx) }, save = { vm.save(it) }) }
}

/** A rupee amount box that reports paise. */
/** One row per person: name, − quantity +, and what that comes to. */
@Composable
private fun QuantityRows(item: SplitItem, people: List<String>, onStep: (String, Double) -> Unit, onSet: (String, Double) -> Unit) {
    val units = people.map { p -> if (item.units.isEmpty()) 1.0 else item.units[p] ?: 0.0 }
    val shares = if (units.sum() > 0) SplitMath.allocate(item.amountPaise, units) else people.map { 0L }
    Column {
        people.forEachIndexed { k, p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (p == ME) "Me" else p, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onStep(p, -0.5) }, enabled = units[k] > 0) { Icon(Icons.Rounded.Remove, "One half less for ${if (p == ME) "me" else p}") }
                QtyField(units[k], Modifier.width(64.dp)) { onSet(p, it) }
                IconButton(onClick = { onStep(p, 0.5) }) { Icon(Icons.Rounded.Add, "One half more for ${if (p == ME) "me" else p}") }
                Text(Money.format(shares[k]), Modifier.width(84.dp), style = MaterialTheme.typography.bodyMedium,
                    color = if (shares[k] == 0L) K.inkMuted else K.ink, textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1)
            }
        }
        val total = units.sum()
        Text(
            item.unitPaise?.let { "${Money.format(it)} each × ${SplitMath.trim(total)} = ${Money.format(item.amountPaise)}" }
                ?: "${SplitMath.trim(total)} in all · ${Money.format(item.amountPaise)} shared by how many each had",
            style = MaterialTheme.typography.bodySmall, color = K.inkMuted, modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun QtyField(qty: Double, modifier: Modifier, onChange: (Double) -> Unit) {
    var text by remember { mutableStateOf(SplitMath.trim(qty)) }
    androidx.compose.runtime.LaunchedEffect(qty) { if (text.toDoubleOrNull() != qty) text = SplitMath.trim(qty) }
    OutlinedTextField(
        text,
        { v ->
            text = v.filter { c -> c.isDigit() || c == '.' }.take(5)
            text.toDoubleOrNull()?.let(onChange) ?: if (text.isEmpty()) onChange(0.0) else Unit
        },
        modifier, singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

@Composable
private fun MoneyField(paise: Long?, modifier: Modifier, allowNegative: Boolean = false, onChange: (Long?) -> Unit) {
    fun show(p: Long?) = p?.takeIf { it != 0L }?.let { Money.inputText(kotlin.math.abs(it)).let { t -> if (it < 0) "-$t" else t } } ?: ""
    fun read(t: String): Long? = Money.parseInput(t.removePrefix("-"))?.let { if (t.startsWith("-")) -it else it }
    var text by remember { mutableStateOf(show(paise)) }
    // Follow changes made elsewhere (a new reading of the bill) without fighting what's being typed.
    androidx.compose.runtime.LaunchedEffect(paise) { if ((read(text) ?: 0L) != (paise ?: 0L)) text = show(paise) }
    OutlinedTextField(
        text,
        { v ->
            text = v.filterIndexed { i, c -> c.isDigit() || c == '.' || (allowNegative && c == '-' && i == 0) }
            onChange(read(text))
        },
        modifier, singleLine = true, prefix = { Text(Money.symbol) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** When there are no items: everyone shares equally unless you set an amount, a % or parts for someone. */
@Composable
private fun SharesEditor(vm: SplitViewModel) {
    KCard {
        Text("How to split it", style = MaterialTheme.typography.titleSmall)
        Text("Equal unless you set a fixed amount, a percent or parts (2 parts = double) for someone.",
            style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
        vm.people.forEach { p ->
            val s = vm.shares.firstOrNull { it.person == p }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                Text(if (p == ME) "Me" else p, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                FilterChip(s == null, { vm.shares.removeAll { it.person == p } }, { Text("Equal") })
                ShareKind.entries.forEach { k ->
                    FilterChip(s?.kind == k, {
                        vm.shares.removeAll { it.person == p }
                        vm.shares += Share(p, k, if (k == ShareKind.PARTS) 2.0 else 0.0)
                    }, { Text(k.label) })
                }
            }
            if (s != null) {
                var t by remember(p, s.kind) { mutableStateOf(if (s.value == 0.0) "" else s.value.toString().removeSuffix(".0")) }
                OutlinedTextField(t, { v ->
                    t = v.filter { it.isDigit() || it == '.' }
                    val i = vm.shares.indexOfFirst { it.person == p }
                    if (i >= 0) vm.shares[i] = s.copy(value = t.toDoubleOrNull() ?: 0.0)
                }, Modifier.fillMaxWidth().padding(start = 24.dp), singleLine = true,
                    label = { Text(when (s.kind) { ShareKind.AMOUNT -> "Amount in ${Money.symbol}"; ShareKind.PERCENT -> "Percent of the bill"; ShareKind.PARTS -> "Parts (others have 1)" }) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPeopleDialog(vm: SplitViewModel, onClose: () -> Unit) {
    val app = LocalContext.current.app
    val people by remember { app.db.people().observePeople() }.collectAsState(emptyList())
    val groups by remember { app.db.people().observeGroups() }.collectAsState(emptyList())
    val members by remember { app.db.people().observeMembers() }.collectAsState(emptyList())
    var name by remember { mutableStateOf("") }
    var save by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add people") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("New name") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(save, { save = it })
                    Text("Save to my people", Modifier.weight(1f))
                    TextButton(enabled = name.isNotBlank(), onClick = {
                        val n = Names.title(name)
                        vm.addPerson(n); if (save) vm.saveToList(n); name = ""
                    }) { Text("Add") }
                }
                if (groups.isNotEmpty()) {
                    Text("Groups", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        groups.forEach { g ->
                            val names = members.filter { it.groupId == g.id }.mapNotNull { m -> people.firstOrNull { it.id == m.personId }?.name }
                            FilterChip(names.isNotEmpty() && names.all { it in vm.people }, { names.forEach(vm::addPerson) },
                                { Text("${g.name} (${names.size})") }, leadingIcon = { Icon(Icons.Rounded.Groups, null, Modifier.size(16.dp)) })
                        }
                    }
                }
                if (people.isNotEmpty()) {
                    Text("My people", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        people.forEach { p ->
                            val inSplit = p.name in vm.people
                            FilterChip(inSplit, { if (inSplit) vm.removePerson(p.name) else vm.addPerson(p.name) }, { Text(p.name) })
                        }
                    }
                } else Text("People you save show up here next time.", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

/** Your share, in the usual expense form, to check before it's saved. */
@Composable
private fun AddShareDialog(start: Draft, onCancel: () -> Unit, onSaved: () -> Unit, save: suspend (Draft) -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var d by remember(start) { mutableStateOf(start) }
    var tried by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Your share") },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                ExpenseEditor(d, categories, accounts, { d = it }, highlightMissing = true)
                if (tried && d.categoryId == null) Text("Pick a category.", color = K.negative)
                if (tried && d.amountPaise == null) Text("Add an amount first.", color = K.negative)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                tried = true
                if (d.amountPaise != null && d.categoryId != null) scope.launch { save(d); onSaved() }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Back") } },
    )
}
