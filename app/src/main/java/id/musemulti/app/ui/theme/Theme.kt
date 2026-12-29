package id.musemulti.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import id.musemulti.app.core.AvatarKey
import id.musemulti.app.core.Lang
import id.musemulti.app.ui.MuseStrings

/** Palette tokens mirroring design v1.2 (`design/skin.mjs`). */
data class MusePalette(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val sheet: Color,
    val sheetEdge: Color,
    val overlay: Color,
    val ink: Color,
    val ink2: Color,
    val sub: Color,
    val faint: Color,
    val line: Color,
    val line2: Color,
    val soft: Color,
    val soft2: Color,
    val tag: Color,
    val chip: Color,
    val chipFg: Color,
    val blue: Color,
    val blueDeep: Color,
    val blueSoft: Color,
    val amber: Color,
    val amberInk: Color,
    val amberRow: Color,
    val amberSoft: Color,
    val red: Color,
    val redDeep: Color,
    val redRow: Color,
    val redSoft: Color,
    val green: Color,
    val dash: Color,
    val selectRing: Color,
    val pinBadgeBg: Color,
    val pinBadgeFg: Color,
    val avatarGroup: Color,
    val navPill: Color,
    val navPillFg: Color,
    val toastBg: Color,
    val toastFg: Color,
    val toastAction: Color,
    val switchOn: Color,
    val switchOnKnob: Color,
    val switchOff: Color,
    val switchOffKnob: Color,
    val option: Color,
    val optionSel: Color,
    val optionSelEdge: Color,
    val updateGradStart: Color,
    val updateGradEnd: Color,
    val updateEdge: Color,
    val updateEyebrow: Color,
    val updateSub: Color,
)

private fun c(hex: Long) = Color(hex)

val LightPalette = MusePalette(
    dark = false,
    bg = c(0xFFFAFAF9), card = c(0xFFFFFFFF), sheet = c(0xFFFFFFFF), sheetEdge = c(0xECECE8), overlay = c(0x660A0A0B),
    ink = c(0xFF0A0A0B), ink2 = c(0xFF3A3A3E), sub = c(0xFF6E6E73), faint = c(0xFF9A9AA0),
    line = c(0xFFECECE8), line2 = c(0xFFE2E2DE), soft = c(0xFFF1F1ED), soft2 = c(0xFFF7F7F4), tag = c(0xFFF0F0EC),
    chip = c(0xFFF1F1ED), chipFg = c(0xFF3A3A3E),
    blue = c(0xFF2388FF), blueDeep = c(0xFF0B62D6), blueSoft = c(0xFFE9F3FF),
    amber = c(0xFFF5A524), amberInk = c(0xFF8A4B00), amberRow = c(0xFF9C5600), amberSoft = c(0xFFFFF1DC),
    red = c(0xFFD9484E), redDeep = c(0xFFB93A40), redRow = c(0xFFB4484C), redSoft = c(0xFFFDECEC),
    green = c(0xFF1E9E5A), dash = c(0xFFC7C7C3), selectRing = c(0xFFC9C9C5),
    pinBadgeBg = c(0xFF0A0A0B), pinBadgeFg = c(0xFFFFFFFF), avatarGroup = c(0xFFF1F1ED),
    navPill = c(0xFF0A0A0B), navPillFg = c(0xFFFFFFFF),
    toastBg = c(0xFF0A0A0B), toastFg = c(0xFFFFFFFF), toastAction = c(0xFF8CC0FF),
    switchOn = c(0xFF0A0A0B), switchOnKnob = c(0xFFFFFFFF), switchOff = c(0xFFE4E4E0), switchOffKnob = c(0xFFFFFFFF),
    option = c(0xFFF7F7F4), optionSel = c(0xFFFFFFFF), optionSelEdge = c(0xFFE2E2DE),
    updateGradStart = c(0xFF27272F), updateGradEnd = c(0xFF0B0B0D), updateEdge = c(0xFF27272F),
    updateEyebrow = c(0xFFA9C4FF), updateSub = c(0xFFB9B9C2),
)

