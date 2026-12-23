package dev.btcad.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import dev.btcad.app.R
import dev.btcad.measure.SlotStatus

/** [c] moved toward white (dark [bg]) or black (light [bg]) until it has 3:1 against [bg] (WCAG 1.4.11). */
fun readable(c: Color, bg: Color): Color {
    val l = bg.luminance()
    val to = if (l < 0.3f) Color.White else Color.Black
    fun contrast(x: Color) = (maxOf(x.luminance(), l) + 0.05f) / (minOf(x.luminance(), l) + 0.05f)
    var t = 0f
    var x = c
    while (contrast(x) < 3f && t < 1f) { t += 0.1f; x = androidx.compose.ui.graphics.lerp(c, to, t) }
    return x
}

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
    /** Sunlight: thicker measurement lines and bigger labels, so they survive glare. */
    val strokeScale: Float = 1f,
    val labelScale: Float = 1f,
) {
    fun status(s: SlotStatus): Color = when (s) {
        SlotStatus.UNMEASURED -> unmeasured
        SlotStatus.OK -> ok
        SlotStatus.WARN -> warn
        SlotStatus.CONFLICT -> conflict
        SlotStatus.MEASURED -> ok
    }

    /** An item colour lifted toward white until it reads on a dark canvas (>= 3:1); light canvases keep it. */
    fun ink(c: Color): Color = if (background.luminance() >= 0.3f) c else readable(c, background)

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

// "Paper" is shown as Blueprint: white linework on blueprint blue; status colours are light so they read on it
val PaperPalette = CanvasPalette(
    background = Color(0xFF1B4F8C), defaultLine = Color(0xFFEAF2FF), unmeasured = Color(0xFFB9CCE6),
    active = Color(0xFFFFE066), ok = Color(0xFF8DF0A8), warn = Color(0xFFFFC266), conflict = Color(0xFFFF9C9C),
    computed = Color(0xFFD9C2FF), snap = Color(0xFFFFA866), labelHalo = Color(0xFF1B4F8C),
    minLineWidthPx = 1.5f, monochrome = false,
)
// direct sun: pure white, black drawing, darker status colours, thick lines, big labels
val SunPalette = PaperPalette.copy(
    background = Color.White, defaultLine = Color.Black, unmeasured = Color(0xFF2B2B2B),
    active = Color(0xFF0033A0), ok = Color(0xFF006B1F), warn = Color(0xFF8A4B00), conflict = Color(0xFF9B0000),
    computed = Color(0xFF4B1F8A), snap = Color(0xFFC23E00), labelHalo = Color.White,
    minLineWidthPx = 3f, monochrome = true, strokeScale = 1.6f, labelScale = 1.25f,
)
val NightPalette = CanvasPalette(
    background = Color(0xFF22262B), defaultLine = Color(0xFFE6E6E6), unmeasured = Color(0xFF9AA0A6),
    active = Color(0xFF8AB4F8), ok = Color(0xFF6DD58C), warn = Color(0xFFFFB74D), conflict = Color(0xFFF2B8B5),
    computed = Color(0xFFCFBCFF), snap = Color(0xFFFF9E5E), labelHalo = Color(0xFF22262B),
    minLineWidthPx = 1.5f, monochrome = false,
)

/** Status colours for light UI surfaces (sheet, dialogs, chips): Blueprint's light colours would vanish there. */
val LightSurfacePalette = CanvasPalette(
    background = Color(0xFFFBFBF8), defaultLine = Color(0xFF13233B), unmeasured = Color(0xFF5B6676),
    active = Color(0xFF1F5FAF), ok = Color(0xFF1B7F3B), warn = Color(0xFFB26A00), conflict = Color(0xFFB3261E),
    computed = Color(0xFF7A4FB3), snap = Color(0xFFE8590C), labelHalo = Color(0xFFFAFAF7),
    minLineWidthPx = 1.5f, monochrome = false,
)

/** Palette for app UI around the plan; the plan itself uses [palette]. */
fun PlanTheme.uiPalette() = if (this == PlanTheme.PAPER) LightSurfacePalette else palette()

fun PlanTheme.palette() = when (this) {
    PlanTheme.PAPER -> PaperPalette
    PlanTheme.SUN -> SunPalette
    PlanTheme.NIGHT -> NightPalette
}

val LocalPalette = staticCompositionLocalOf { PaperPalette }

// Direction A "Instrument" (docs/design-demos/direction-approved.md): the chrome frames the plan like an instrument
// panel. Light themes take B's drafting colours (paper, ink, survey blue); Night is graphite with a blue signal.
// Every surface role is set: Material's defaults are lavender. secondaryContainer is the "selected" ink.
private val LightScheme = lightColorScheme(
    primary = Color(0xFF1F5FAF), onPrimary = Color.White,
    secondaryContainer = Color(0xFF13233B), onSecondaryContainer = Color(0xFFFBFBF8),
    onSurface = Color(0xFF13233B), onSurfaceVariant = Color(0xFF4A5566), onBackground = Color(0xFF13233B),
    background = Color(0xFFFBFBF8), surface = Color(0xFFFBFBF8), surfaceVariant = Color(0xFFE4E7EC),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F6F4), surfaceContainer = Color(0xFFEEF0F2),
    surfaceContainerHigh = Color(0xFFE6E9ED), surfaceContainerHighest = Color(0xFFDFE3E8),
    outline = Color(0xFF5B6676), outlineVariant = Color(0xFFC9CED6),
    error = Color(0xFFB3261E),
)
private val DarkScheme = darkColorScheme(
    primary = Color(0xFF6EA8FE), onPrimary = Color(0xFF06152B),
    // a deep blue for "selected": graphite on graphite was too faint for chips in dialogs
    secondaryContainer = Color(0xFF1F3556), onSecondaryContainer = Color(0xFFD6E3FA),
    onSurface = Color(0xFFF2F3F4), onSurfaceVariant = Color(0xFF9AA0A6), onBackground = Color(0xFFF2F3F4),
    background = Color(0xFF141619), surface = Color(0xFF141619), surfaceVariant = Color(0xFF2A2E33),
    surfaceContainerLowest = Color(0xFF0E1012), surfaceContainerLow = Color(0xFF181A1E), surfaceContainer = Color(0xFF1E2125),
    surfaceContainerHigh = Color(0xFF24272B), surfaceContainerHighest = Color(0xFF2E3237),
    outline = Color(0xFF8B929C), outlineVariant = Color(0xFF3A3F45),
    error = Color(0xFFF2B8B5),
)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun font(res: Int, w: Int) = Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

