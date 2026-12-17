package com.jumergeconflict.omnipay.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.security.PinRules
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

/** Large keys for amounts and PINs. [point] adds the decimal point. */
@Composable
fun Keypad(value: String, onChange: (String) -> Unit, point: Boolean = true, enabled: Boolean = true) {
    val lang = LocalLang.current
    val delete = tr("মুছুন", "Delete")
    val dot = tr("দশমিক", "Decimal point")
    Column(Modifier.widthIn(max = 360.dp), Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", if (point) ".0<" else " 0<").forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    if (key == ' ') { Spacer(Modifier.weight(1f)); return@forEach }
                    val label = when (key) { '<' -> delete; '.' -> dot; else -> BanglaFormat.digits("$key", lang) }
                    Surface(
                        onClick = { onChange(if (key == '<') value.dropLast(1) else value + key) }, enabled = enabled,
                        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                    ) {
                        Column(Modifier.clearAndSetSemantics { contentDescription = label }, Arrangement.Center, Alignment.CenterHorizontally) {
                            if (key == '<') Icon(Icons.AutoMirrored.Rounded.Backspace, null) else Text(if (key == '.') "." else label, style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
            }
        }
    }
}

/** The OmniPay PIN. Shows how many digits are in, never which. [onFull] runs by itself after the last digit, so there is no button to find. */
@Composable
fun PinPad(pin: String, onChange: (String) -> Unit, onFull: (String) -> Unit, enabled: Boolean = true) {
    val count = BanglaFormat.digits(tr("${PinRules.LENGTH} সংখ্যার মধ্যে ${pin.length}টা দেওয়া হয়েছে", "${pin.length} of ${PinRules.LENGTH} digits entered"), LocalLang.current)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp), Alignment.CenterHorizontally) {
        Row(Modifier.padding(8.dp).clearAndSetSemantics { contentDescription = count; liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(16.dp)) {
            repeat(PinRules.LENGTH) { i ->
                Box(Modifier.size(20.dp).clip(CircleShape).background(if (i < pin.length) MaterialTheme.colorScheme.primary else Color.Transparent).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
        Keypad(pin, { next ->
            if (next.length <= PinRules.LENGTH) onChange(next)
            if (next.length == PinRules.LENGTH && pin.length < PinRules.LENGTH) onFull(next)
        }, point = false, enabled = enabled)
    }
}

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
