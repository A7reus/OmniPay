package com.jumergeconflict.omnipay

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.ui.screens.auth.heardVision
import com.jumergeconflict.omnipay.ui.theme.colorsFor
import kotlin.math.cbrt
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Looks at each colour scheme the way the person it was made for does, with the model of Machado and others (2009). */
class ColorVisionTest {
    private val each = ColorVision.entries.minus(ColorVision.STANDARD).flatMap { v -> listOf(false, true).flatMap { d -> Contrast.entries.map { Triple(v, d, it) } } }

    @Test fun `what matters looks different to the person it is for`() = each.forEach { (vision, dark, contrast) ->
        val own = apart(colorsFor(dark, contrast, vision), vision)
        val usual = apart(colorsFor(dark, contrast), vision)
        assertTrue("$vision dark=$dark $contrast: $own", own >= 14)
        assertTrue("$vision dark=$dark $contrast: $own, but the usual colours give $usual", own > usual)
    }

    @Test fun `a filled part stands out from the rest of a slider`() = each.forEach { (vision, dark, contrast) ->
        val c = colorsFor(dark, contrast, vision)
        listOf(c.secondaryContainer, c.primaryContainer).forEach { assertTrue("$vision dark=$dark $contrast: ${distance(c.primary, it, vision)}", distance(c.primary, it, vision) >= 13) }
    }

    @Test fun `text can be read on every colour`() = each.forEach { (vision, dark, contrast) ->
        val c = colorsFor(dark, contrast, vision)
        listOf(
            c.primary to c.onPrimary, c.primaryContainer to c.onPrimaryContainer, c.secondary to c.onSecondary, c.secondaryContainer to c.onSecondaryContainer,
            c.tertiary to c.onTertiary, c.tertiaryContainer to c.onTertiaryContainer, c.error to c.onError, c.errorContainer to c.onErrorContainer,
            c.surface to c.onSurface, c.surfaceContainerHighest to c.onSurfaceVariant, c.surfaceBright to c.primary, c.surfaceBright to c.error,
        ).forEachIndexed { i, (a, b) -> assertTrue("$vision dark=$dark $contrast pair $i: ${ratio(a, b)}", ratio(a, b) >= 4.5) }
    }

    @Test fun `the colours someone can't see are understood`() {
        mapOf(
            "লাল দেখতে অসুবিধা হয়" to ColorVision.PROTAN, "লাল আর সবুজ একই রকম লাগে" to ColorVision.DEUTAN, "নীল" to ColorVision.TRITAN, "আমি কোনো রং দেখি না" to ColorVision.NONE, "সব রং চিনি" to ColorVision.STANDARD,
            "red" to ColorVision.PROTAN, "i mix up red and green" to ColorVision.DEUTAN, "blue and yellow" to ColorVision.TRITAN, "no colours at all" to ColorVision.NONE, "i see all colours" to ColorVision.STANDARD,
            "deuteranopia" to ColorVision.DEUTAN, "i have protanopia" to ColorVision.PROTAN, "tritanopia" to ColorVision.TRITAN, "achromatopsia" to ColorVision.NONE, "ডিউটেরানোপিয়া" to ColorVision.DEUTAN,
            "coloured" to null, "পরের ধাপ" to null, "next" to null,
        ).forEach { (said, meant) -> assertEquals(said, meant, heardVision(said)) }
    }

    /** The smallest distance between the main, warning and danger colours, for small things like icons and for large areas. */
    private fun apart(c: ColorScheme, vision: ColorVision) =
        listOf(listOf(c.primary, c.tertiary, c.error), listOf(c.primaryContainer, c.tertiaryContainer, c.errorContainer)).minOf { (a, b, d) -> minOf(distance(a, b, vision), distance(a, d, vision), distance(b, d, vision)) }

    private fun distance(a: Color, b: Color, vision: ColorVision) = sqrt(lab(seen(a, vision)).zip(lab(seen(b, vision))) { p, q -> (p - q) * (p - q) }.sum())
    private fun ratio(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05) / (minOf(a.luminance(), b.luminance()) + 0.05)

    private fun seen(c: Color, vision: ColorVision): List<Double> {
        val rgb = c.convert(ColorSpaces.LinearSrgb).let { listOf(it.red.toDouble(), it.green.toDouble(), it.blue.toDouble()) }
        val m = when (vision) {
            ColorVision.STANDARD -> return rgb
            ColorVision.NONE -> return List(3) { 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2] }
            ColorVision.PROTAN -> listOf(0.152286, 1.052583, -0.204868, 0.114503, 0.786281, 0.099216, -0.003882, -0.048116, 1.051998)
            ColorVision.DEUTAN -> listOf(0.367322, 0.860646, -0.227968, 0.280085, 0.672501, 0.047413, -0.011820, 0.042940, 0.968881)
            ColorVision.TRITAN -> listOf(1.255528, -0.076749, -0.178779, -0.078411, 0.930809, 0.147602, 0.004733, 0.691367, 0.303900)
        }
        return m.chunked(3).map { row -> row.zip(rgb) { x, y -> x * y }.sum().coerceIn(0.0, 1.0) }
    }

    private fun lab(v: List<Double>): List<Double> {
        fun f(t: Double) = if (t > 0.008856) cbrt(t) else 7.787 * t + 16.0 / 116
        val x = f((0.4124 * v[0] + 0.3576 * v[1] + 0.1805 * v[2]) / 0.95047)
        val y = f(0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2])
        val z = f((0.0193 * v[0] + 0.1192 * v[1] + 0.9505 * v[2]) / 1.08883)
        return listOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }
}