/** Inter Tight for the UI, bundled so the look doesn't depend on the phone's system font (OFL, see assets/licenses). */
val SansFamily = FontFamily((400..700 step 100).map { font(R.font.inter_tight, it) })
/** JetBrains Mono for every number that is read off: readouts, deltas, lengths in lists (OFL). */
val MonoFamily = FontFamily((400..700 step 100).map { font(R.font.jetbrains_mono, it) })

private val AppTypography = Typography().run {
    fun TextStyle.sans() = copy(fontFamily = SansFamily)
    Typography(
        displayLarge.sans(), displayMedium.sans(), displaySmall.sans(), headlineLarge.sans(), headlineMedium.sans(), headlineSmall.sans(),
        titleLarge.sans().copy(fontWeight = FontWeight.SemiBold), titleMedium.sans().copy(fontWeight = FontWeight.SemiBold), titleSmall.sans(),
        bodyLarge.sans(), bodyMedium.sans(), bodySmall.sans(), labelLarge.sans(), labelMedium.sans(), labelSmall.sans(),
    )
}

@Composable
fun BtCadTheme(theme: PlanTheme, content: @Composable () -> Unit) {
    // dark status-bar icons on the light app bars; with phone night mode on they were white on white
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) androidx.compose.runtime.SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = theme != PlanTheme.NIGHT
            isAppearanceLightNavigationBars = theme != PlanTheme.NIGHT
        }
    }
    MaterialTheme(colorScheme = if (theme == PlanTheme.NIGHT) DarkScheme else LightScheme, typography = AppTypography) {
        androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides theme.uiPalette(), content = content)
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