val DarkPalette = MusePalette(
    dark = true,
    bg = c(0xFF0E0E12), card = c(0xFF1A1A20), sheet = c(0xFF1C1C23), sheetEdge = c(0xFF2C2C35), overlay = c(0x99000000),
    ink = c(0xFFF5F5F7), ink2 = c(0xFFD4D4D8), sub = c(0xFFA0A0A8), faint = c(0xFF77777F),
    line = c(0xFF26262E), line2 = c(0xFF34343E), soft = c(0xFF23232B), soft2 = c(0xFF1F1F26), tag = c(0xFF272730),
    chip = c(0xFF25252E), chipFg = c(0xFFD0D0D8),
    blue = c(0xFF3B93FF), blueDeep = c(0xFF8CC0FF), blueSoft = c(0xFF14273F),
    amber = c(0xFFF5A524), amberInk = c(0xFFFFC46B), amberRow = c(0xFFFFC46B), amberSoft = c(0xFF33240F),
    red = c(0xFFF06267), redDeep = c(0xFFFF8D91), redRow = c(0xFFFF8D91), redSoft = c(0xFF35191C),
    green = c(0xFF3CCB80), dash = c(0xFF4A4A56), selectRing = c(0xFF4E4E5A),
    pinBadgeBg = c(0xFFF5F5F7), pinBadgeFg = c(0xFF0E0E12), avatarGroup = c(0xFF25252E),
    navPill = c(0xFFF5F5F7), navPillFg = c(0xFF0E0E12),
    toastBg = c(0xFFF5F5F7), toastFg = c(0xFF0E0E12), toastAction = c(0xFF0B62D6),
    switchOn = c(0xFFF5F5F7), switchOnKnob = c(0xFF0E0E12), switchOff = c(0xFF2C2C36), switchOffKnob = c(0xFF8E8E98),
    option = c(0xFF22222A), optionSel = c(0xFF2C2C37), optionSelEdge = c(0xFF45454F),
    updateGradStart = c(0xFF2B2B3B), updateGradEnd = c(0xFF17171F), updateEdge = c(0xFF32323F),
    updateEyebrow = c(0xFF9DC0FF), updateSub = c(0xFFB9B9C6),
)

val LocalMusePalette = staticCompositionLocalOf { LightPalette }
val LocalStrings = staticCompositionLocalOf { MuseStrings(Lang.ID) }

val MuseFont = FontFamily.SansSerif // Figtree/Inter are not bundled; system sans is the closest match.

val MuseTypography = Typography(
    displaySmall = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Normal, fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = MuseFont, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp),
)

@Composable
fun MuseTheme(darkTheme: Boolean, strings: MuseStrings, content: @Composable () -> Unit) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = palette.ink, onPrimary = palette.bg, background = palette.bg, onBackground = palette.ink,
            surface = palette.card, onSurface = palette.ink, surfaceVariant = palette.soft, onSurfaceVariant = palette.ink2,
            outline = palette.line2, error = palette.red, onError = Color.White,
        )
    } else {
        lightColorScheme(
            primary = palette.ink, onPrimary = palette.bg, background = palette.bg, onBackground = palette.ink,
            surface = palette.card, onSurface = palette.ink, surfaceVariant = palette.soft, onSurfaceVariant = palette.ink2,
            outline = palette.line2, error = palette.red, onError = Color.White,
        )
    }
    val stringsState = remember(strings.lang) { strings }
    CompositionLocalProvider(LocalMusePalette provides palette, LocalStrings provides stringsState) {
        MaterialTheme(colorScheme = scheme, typography = MuseTypography, content = content)
    }
}

/** Avatar gradients shared by all avatars (same in light and dark). */
fun avatarGradient(key: AvatarKey): List<Color> = key.colors.map { Color(it) }

@Suppress("unused")
@Composable
private fun systemDark(): Boolean = isSystemInDarkTheme()
