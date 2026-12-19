package com.jumergeconflict.omnipay.ui.components

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.security.error
import com.jumergeconflict.omnipay.ui.theme.cardColor

/** One row of a group. It gets the corners for its place in the group. */
typealias GroupRow = @Composable (ListItemShapes) -> Unit

/** Rows that belong together: each has its own surface, close to its neighbours, with round corners only on the outside. */
@Composable
fun ListGroup(rows: List<GroupRow>, modifier: Modifier = Modifier, title: String? = null) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (title != null) Text(
            title, Modifier.padding(start = 16.dp, bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary,
        )
        rows.forEachIndexed { i, row -> row(ListItemDefaults.segmentedShapes(i, rows.size)) }
    }
}

@Composable
fun ListRow(
    shapes: ListItemShapes,
    text: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    color: Color = cardColor,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    onClickLabel: String? = null,
    touch: MutableInteractionSource = rememberTouch(),
    onClick: (() -> Unit)? = null,
) {
    val colors = ListItemDefaults.segmentedColors(containerColor = color, contentColor = textColor)
    val below: @Composable (() -> Unit)? = supporting?.let { { Text(it) } }
    val content: @Composable () -> Unit = { Text(text, style = MaterialTheme.typography.titleSmall) }
    if (onClick == null) SegmentedListItem(shapes, modifier.semantics(mergeDescendants = true) { }, leadingContent = leading, trailingContent = trailing, supportingContent = below, verticalAlignment = Alignment.CenterVertically, colors = colors, content = content)
    else SegmentedListItem(
        onClick, shapes, modifier.semantics { if (onClickLabel != null) onClick(onClickLabel, null) },
        leadingContent = leading, trailingContent = trailing, supportingContent = below, verticalAlignment = Alignment.CenterVertically, colors = colors, interactionSource = touch, content = content,
    )
}

/** A row that does something, with an icon to find it by. */
@Composable
fun ActionRow(shapes: ListItemShapes, icon: ImageVector, text: String, supporting: String? = null, danger: Boolean = false, onClick: () -> Unit) = ListRow(
    shapes, text, supporting = supporting, onClick = onClick, textColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    leading = { IconBadge(icon, container = if (danger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer) },
)

/** The whole row is the switch, so there is a big target and TalkBack reads it once. */
@Composable
fun Toggle(shapes: ListItemShapes, title: String, subtitle: String?, on: Boolean, icon: ImageVector? = null, touch: MutableInteractionSource = rememberTouch(), onChange: (Boolean) -> Unit) = ListRow(
    shapes, title, Modifier.semantics { role = Role.Switch; toggleableState = ToggleableState(on) }, supporting = subtitle, onClick = { onChange(!on) },
    leading = icon?.let { { IconBadge(it) } }, trailing = { Switch(on, onCheckedChange = null, interactionSource = touch) }, touch = touch,
)

/** A row that holds another control under its title. */
@Composable
fun ControlRow(shapes: ListItemShapes, title: String, control: @Composable () -> Unit) = SegmentedListItem(
    shapes, colors = ListItemDefaults.segmentedColors(containerColor = cardColor), supportingContent = { Box(Modifier.padding(top = 8.dp, bottom = 4.dp)) { control() } },
) { Text(title, style = MaterialTheme.typography.titleSmall) }

/** One out of a few: a connected button group. More than three don't fit side by side in Bangla at large text, so they stack. */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    if (options.size > 3) return Column(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            Box(Modifier.fillMaxWidth().oneOf(label, value == selected) { onSelect(value) }) {
                ToggleButton(value == selected, { onSelect(value) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), interactionSource = rememberTouch()) { Text(label, textAlign = TextAlign.Center) }
            }
        }
    }
    Row(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, (value, label) ->
            Box(Modifier.weight(1f).oneOf(label, value == selected) { onSelect(value) }) { ToggleButton(
                value == selected, { onSelect(value) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                interactionSource = rememberTouch(),
            ) { Text(label, textAlign = TextAlign.Center) } }
        }
    }
}

/** TalkBack hears one choice out of several: a role set on a button itself lands on a node of its own that TalkBack never reaches. */
fun Modifier.oneOf(label: String, on: Boolean, onClick: () -> Unit) = clearAndSetSemantics {
    role = Role.RadioButton; selected = on; contentDescription = label; onClick { onClick(); true }
}
