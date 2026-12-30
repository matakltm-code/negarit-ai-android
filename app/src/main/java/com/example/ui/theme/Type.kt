package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val RedHatTextFamily = FontFamily(
    Font(R.font.red_hat_text, FontWeight.Normal),
    Font(R.font.red_hat_text, FontWeight.SemiBold),
    Font(R.font.red_hat_text, FontWeight.Bold)
)

val RadioCanadaBigFamily = FontFamily(
    Font(R.font.radio_canada_big, FontWeight.Normal),
    Font(R.font.radio_canada_big, FontWeight.Medium),
    Font(R.font.radio_canada_big, FontWeight.SemiBold)
)

val SourceCodeProFamily = FontFamily(
    Font(R.font.source_code_pro, FontWeight.Normal),
    Font(R.font.source_code_pro, FontWeight.Medium)
)

val NotoSansEthiopicFamily = FontFamily(
    Font(R.font.noto_sans_ethiopic, FontWeight.Normal),
    Font(R.font.noto_sans_ethiopic, FontWeight.SemiBold),
    Font(R.font.noto_sans_ethiopic, FontWeight.Bold)
)

/** Returns Noto Sans Ethiopic when text contains Ge'ez Unicode characters, else the requested family. */
fun bilingualFontFamily(text: String, latinFamily: FontFamily = RadioCanadaBigFamily): FontFamily {
    val hasEthiopic = text.any { ch -> ch in '\u1200'..'\u137F' || ch in '\u1380'..'\u139F' || ch in '\u2D80'..'\u2DDF' }
    return if (hasEthiopic) NotoSansEthiopicFamily else latinFamily
}

/** Ensures Ethiopic glyphs have enough line height so vowel marks never clip inside compact chips or cards. */
fun TextStyle.forBilingualText(text: String, latinFamily: FontFamily = fontFamily ?: RadioCanadaBigFamily): TextStyle {
    val hasEthiopic = text.any { ch -> ch in '\u1200'..'\u137F' || ch in '\u1380'..'\u139F' || ch in '\u2D80'..'\u2DDF' }
    val minEthiopicLineHeight = (fontSize.value + 7f).sp
    return if (hasEthiopic) {
        copy(
            fontFamily = NotoSansEthiopicFamily,
            lineHeight = if (lineHeight.value < minEthiopicLineHeight.value) minEthiopicLineHeight else lineHeight
        )
    } else {
        copy(fontFamily = latinFamily)
    }
}

val MonoSmallStyle = TextStyle(
    fontFamily = SourceCodeProFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum"
)

val NegaritTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = RedHatTextFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = RedHatTextFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        letterSpacing = 0.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = RedHatTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = RedHatTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = RadioCanadaBigFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = RadioCanadaBigFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.15.sp
    ),
    bodySmall = TextStyle(
        fontFamily = RadioCanadaBigFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.2.sp
    ),
    labelLarge = TextStyle(
        fontFamily = RedHatTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = RedHatTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontFamily = RedHatTextFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.3.sp
    )
)
