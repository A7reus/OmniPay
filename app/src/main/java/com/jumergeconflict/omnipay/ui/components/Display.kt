package com.jumergeconflict.omnipay.ui.components

import androidx.compose.material3.ListItemShapes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Accessibility
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.data.repo.AppSettings
import com.jumergeconflict.omnipay.data.repo.ColorVision
import com.jumergeconflict.omnipay.data.repo.Contrast
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.colorsFor
import com.jumergeconflict.omnipay.ui.theme.tr

internal val ACCESSIBILITY = "বড় লেখা, হাই কনট্রাস্ট, স্ক্রিন পড়ে শোনানো, আর মাইক নিজে থেকেই চালু হয়" to "Larger text, high contrast, spoken screen guidance, and automatic mic opening"

/** What makes the app easier to see and use. The same in sign-up and in Settings. */
@Composable
fun ComfortSettings(s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    ListGroup(listOfNotNull(
        { shapes -> Toggle(shapes, tr("অ্যাক্সেসিবিলিটি মোড", "Accessibility mode"), ACCESSIBILITY.let { tr(it.first, it.second) }, s.accessibilityMode, Icons.Rounded.Accessibility) { on -> update { it.copy(accessibilityMode = on) } } },
        { shapes -> Toggle(shapes, tr("হাই কনট্রাস্ট", "High contrast"), null, s.contrast != Contrast.STANDARD, Icons.Rounded.InvertColors) { on -> update { it.copy(contrast = if (on) Contrast.HIGH else Contrast.STANDARD) } } },
        if (s.contrast == Contrast.STANDARD) null else { shapes ->
            ControlRow(shapes, tr("কতটা কনট্রাস্ট", "How much contrast")) { Choice(listOf(Contrast.MEDIUM to tr("মাঝারি", "Medium"), Contrast.HIGH to tr("বেশি", "High")), s.contrast) { v -> update { it.copy(contrast = v) } } }
        },
        { shapes -> Toggle(shapes, tr("কম নড়াচড়া", "Reduced motion"), tr("কিছু লাফায় না। স্ক্রিন সরে না গিয়ে আস্তে মিলিয়ে বদলায়।", "Nothing bounces, and screens fade instead of sliding."), s.reducedMotion, Icons.Rounded.Animation) { on -> update { it.copy(reducedMotion = on) } } },
    ), title = tr("দেখা ও অ্যাক্সেসিবিলিটি", "Display and accessibility"))
    ListGroup(ColorVision.entries.map<_, GroupRow> { v -> { shapes -> VisionRow(shapes, v, v == s.colorVision, s) { update { it.copy(colorVision = v) } } } }, title = tr("রং চেনার সুবিধা", "Colour vision"))
}

/** Shows the colours it would use for money in, warnings and danger, so it can be picked by eye. */
@Composable
private fun VisionRow(shapes: ListItemShapes, vision: ColorVision, on: Boolean, s: AppSettings, onPick: () -> Unit) {
    val lang = LocalLang.current
    val dark = isSystemInDarkTheme()
    val colors = remember(vision, dark, s.effectiveContrast) { colorsFor(dark, s.effectiveContrast, vision) }
    ListRow(
        shapes, lang.pick(vision.bn, vision.en), Modifier.semantics { role = Role.RadioButton; selected = on }, supporting = lang.pick(vision.hintBn, vision.hintEn),
        leading = {
            Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                listOf(colors.primary to CircleShape, colors.tertiary to MaterialShapes.Cookie4Sided.toShape(), colors.error to MaterialShapes.Sunny.toShape())
                    .forEach { (color, shape) -> Box(Modifier.size(24.dp).background(color, shape).border(1.dp, MaterialTheme.colorScheme.surfaceBright, shape)) }
            }
        },
        trailing = { RadioButton(on, onClick = null) }, onClick = onPick,
    )
}
