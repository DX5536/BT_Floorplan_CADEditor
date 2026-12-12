package dev.btcad.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import dev.btcad.measure.SlotStatus

/** DESIGN.md §2: Paper (indoor), Sun (high contrast outdoor), Night (dark). All values provisional (L0). */
enum class PlanTheme { PAPER, SUN, NIGHT }

@Immutable
data class CanvasPalette(
    val background: Color,
    val defaultLine: Color,
    val unmeasured: Color,
    val active: Color,
    val ok: Color,
    val warn: Color,
    val conflict: Color,
    val computed: Color,
    val snap: Color,
    val labelHalo: Color,
    val minLineWidthPx: Float,
    val monochrome: Boolean,
) {
    fun status(s: SlotStatus): Color = when (s) {
        SlotStatus.UNMEASURED -> unmeasured
        SlotStatus.OK -> ok
        SlotStatus.WARN -> warn
        SlotStatus.CONFLICT -> conflict
        SlotStatus.MEASURED -> ok
    }

    /** Layer colour (AutoCAD Color Index) adapted to the canvas background. */
    fun layerColor(aci: Int): Color {
        if (monochrome) return defaultLine
        val c = if (aci == 7 || aci <= 0 || aci > 255) defaultLine else Aci.color(aci)
        val dark = background.luminance() < 0.3f
        return when {
            !dark && c.luminance() > 0.6f -> c.copy(red = c.red * 0.55f, green = c.green * 0.55f, blue = c.blue * 0.55f)
            dark && c.luminance() < 0.08f -> Color(0xFFB0B4BA)
            else -> c
        }
    }
}

val PaperPalette = CanvasPalette(
    background = Color(0xFFFAFAF7), defaultLine = Color(0xFF1A1A1A), unmeasured = Color(0xFF6B7280),
    active = Color(0xFF1F5FAF), ok = Color(0xFF1B7F3B), warn = Color(0xFFB26A00), conflict = Color(0xFFB3261E),
    computed = Color(0xFF7A4FB3), snap = Color(0xFFE8590C), labelHalo = Color(0xFFFAFAF7),
    minLineWidthPx = 1.5f, monochrome = false,
)
val SunPalette = PaperPalette.copy(background = Color.White, defaultLine = Color.Black, labelHalo = Color.White, minLineWidthPx = 3f, monochrome = true)
val NightPalette = CanvasPalette(
    background = Color(0xFF101214), defaultLine = Color(0xFFE6E6E6), unmeasured = Color(0xFF9AA0A6),
    active = Color(0xFF8AB4F8), ok = Color(0xFF6DD58C), warn = Color(0xFFFFB74D), conflict = Color(0xFFF2B8B5),
    computed = Color(0xFFCFBCFF), snap = Color(0xFFFF9E5E), labelHalo = Color(0xFF101214),
    minLineWidthPx = 1.5f, monochrome = false,
)

fun PlanTheme.palette() = when (this) {
    PlanTheme.PAPER -> PaperPalette
    PlanTheme.SUN -> SunPalette
    PlanTheme.NIGHT -> NightPalette
}

val LocalPalette = staticCompositionLocalOf { PaperPalette }

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1F5FAF), onPrimary = Color.White,
    surface = Color(0xFFFAFAF7), surfaceContainer = Color(0xFFEEF0F2), outline = Color(0xFF6B7280),
    error = Color(0xFFB3261E),
)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFF8AB4F8), onPrimary = Color(0xFF0B1A2E),
    surface = Color(0xFF101214), surfaceContainer = Color(0xFF1B1E22), outline = Color(0xFF8B929C),
    error = Color(0xFFF2B8B5),
)

@Composable
fun BtCadTheme(theme: PlanTheme, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (theme == PlanTheme.NIGHT) DarkScheme else LightScheme) {
        androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides theme.palette(), content = content)
    }
}

/** Approximate AutoCAD Color Index → RGB. 1-9 exact; 10-249 by hue/shade rule; 250-255 greys. */
object Aci {
    private val base = intArrayOf(
        0x000000, 0xFF0000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0x0000FF, 0xFF00FF, 0xFFFFFF, 0x808080, 0xC0C0C0,
    )

    fun color(i: Int): Color {
        val rgb = when (i) {
            in 1..9 -> base[i]
            in 250..255 -> (0x33 + (i - 250) * 0x2E).coerceAtMost(0xFF).let { (it shl 16) or (it shl 8) or it }
            in 10..249 -> {
                val hue = ((i / 10) - 1) * 15f
                val shade = i % 10
                val value = floatArrayOf(1f, 1f, 0.8f, 0.8f, 0.6f, 0.6f, 0.5f, 0.5f, 0.3f, 0.3f)[shade]
                val sat = if (shade % 2 == 0) 1f else 0.5f
                android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)) and 0xFFFFFF
            }
            else -> 0xFFFFFF
        }
        return Color(0xFF000000 or rgb.toLong())
    }
}
