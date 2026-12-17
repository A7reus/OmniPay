package com.jumergeconflict.omnipay.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.jumergeconflict.omnipay.R

val HindSiliguri = FontFamily(
    Font(R.font.hind_siliguri_regular, FontWeight.Normal),
    Font(R.font.hind_siliguri_medium, FontWeight.Medium),
    Font(R.font.hind_siliguri_semibold, FontWeight.SemiBold),
    Font(R.font.hind_siliguri_bold, FontWeight.Bold),
)

val AnekBangla = FontFamily(
    Font(R.font.anek_bangla_semibold, FontWeight.SemiBold),
    Font(R.font.anek_bangla_bold, FontWeight.Bold),
    Font(R.font.anek_bangla_extrabold, FontWeight.ExtraBold),
)

/** Only for the "OmniPay" wordmark. */
val WordmarkStyle = TextStyle(
    fontFamily = FontFamily(Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold)),
    fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp,
)

private fun heading(weight: FontWeight, size: Int, line: Int) =
    TextStyle(fontFamily = AnekBangla, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private fun body(weight: FontWeight, size: Int, line: Int) =
    TextStyle(fontFamily = HindSiliguri, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

// Line heights are generous so Bangla vowel signs and conjuncts never clip.
// The emphasized styles are for what matters most on a screen: the amount, the chosen item, the main action.
val OmniTypography = Typography(
    displayLarge = heading(FontWeight.Bold, 57, 72),
    displayMedium = heading(FontWeight.Bold, 45, 58),
    displaySmall = heading(FontWeight.Bold, 36, 48),
    headlineLarge = heading(FontWeight.SemiBold, 32, 44),
    headlineMedium = heading(FontWeight.SemiBold, 28, 38),
    headlineSmall = heading(FontWeight.SemiBold, 24, 34),
    titleLarge = heading(FontWeight.SemiBold, 22, 32),
    titleMedium = heading(FontWeight.SemiBold, 18, 26),
    titleSmall = heading(FontWeight.SemiBold, 16, 24),
    bodyLarge = body(FontWeight.Normal, 17, 27),
    bodyMedium = body(FontWeight.Normal, 15, 24),
    bodySmall = body(FontWeight.Normal, 13, 20),
    labelLarge = heading(FontWeight.SemiBold, 16, 24),
    labelMedium = body(FontWeight.Medium, 13, 20),
    labelSmall = body(FontWeight.Medium, 12, 18),
    displayLargeEmphasized = heading(FontWeight.ExtraBold, 57, 72),
    displayMediumEmphasized = heading(FontWeight.ExtraBold, 45, 58),
    displaySmallEmphasized = heading(FontWeight.ExtraBold, 36, 48),
    headlineLargeEmphasized = heading(FontWeight.ExtraBold, 32, 44),
    headlineMediumEmphasized = heading(FontWeight.ExtraBold, 28, 38),
    headlineSmallEmphasized = heading(FontWeight.ExtraBold, 24, 34),
    titleLargeEmphasized = heading(FontWeight.Bold, 22, 32),
    titleMediumEmphasized = heading(FontWeight.Bold, 18, 26),
    titleSmallEmphasized = heading(FontWeight.Bold, 16, 24),
    bodyLargeEmphasized = body(FontWeight.Medium, 17, 27),
    bodyMediumEmphasized = body(FontWeight.Medium, 15, 24),
    bodySmallEmphasized = body(FontWeight.Medium, 13, 20),
    labelLargeEmphasized = heading(FontWeight.Bold, 16, 24),
    labelMediumEmphasized = body(FontWeight.SemiBold, 13, 20),
    labelSmallEmphasized = body(FontWeight.SemiBold, 12, 18),
)
