package dev.sandeep.kanakku.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.ui.theme.K

data class NavItem(val label: String, val icon: ImageVector, val selected: Boolean, val onClick: () -> Unit)

/** How far the mic rises above the bar. */
private val MicRise = 22.dp

/**
 * Bottom navigation with the mic in the middle. Tap the mic to record, long-press to type an entry.
 * The strip above the bar that the mic rises into is see-through, so lists scroll under it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MicBottomBar(left: List<NavItem>, right: List<NavItem>, onMic: () -> Unit, onType: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(top = MicRise)) {
            HorizontalDivider(color = K.outline.copy(alpha = 0.6f), thickness = 0.5.dp)
            Row(
                Modifier.fillMaxWidth().background(K.surface).navigationBarsPadding().height(72.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                left.forEach { NavCell(it, Modifier.weight(1f)) }
                Spacer(Modifier.weight(1f))
                right.forEach { NavCell(it, Modifier.weight(1f)) }
            }
        }
        Box(
            Modifier.align(Alignment.TopCenter).size(68.dp).clip(CircleShape).background(K.surface).padding(4.dp)
                .clip(CircleShape).background(K.mintStrong)
                .combinedClickable(onClick = onMic, onLongClick = onType, onClickLabel = "Record an expense", onLongClickLabel = "Type an expense"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Mic, "Record an expense", tint = K.onMintStrong, modifier = Modifier.size(30.dp)) }
    }
}

@Composable
private fun NavCell(item: NavItem, modifier: Modifier) {
    val color = if (item.selected) K.mintStrong else K.inkMuted
    Column(
        modifier.heightIn(min = 56.dp).clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Tab, onClick = item.onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.clip(CircleShape).background(if (item.selected) K.mint else androidx.compose.ui.graphics.Color.Transparent)
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) { Icon(item.icon, null, tint = if (item.selected) K.ink else color, modifier = Modifier.size(22.dp)) }
        Text(item.label, style = MaterialTheme.typography.labelMedium, color = if (item.selected) K.ink else color,
            fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
