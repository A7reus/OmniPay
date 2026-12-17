package com.jumergeconflict.omnipay.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.jumergeconflict.omnipay.data.repo.AppSettings
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.util.Lang

val LocalLang = compositionLocalOf { Lang.BN }

/** UI copy in the current language: tr("হোম", "Home"). */
@Composable
fun tr(bn: String, en: String): String = LocalLang.current.pick(bn, en)

/** Dynamic colour is deliberately not supported: the brand scheme always wins. */
fun colorsFor(dark: Boolean, contrast: Contrast) = when (contrast) {
    Contrast.STANDARD -> if (dark) DarkColors else LightColors
    Contrast.MEDIUM -> if (dark) DarkMediumContrastColors else LightMediumContrastColors
    Contrast.HIGH -> if (dark) DarkHighContrastColors else LightHighContrastColors
}

/** The page. Cards and list rows sit on it in [cardColor], told apart by tone instead of a shadow. */
val pageColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer
val cardColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceBright

/** Material 3 Expressive with OmniPay's colours and fonts. Shapes are Material's own scale. See docs/design.md. */
@Composable
fun OmniPayTheme(settings: AppSettings = AppSettings(), dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalLang provides settings.language,
        LocalDensity provides Density(density.density, density.fontScale * if (settings.accessibilityMode) 1.2f else 1f),
    ) {
        MaterialExpressiveTheme(colorsFor(dark, settings.effectiveContrast), MotionScheme.expressive(), typography = OmniTypography, content = content)
    }
}
