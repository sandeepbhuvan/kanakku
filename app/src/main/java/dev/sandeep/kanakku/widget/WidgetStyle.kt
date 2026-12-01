package dev.sandeep.kanakku.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import androidx.lifecycle.lifecycleScope
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.ThemeMode
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.ui.theme.KanakkuTheme
import kotlinx.coroutines.launch

/** Every style has a day and a night look; the phone's dark mode picks one. */
enum class WidgetStyle(val label: String) { MONO("Mono"), MINT("Mint"), LAVENDER("Lavender"), PEACH("Peach") }

class WPalette(
    val bg: ColorProvider, val disc: ColorProvider, val onDisc: ColorProvider,
    val soft: ColorProvider, val text: ColorProvider, val muted: ColorProvider, val line: ColorProvider,
)

private fun cp(day: Long, night: Long) = ColorProvider(day = Color(day), night = Color(night))

fun WidgetStyle.palette(): WPalette = when (this) {
    WidgetStyle.MONO -> WPalette(cp(0xFFFFFFFF, 0xFF111111), cp(0xFF111111, 0xFFFFFFFF), cp(0xFFFFFFFF, 0xFF111111),
        cp(0xFFEFEFEF, 0xFF2A2A2A), cp(0xFF111111, 0xFFFFFFFF), cp(0xFF5C5C5C, 0xFFB5B5B5), cp(0xFFE6E6E6, 0xFF2A2A2A))
    WidgetStyle.MINT -> WPalette(cp(0xFFCFE8DC, 0xFF2A4A3E), cp(0xFF2E6B57, 0xFF9FD8BF), cp(0xFFFFFFFF, 0xFF0E2A20),
        cp(0xFFB7DCCB, 0xFF36594C), cp(0xFF1D2925, 0xFFE7EEEA), cp(0xFF3F5A4F, 0xFFB9CEC4), cp(0xFFB7DCCB, 0xFF36594C))
    WidgetStyle.LAVENDER -> WPalette(cp(0xFFE4DCF5, 0xFF3A3356), cp(0xFF5A4A95, 0xFFC9BCF0), cp(0xFFFFFFFF, 0xFF231C3D),
        cp(0xFFD3C8EE, 0xFF463F66), cp(0xFF1D2925, 0xFFECE8F7), cp(0xFF4E4670, 0xFFC4BEDB), cp(0xFFD3C8EE, 0xFF463F66))
    WidgetStyle.PEACH -> WPalette(cp(0xFFFAD9CF, 0xFF4E3129), cp(0xFF9A4632, 0xFFF4B9A7), cp(0xFFFFFFFF, 0xFF3A1E16),
        cp(0xFFF3C6B8, 0xFF5E3C33), cp(0xFF2B1A15, 0xFFF6E6E1), cp(0xFF6E4A40, 0xFFD9BDB4), cp(0xFFF3C6B8, 0xFF5E3C33))
}

object WKeys {
    val style = stringPreferencesKey("style")
    val hidden = booleanPreferencesKey("hidden")
}

fun styleOf(name: String?): WidgetStyle = name?.let { runCatching { WidgetStyle.valueOf(it) }.getOrNull() } ?: WidgetStyle.MINT

/** Opens when a widget is placed (and from its long-press menu): pick a style. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }

        setContent {
            val s by app.settings.flow.collectAsState(null)
            var picked by remember { mutableStateOf(WidgetStyle.MINT) }
            KanakkuTheme(s?.theme ?: ThemeMode.SYSTEM) {
                Column(
                    Modifier.fillMaxSize().background(K.background).navigationBarsPadding().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    Text("Widget style", style = MaterialTheme.typography.headlineSmall)
                    Text("It follows your phone's light or dark mode. Change it later by long-pressing the widget.",
                        color = K.inkMuted, style = MaterialTheme.typography.bodyMedium)
                    WidgetStyle.entries.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { st ->
                                val (bg, disc) = swatch(st, K.dark)
                                Column(
                                    Modifier.weight(1f).height(120.dp).clip(RoundedCornerShape(24.dp)).background(bg)
                                        .border(if (picked == st) 3.dp else 0.dp, K.mintStrong, RoundedCornerShape(24.dp))
                                        .clickable { picked = st },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                                ) {
                                    Box(Modifier.size(48.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.Mic, null, tint = if (disc.luminance() > 0.5f) Color(0xFF111111) else Color.White)
                                    }
                                    Text(st.label, color = if (bg.luminance() > 0.5f) Color(0xFF1D2925) else Color.White,
                                        style = MaterialTheme.typography.titleSmall)
                                }
                            }
                        }
                    }
                    Button(modifier = Modifier.fillMaxWidth(), onClick = {
                        lifecycleScope.launch {
                            val glanceId = GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(id)
                            updateAppWidgetState(this@WidgetConfigActivity, glanceId) { it[WKeys.style] = picked.name }
                            Widgets.updateOne(this@WidgetConfigActivity, id)
                            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                            finish()
                        }
                    }) { Text("Add widget") }
                }
            }
        }
    }

    private fun swatch(st: WidgetStyle, dark: Boolean): Pair<Color, Color> = when (st) {
        WidgetStyle.MONO -> if (dark) Color(0xFF111111) to Color.White else Color.White to Color(0xFF111111)
        WidgetStyle.MINT -> if (dark) Color(0xFF2A4A3E) to Color(0xFF9FD8BF) else Color(0xFFCFE8DC) to Color(0xFF2E6B57)
        WidgetStyle.LAVENDER -> if (dark) Color(0xFF3A3356) to Color(0xFFC9BCF0) else Color(0xFFE4DCF5) to Color(0xFF5A4A95)
        WidgetStyle.PEACH -> if (dark) Color(0xFF4E3129) to Color(0xFFF4B9A7) else Color(0xFFFAD9CF) to Color(0xFF9A4632)
    }

    private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue
}
