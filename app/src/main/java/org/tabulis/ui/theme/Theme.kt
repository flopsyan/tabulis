package org.tabulis.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.tabulis.data.Palette
import org.tabulis.data.ServerColors

/** BookStack's web look (resources/sass): fixed greys plus the server's own colours. */
@Immutable
data class BsColors(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val text: Color,
    val heading: Color,
    val muted: Color,
    val border: Color,
    val hover: Color,
    val input: Color,
    val inputBorder: Color,
    val primary: Color,
    val onPrimary: Color,
    val link: Color,
    val shelf: Color,
    val book: Color,
    val chapter: Color,
    val page: Color,
    val draft: Color,
    val positive: Color,
    val negative: Color,
    val warning: Color,
) {
    fun entity(type: String): Color = when (type) {
        "bookshelf", "shelf" -> shelf
        "book" -> book
        "chapter" -> chapter
        "draft" -> draft
        else -> page
    }

    companion object {
        fun from(server: ServerColors, dark: Boolean): BsColors {
            val p: Palette = if (dark) server.dark else server.light
            val primary = Color(p.primary)
            return BsColors(
                dark = dark,
                bg = if (dark) Color(0xFF111111) else Color(0xFFF2F2F2),
                card = if (dark) Color(0xFF222222) else Color.White,
                text = if (dark) Color(0xFFAAAAAA) else Color(0xFF444444),
                heading = if (dark) Color(0xFFBBBBBB) else Color(0xFF222222),
                muted = if (dark) Color(0xFF888888) else Color(0xFF575757),
                border = if (dark) Color(0xFF555555) else Color(0xFFDDDDDD),
                hover = if (dark) Color(0xFF2D2D2D) else Color(0xFFF2F2F2),
                input = if (dark) Color(0xFF333333) else Color.White,
                inputBorder = if (dark) Color(0xFF111111) else Color(0xFFD4D4D4),
                primary = primary,
                // BookStack writes white on the header whatever the admin picks; a pale colour gets dark text here.
                onPrimary = if (primary.luminance() > 0.55f) Color(0xFF222222) else Color.White,
                link = Color(p.link),
                shelf = Color(p.shelf),
                book = Color(p.book),
                chapter = Color(p.chapter),
                page = Color(p.page),
                draft = Color(p.draft),
                positive = if (dark) Color(0xFF4AA850) else Color(0xFF0F7D15),
                negative = if (dark) Color(0xFFE85C5B) else Color(0xFFAB0F0E),
                warning = if (dark) Color(0xFFDE8A5A) else Color(0xFFCF4D03),
            )
        }
    }
}

val LocalBs = staticCompositionLocalOf { BsColors.from(ServerColors(), false) }

@Composable
fun isDark(theme: String): Boolean = when (theme) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun TabulisTheme(server: ServerColors, dark: Boolean, content: @Composable () -> Unit) {
    val bs = BsColors.from(server, dark)
    val scheme = if (dark) {
        darkColorScheme(
            primary = bs.primary, onPrimary = bs.onPrimary, background = bs.bg, onBackground = bs.text, surface = bs.card, onSurface = bs.text,
            onSurfaceVariant = bs.muted, surfaceVariant = bs.hover, surfaceContainer = bs.card, surfaceContainerHigh = bs.card,
            surfaceContainerHighest = bs.hover, surfaceContainerLow = bs.bg, outline = bs.border, outlineVariant = bs.border, error = bs.negative,
            secondaryContainer = bs.hover, onSecondaryContainer = bs.text, surfaceTint = bs.card,
        )
    } else {
        lightColorScheme(
            primary = bs.primary, onPrimary = bs.onPrimary, background = bs.bg, onBackground = bs.text, surface = bs.card, onSurface = bs.text,
            onSurfaceVariant = bs.muted, surfaceVariant = bs.hover, surfaceContainer = bs.card, surfaceContainerHigh = bs.card,
            surfaceContainerHighest = bs.hover, surfaceContainerLow = bs.bg, outline = bs.border, outlineVariant = bs.border, error = bs.negative,
            secondaryContainer = bs.hover, onSecondaryContainer = bs.text, surfaceTint = bs.card,
        )
    }
    // BookStack's text: normal tracking, line height 1.6. Direction from the text itself: wiki
    // content in an RTL interface (and the other way round) keeps its own direction.
    val body = TextStyle(fontSize = 15.sp, lineHeight = 1.5.em, letterSpacing = 0.sp, textDirection = TextDirection.Content)
    val typography = Typography(bodyLarge = body, bodyMedium = body.copy(fontSize = 14.sp), labelLarge = TextStyle(fontSize = 14.sp, letterSpacing = 0.sp))
    CompositionLocalProvider(LocalBs provides bs) {
        MaterialTheme(colorScheme = scheme, typography = typography) {
            CompositionLocalProvider(LocalTextStyle provides body, content = content)
        }
    }
}
