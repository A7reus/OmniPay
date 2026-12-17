package com.jumergeconflict.omnipay.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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

/** White in light mode. In dark mode, a step lighter than the background so cards still lift off it. */
val cardColor: Color
    @Composable get() = MaterialTheme.colorScheme.run { if (surface.luminance() > 0.5f) surfaceContainerLowest else surfaceContainerHigh }

@Composable
fun OmniPayTheme(settings: AppSettings = AppSettings(), dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalLang provides settings.language,
        LocalDensity provides Density(density.density, density.fontScale * if (settings.accessibilityMode) 1.2f else 1f),
    ) {
        MaterialTheme(
            colorScheme = colorsFor(dark, settings.effectiveContrast),
            typography = OmniTypography,
            shapes = Shapes(small = RoundedCornerShape(16.dp), medium = RoundedCornerShape(24.dp), large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(32.dp)),
            content = content,
        )
    }
}
