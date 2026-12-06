package dev.sandeep.kanakku.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalGroceryStore
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.ui.theme.K
import java.time.YearMonth
import java.time.format.DateTimeFormatter

fun Category.tint(dark: Boolean) = Color(if (dark) colorDark else color)

fun categoryIcon(key: String): ImageVector = when (key) {
    "food" -> Icons.Rounded.Restaurant
    "groceries" -> Icons.Rounded.LocalGroceryStore
    "transport" -> Icons.Rounded.DirectionsBus
    "fuel" -> Icons.Rounded.LocalGasStation
    "shopping" -> Icons.Rounded.ShoppingBag
    "bills" -> Icons.Rounded.Bolt
    "rent" -> Icons.Rounded.Home
    "health" -> Icons.Rounded.LocalHospital
    "entertainment" -> Icons.Rounded.Movie
    "education" -> Icons.Rounded.School
    "income" -> Icons.Rounded.Savings
    "others" -> Icons.Rounded.Category
    "coffee" -> Icons.Rounded.LocalCafe
    "fastfood" -> Icons.Rounded.Fastfood
    "bakery" -> Icons.Rounded.BakeryDining
    "drinks" -> Icons.Rounded.LocalBar
    "travel" -> Icons.Rounded.Flight
    "train" -> Icons.Rounded.Train
    "car" -> Icons.Rounded.DirectionsCar
    "bike" -> Icons.Rounded.TwoWheeler
    "taxi" -> Icons.Rounded.LocalTaxi
    "parking" -> Icons.Rounded.LocalParking
    "hotel" -> Icons.Rounded.Hotel
    "phone" -> Icons.Rounded.PhoneAndroid
    "wifi" -> Icons.Rounded.Wifi
    "water" -> Icons.Rounded.WaterDrop
    "subscriptions" -> Icons.Rounded.Subscriptions
    "music" -> Icons.Rounded.MusicNote
    "games" -> Icons.Rounded.SportsEsports
    "sports" -> Icons.Rounded.SportsSoccer
    "fitness" -> Icons.Rounded.FitnessCenter
    "personal_care" -> Icons.Rounded.Spa
    "salon" -> Icons.Rounded.ContentCut
    "pharmacy" -> Icons.Rounded.LocalPharmacy
    "medical" -> Icons.Rounded.MedicalServices
    "clothing" -> Icons.Rounded.Checkroom
    "electronics" -> Icons.Rounded.Devices
    "store" -> Icons.Rounded.Storefront
    "gift" -> Icons.Rounded.CardGiftcard
    "celebration" -> Icons.Rounded.Celebration
    "family" -> Icons.Rounded.FamilyRestroom
    "kids" -> Icons.Rounded.ChildCare
    "pets" -> Icons.Rounded.Pets
    "home_repair" -> Icons.Rounded.Handyman
    "help" -> Icons.Rounded.CleaningServices
    "laundry" -> Icons.Rounded.LocalLaundryService
    "books" -> Icons.AutoMirrored.Rounded.MenuBook
    "work" -> Icons.Rounded.Work
    "insurance" -> Icons.Rounded.HealthAndSafety
    "loan" -> Icons.Rounded.CreditCard
    "invest" -> Icons.AutoMirrored.Rounded.TrendingUp
    "tax" -> Icons.AutoMirrored.Rounded.ReceiptLong
    "atm" -> Icons.Rounded.LocalAtm
    "bank" -> Icons.Rounded.AccountBalance
    else -> Icons.Rounded.Category
}

/** Icons offered for a category, in the order shown. */
val categoryIconKeys = listOf(
    "food", "groceries", "transport", "fuel", "shopping", "bills", "rent", "health",
    "entertainment", "education", "income", "others", "coffee", "fastfood", "bakery", "drinks",
    "travel", "train", "car", "bike", "taxi", "parking", "hotel", "phone",
    "wifi", "water", "subscriptions", "music", "games", "sports", "fitness", "personal_care",
    "salon", "pharmacy", "medical", "clothing", "electronics", "store", "gift", "celebration",
    "family", "kids", "pets", "home_repair", "help", "laundry", "books", "work",
    "insurance", "loan", "invest", "tax", "atm",
)

