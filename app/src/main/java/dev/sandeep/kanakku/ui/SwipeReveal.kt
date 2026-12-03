package dev.sandeep.kanakku.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.ui.theme.K
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Swipe the row left to show a Delete button behind it. A rightward swipe on a closed row is left
 * alone, so the tab pager still gets it.
 */
@Composable
fun SwipeToReveal(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    onDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    val widthDp = 96.dp
    val max = with(LocalDensity.current) { widthDp.toPx() }
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val report by rememberUpdatedState(onOpenChange)

    // Another row opened, or the list closed this one.
    LaunchedEffect(open) { offset.animateTo(if (open) -max else 0f) }

    Box(Modifier.fillMaxWidth()) {
        Box(
            Modifier.matchParentSize().clip(RoundedCornerShape(20.dp)).background(K.negative),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Column(
                Modifier.width(widthDp).fillMaxHeight().clickable(enabled = open, onClick = onDelete),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Delete, null, tint = Color.White)
                Text("Delete", color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .pointerInput(max) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            // Only claim the drag when it opens the row, or moves a row that is already open.
                            if (over < 0f || offset.value < 0f) {
                                change.consume()
                                scope.launch { offset.snapTo((offset.value + over).coerceIn(-max, 0f)) }
                            }
                        } ?: return@awaitEachGesture
                        val tracker = VelocityTracker()
                        tracker.addPosition(start.uptimeMillis, start.position)
                        horizontalDrag(start.id) { ch ->
                            tracker.addPosition(ch.uptimeMillis, ch.position)
                            val dx = ch.positionChange().x
                            scope.launch { offset.snapTo((offset.value + dx).coerceIn(-max, 0f)) }
                            ch.consume()
                        }
                        val v = tracker.calculateVelocity().x
                        val nowOpen = when {
                            v < -700f -> true
                            v > 700f -> false
                            else -> offset.value < -max / 2
                        }
                        scope.launch { offset.animateTo(if (nowOpen) -max else 0f) }
                        report(nowOpen)
                    }
                },
        ) { content() }
    }
}
