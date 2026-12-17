package com.jumergeconflict.omnipay.ui.components

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat
import com.jumergeconflict.omnipay.util.Lang
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

/** A date chosen from a calendar, or said. Nothing is typed into the field itself. [latest] is the last day that can be picked. */
@Composable
fun DateField(label: String, value: LocalDate?, latest: LocalDate, onPick: (LocalDate) -> Unit, onMic: () -> Unit, enabled: Boolean = true) {
    val lang = LocalLang.current
    var open by remember { mutableStateOf(false) }
    val shown = value?.let { BanglaFormat.date(it, lang) }
    val none = tr("বেছে নেওয়া হয়নি", "Not chosen")
    val action = tr("ক্যালেন্ডার খুলুন", "Open the calendar")
    Box {
        OutlinedTextField(
            shown.orEmpty(), {}, Modifier.fillMaxWidth().clearAndSetSemantics { }, readOnly = true, enabled = enabled, singleLine = true, shape = MaterialTheme.shapes.medium,
            label = { Text(label) }, leadingIcon = { Icon(Icons.Rounded.CalendarMonth, null) },
        )
        // Covers the field, so a tap anywhere opens the calendar and TalkBack finds one button instead of a text box that can't be typed in.
        Box(
            Modifier.matchParentSize().padding(end = 56.dp).clickable(enabled, onClickLabel = action, role = Role.Button) { open = true }
                .semantics { contentDescription = label; stateDescription = shown ?: none },
        )
        IconButton(onMic, Modifier.align(Alignment.CenterEnd).padding(end = 4.dp, top = 8.dp), enabled = enabled) { Icon(Icons.Rounded.Mic, tr("$label মুখে বলুন", "Say your ${label.lowercase()}")) }
    }
    if (open) Calendar(label, value, latest, { open = false }) { open = false; onPick(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Calendar(label: String, value: LocalDate?, latest: LocalDate, onClose: () -> Unit, onPick: (LocalDate) -> Unit) {
    val lang = LocalLang.current
    val chosen = value?.takeIf { it <= latest }
    val state = remember {
        DatePickerState(
            lang.locale, chosen?.millis(), (chosen ?: LocalDate.of(2000, 1, 1)).withDayOfMonth(1).millis(), 1900..latest.year,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= latest.millis()
                override fun isSelectableYear(year: Int) = year <= latest.year
            },
        )
    }
    DatePickerDialog(
        onClose,
        confirmButton = { TextButton({ state.selectedDateMillis?.let { onPick(it.day()) } }, enabled = state.selectedDateMillis != null) { Text(tr("ঠিক আছে", "OK")) } },
        dismissButton = { TextButton(onClose) { Text(tr("বাতিল", "Cancel")) } },
    ) {
        InAppLanguage { // inside, because a dialog starts again with the phone's language
            val picked = state.selectedDateMillis?.let { BanglaFormat.date(it.day(), lang) }
            DatePicker(state, title = { Text(label + tr(": আগে মাস-বছরে চেপে বছর বাছুন", ": tap the month to choose the year first"), Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
                headline = { Text(picked ?: label, Modifier.padding(start = 24.dp, end = 12.dp, bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) })
        }
    }
}

private val Lang.locale get() = if (this == Lang.BN) Locale.Builder().setLanguage("bn").setRegion("BD").build() else Locale.ENGLISH
private fun Long.day() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
private fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** Material's calendar follows the phone's language. The app has its own setting, and that should win. */
@Composable
private fun InAppLanguage(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lang = LocalLang.current
    val config = LocalConfiguration.current
    val local = remember(context, lang, config) { Configuration(config).apply { setLocale(lang.locale) } }
    val wrapped: Context = remember(context, local) { ContextThemeWrapper(context, 0).apply { applyOverrideConfiguration(local) } }
    CompositionLocalProvider(LocalContext provides wrapped, LocalConfiguration provides local, LocalResources provides wrapped.resources, content = content)
}