@Composable
fun CategoryBadge(category: Category?, size: Dp = 40.dp) {
    val bg = category?.tint(K.dark) ?: K.surfaceSunk
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(categoryIcon(category?.icon ?: "others"), null, tint = if (K.dark) K.background else K.ink, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun KCard(modifier: Modifier = Modifier, color: Color = K.surface, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .clip(shape)
            .background(color)
            .border(1.dp, if (color == K.surface) K.outline else Color.Transparent, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content,
    )
}

@Composable
fun BudgetBar(spent: Long, budget: Long, modifier: Modifier = Modifier, color: Color = K.mintStrong) {
    val frac = if (budget <= 0) 0f else (spent.toFloat() / budget).coerceIn(0f, 1f)
    val over = spent > budget
    Box(modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(K.surfaceSunk)) {
        Box(Modifier.fillMaxWidth(frac).height(8.dp).clip(CircleShape).background(if (over) K.negative else color))
    }
}

data class Slice(val value: Long, val color: Color)

/** Which slice is under [p] in a [Donut] of [size] px, or null when [p] is off the ring. */
fun sliceAt(p: Offset, size: androidx.compose.ui.unit.IntSize, ringPx: Float, slices: List<Slice>, anyRadius: Boolean = false): Int? {
    if (slices.isEmpty()) return null
    val cx = size.width / 2f
    val cy = size.height / 2f
    val dx = p.x - cx
    val dy = p.y - cy
    val dist = kotlin.math.sqrt(dx * dx + dy * dy)
    val r = (minOf(size.width, size.height) - ringPx * 1.4f) / 2f
    if (!anyRadius && (dist < r - ringPx * 1.6f || dist > r + ringPx * 1.6f)) return null
    val angle = ((Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()) + 90 + 360) % 360).toFloat()
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    var acc = 0f
    slices.forEachIndexed { i, s ->
        acc += 360f * s.value / total
        if (angle < acc) return i
    }
    return slices.lastIndex
}

/** Mid-angle of slice [i] in degrees, 0 = top, clockwise. */
fun sliceMidAngle(i: Int, slices: List<Slice>): Float {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    val before = slices.take(i).sumOf { it.value }
    return 360f * (before + slices[i].value / 2f) / total
}

@Composable
fun Donut(
    slices: List<Slice>, modifier: Modifier = Modifier, thickness: Dp = 22.dp, selected: Int? = null,
    center: @Composable () -> Unit = {},
) {
    val total = slices.sumOf { it.value }.coerceAtLeast(1)
    val empty = K.surfaceSunk
    val gap = if (slices.size > 1) 2f else 0f
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = thickness.toPx()
            // Leave room for the selected slice to grow outward.
            val d = size.minDimension - stroke * 1.4f
            val topLeft = Offset((size.width - d) / 2, (size.height - d) / 2)
            if (slices.isEmpty()) {
                drawArc(empty, 0f, 360f, false, topLeft, Size(d, d), style = Stroke(stroke))
            } else {
                var start = -90f
                slices.forEachIndexed { i, s ->
                    val sweep = 360f * s.value / total
                    val on = selected == null || selected == i
                    drawArc(
                        s.color.copy(alpha = if (on) 1f else 0.35f), start + gap / 2, (sweep - gap).coerceAtLeast(0.5f), false,
                        topLeft, Size(d, d), style = Stroke(if (selected == i) stroke * 1.4f else stroke),
                    )
                    start += sweep
                }
            }
        }
        center()
    }
}

@Composable
fun MonthPicker(month: YearMonth, onChange: (YearMonth) -> Unit, modifier: Modifier = Modifier) {
    val fmt = DateTimeFormatter.ofPattern("MMMM yyyy")
    Row(
        modifier.clip(CircleShape).background(K.surfaceSunk).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onChange(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") }
        Text(month.format(fmt), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(150.dp), maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        IconButton(onClick = { onChange(month.plusMonths(1)) }, enabled = month < YearMonth.now()) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month")
        }
    }
}

/**
 * The month as a screen heading ("December", or "December 2025" for another year). Tap it for the
 * last two years of months.
 */
@Composable
fun MonthHeader(month: YearMonth, onChange: (YearMonth) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val now = YearMonth.now()
    fun name(m: YearMonth) = m.format(DateTimeFormatter.ofPattern(if (m.year == now.year) "MMMM" else "MMMM yyyy"))
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Pick a month") { open = true }
                .heightIn(min = 48.dp).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(name(month), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = K.inkMuted)
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 360.dp)) {
            (0L until 24L).map { now.minusMonths(it) }.forEach { m ->
                DropdownMenuItem(
                    { Text(name(m), fontWeight = if (m == month) FontWeight.SemiBold else FontWeight.Normal) },
                    { onChange(m); open = false },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KTopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) },
        navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = K.background),
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = K.inkMuted, modifier = modifier.padding(top = 8.dp, bottom = 4.dp))
}

@Composable
fun Pill(text: String, bg: Color, fg: Color) {
    Text(text, color = fg, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

val Gap = Arrangement.spacedBy(12.dp)
