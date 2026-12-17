package com.jumergeconflict.omnipay.ui.theme

import com.jumergeconflict.omnipay.data.repo.ColorVision
import androidx.compose.runtime.remember
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ColorScheme
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.FiniteAnimationSpec
import android.animation.ValueAnimator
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

/** Dynamic colour is deliberately not supported: the brand scheme always wins, unless someone can't tell its colours apart. */
fun colorsFor(dark: Boolean, contrast: Contrast, vision: ColorVision = ColorVision.STANDARD): ColorScheme {
    if (vision != ColorVision.STANDARD) return read(COLOR_VISION_SCHEMES.getValue("${vision.name} ${if (dark) "dark" else "light"} ${contrast.name}"), dark)
    return when (contrast) {
        Contrast.STANDARD -> if (dark) DarkColors else LightColors
        Contrast.MEDIUM -> if (dark) DarkMediumContrastColors else LightMediumContrastColors
        Contrast.HIGH -> if (dark) DarkHighContrastColors else LightHighContrastColors
    }
}

private fun read(hex: String, dark: Boolean): ColorScheme {
    val c = ROLES.withIndex().associate { (i, role) -> role to Color(0xFF000000 or hex.substring(i * 6, i * 6 + 6).toLong(16)) }
    operator fun Map<String, Color>.invoke(role: String) = getValue(role)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = c("primary"), onPrimary = c("onPrimary"), primaryContainer = c("primaryContainer"), onPrimaryContainer = c("onPrimaryContainer"), inversePrimary = c("inversePrimary"),
        secondary = c("secondary"), onSecondary = c("onSecondary"), secondaryContainer = c("secondaryContainer"), onSecondaryContainer = c("onSecondaryContainer"),
        tertiary = c("tertiary"), onTertiary = c("onTertiary"), tertiaryContainer = c("tertiaryContainer"), onTertiaryContainer = c("onTertiaryContainer"),
        error = c("error"), onError = c("onError"), errorContainer = c("errorContainer"), onErrorContainer = c("onErrorContainer"),
        background = c("background"), onBackground = c("onBackground"), surface = c("surface"), onSurface = c("onSurface"), surfaceTint = c("primary"),
        surfaceVariant = c("surfaceVariant"), onSurfaceVariant = c("onSurfaceVariant"), inverseSurface = c("inverseSurface"), inverseOnSurface = c("inverseOnSurface"),
        outline = c("outline"), outlineVariant = c("outlineVariant"), surfaceDim = c("surfaceDim"), surfaceBright = c("surfaceBright"),
        surfaceContainerLowest = c("surfaceContainerLowest"), surfaceContainerLow = c("surfaceContainerLow"), surfaceContainer = c("surfaceContainer"),
        surfaceContainerHigh = c("surfaceContainerHigh"), surfaceContainerHighest = c("surfaceContainerHighest"),
    )
}

/** True when someone asked for less movement, here or in the phone's own settings. */
val LocalReducedMotion = compositionLocalOf { false }

/** Nothing moves, grows or bounces. Colours and fading still take a moment, so changes don't flash. */
private object StillMotion : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = tween(150)
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = tween(100)
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = tween(200)
}

/** The page. Cards and list rows sit on it in [cardColor], told apart by tone instead of a shadow. */
val pageColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainer
val cardColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceBright

/** Material 3 Expressive with OmniPay's colours and fonts. Shapes are Material's own scale. See docs/design.md. */
@Composable
fun OmniPayTheme(settings: AppSettings = AppSettings(), dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val still = settings.reducedMotion || !ValueAnimator.areAnimatorsEnabled()
    val colors = remember(dark, settings.effectiveContrast, settings.colorVision) { colorsFor(dark, settings.effectiveContrast, settings.colorVision) }
    CompositionLocalProvider(
        LocalLang provides settings.language,
        LocalReducedMotion provides still,
        LocalDensity provides Density(density.density, density.fontScale * if (settings.accessibilityMode) 1.2f else 1f),
    ) {
        MaterialExpressiveTheme(colors, if (still) StillMotion else MotionScheme.expressive(), typography = OmniTypography, content = content)
    }
}
