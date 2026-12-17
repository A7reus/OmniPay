package com.jumergeconflict.omnipay.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.security.PinRules
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

/** Large keys for amounts and PINs, round until pressed. [point] adds the decimal point. [keyColor] must stand out from what is behind it. */
@Composable
fun Keypad(value: String, onChange: (String) -> Unit, point: Boolean = true, enabled: Boolean = true, keyColor: Color = cardColor) {
    val lang = LocalLang.current
    val delete = tr("মুছুন", "Delete")
    val dot = tr("দশমিক", "Decimal point")
    Column(Modifier.widthIn(max = 360.dp), Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", if (point) ".0<" else " 0<").forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    if (key == ' ') { Spacer(Modifier.weight(1f)); return@forEach }
                    val label = when (key) { '<' -> delete; '.' -> dot; else -> BanglaFormat.digits("$key", lang) }
                    val number = key != '<'
                    Button(
                        { onChange(if (number) value + key else value.dropLast(1)) }, ButtonDefaults.shapes(CircleShape, MaterialTheme.shapes.large),
                        Modifier.weight(1f).fillMaxHeight().heightIn(min = 64.dp), enabled, contentPadding = PaddingValues(8.dp),
                        colors = ButtonDefaults.buttonColors(if (number) keyColor else MaterialTheme.colorScheme.tertiaryContainer, if (number) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onTertiaryContainer),
                    ) {
                        Box(Modifier.clearAndSetSemantics { contentDescription = label }) {
                            if (number) Text(if (key == '.') "." else label, style = MaterialTheme.typography.headlineSmallEmphasized) else Icon(Icons.AutoMirrored.Rounded.Backspace, null)
                        }
                    }
                }
            }
        }
    }
}

/** The OmniPay PIN. Shows how many digits are in, never which. [onFull] runs by itself after the last digit, so there is no button to find. */
@Composable
fun PinPad(pin: String, onChange: (String) -> Unit, onFull: (String) -> Unit, enabled: Boolean = true, keyColor: Color = cardColor) {
    val count = BanglaFormat.digits(tr("${PinRules.LENGTH} সংখ্যার মধ্যে ${pin.length}টা দেওয়া হয়েছে", "${pin.length} of ${PinRules.LENGTH} digits entered"), LocalLang.current)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp), Alignment.CenterHorizontally) {
        Row(Modifier.padding(8.dp).clearAndSetSemantics { contentDescription = count; liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(16.dp)) {
            repeat(PinRules.LENGTH) { i -> PinDot(i, i < pin.length) }
        }
        Keypad(pin, { next ->
            if (next.length <= PinRules.LENGTH) onChange(next)
            if (next.length == PinRules.LENGTH && pin.length < PinRules.LENGTH) onFull(next)
        }, point = false, enabled = enabled, keyColor = keyColor)
    }
}

/** A ring that a small shape springs into. The shape depends only on the place, so it gives nothing away about the digit. */
@Composable
private fun PinDot(place: Int, filled: Boolean) {
    val size by animateFloatAsState(if (filled) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "dot")
    Box(Modifier.size(28.dp).border(2.dp, if (filled) Color.Transparent else MaterialTheme.colorScheme.outline, CircleShape)) {
        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = size; scaleY = size }.background(MaterialTheme.colorScheme.primary, DOTS[place % DOTS.size].toShape()))
    }
}

private val DOTS = listOf(MaterialShapes.Cookie4Sided, MaterialShapes.Sunny, MaterialShapes.Clover4Leaf, MaterialShapes.Cookie9Sided, MaterialShapes.Pentagon)

/** [top] above, [bottom] fixed to the lower edge, so keys don't move under the finger when a message appears. Scrolls when both don't fit. */
@Composable
fun TopAndBottom(modifier: Modifier = Modifier, top: @Composable ColumnScope.() -> Unit, bottom: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth().heightIn(min = maxHeight).padding(24.dp), Arrangement.SpaceBetween) {
            Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally, top)
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally, bottom)
        }
    }
}
