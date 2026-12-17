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
val OmniTypography = Typography(
    displayLarge = heading(FontWeight.ExtraBold, 52, 68),
    displayMedium = heading(FontWeight.ExtraBold, 44, 58),
    displaySmall = heading(FontWeight.ExtraBold, 38, 50),
    headlineLarge = heading(FontWeight.Bold, 32, 44),
    headlineMedium = heading(FontWeight.Bold, 28, 38),
    headlineSmall = heading(FontWeight.Bold, 24, 34),
    titleLarge = heading(FontWeight.Bold, 22, 32),
    titleMedium = heading(FontWeight.SemiBold, 18, 26),
    titleSmall = heading(FontWeight.SemiBold, 16, 24),
    bodyLarge = body(FontWeight.Normal, 17, 27),
    bodyMedium = body(FontWeight.Normal, 15, 24),
    bodySmall = body(FontWeight.Medium, 13, 20),
    labelLarge = heading(FontWeight.SemiBold, 17, 24),
    labelMedium = body(FontWeight.SemiBold, 13, 20),
    labelSmall = body(FontWeight.SemiBold, 12, 18),
)
