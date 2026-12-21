package com.jumergeconflict.omnipay.ui.components

import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import com.jumergeconflict.omnipay.R
import com.jumergeconflict.omnipay.navigation.UiController
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.pageColor
import com.jumergeconflict.omnipay.ui.theme.tr

/** The robot mascot. Decorative, so TalkBack skips it. */
@Composable
fun Mascot(size: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.omnipay_mascot), contentDescription = null, modifier = modifier.size(size).clip(MaterialShapes.Cookie9Sided.toShape()))
}

/** A filled card. Tone separates it from the page, so it has no shadow. */
@Composable
fun OmniCard(
    modifier: Modifier = Modifier,
    color: Color = cardColor,
    contentColor: Color = contentColorFor(color),
    shape: Shape = MaterialTheme.shapes.extraLarge,
    padding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) = Card(modifier, shape, CardDefaults.cardColors(color, contentColor)) { Column(Modifier.padding(padding), content = content) }

/** [shape] is one of Material's decorative shapes where a screen wants some character. */
@Composable
fun IconBadge(
    icon: ImageVector, modifier: Modifier = Modifier, container: Color = MaterialTheme.colorScheme.secondaryContainer, tint: Color = contentColorFor(container),
    size: Dp = 40.dp, shape: Shape = CircleShape,
) {
    Box(modifier.size(size).clip(shape).background(container), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** First letter of a name. */
@Composable
fun Avatar(name: String, size: Dp = 40.dp, shape: Shape = CircleShape, container: Color = MaterialTheme.colorScheme.tertiaryContainer) {
    Box(Modifier.size(size).clip(shape).background(container), contentAlignment = Alignment.Center) {
        // Keep a Bangla vowel sign attached to its consonant.
        val initial = name.take(if (name.length > 1 && name[1] in 'া'..'ৌ') 2 else 1)
        Text(initial, style = MaterialTheme.typography.titleMediumEmphasized, color = contentColorFor(container))
    }
}

private val HEIGHT = ButtonDefaults.MediumContainerHeight

/** The one main action of a screen: a medium button that squares off while pressed. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, icon: ImageVector? = null, touch: MutableInteractionSource = rememberTouch()) =
    Button(
        onClick, ButtonDefaults.shapesFor(HEIGHT), modifier.fillMaxWidth().heightIn(min = HEIGHT), enabled && !loading,
        contentPadding = ButtonDefaults.contentPaddingFor(HEIGHT, hasStartIcon = icon != null), interactionSource = touch,
    ) { ButtonContent(text, icon, loading) }

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, touch: MutableInteractionSource = rememberTouch()) =
    FilledTonalButton(
        onClick, ButtonDefaults.shapesFor(HEIGHT), modifier.fillMaxWidth().heightIn(min = HEIGHT), enabled,
        contentPadding = ButtonDefaults.contentPaddingFor(HEIGHT, hasStartIcon = icon != null), interactionSource = touch,
    ) { ButtonContent(text, icon, false) }

@Composable
fun PlainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    TextButton(onClick, ButtonDefaults.shapes(), modifier.heightIn(min = 48.dp), enabled, interactionSource = rememberTouch()) { Text(text, textAlign = TextAlign.Center) }

/** A round button with only an icon. [label] is what TalkBack says. */
@Composable
fun RoundButton(icon: ImageVector, label: String?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    IconButton(onClick, IconButtonDefaults.shapes(), modifier, enabled, interactionSource = rememberTouch()) { Icon(icon, label) }

/** The same on a tonal circle, for the ones that matter more. */
@Composable
fun TonalRoundButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    FilledTonalIconButton(onClick, IconButtonDefaults.shapes(), modifier.size(56.dp), interactionSource = rememberTouch(), content = content)

/** Shrinks one line of text to fit, from the size it would have had down to [least]. */
@Composable
fun fitting(least: TextUnit = 12.sp): TextAutoSize {
    val size = LocalTextStyle.current.fontSize
    return TextAutoSize.StepBased(minFontSize = least, maxFontSize = if (size.isSpecified && size > least) size else least * 1.5f)
}

/** One of several. A tick shows what is chosen, not only the colour. TalkBack hears a radio button, as only one can be on; put them in a [selectableGroup]. */
@Composable
fun PickChip(text: String, on: Boolean, onClick: () -> Unit) {
    val touch = rememberTouch()
    Box(Modifier.oneOf(text, on, onClick)) { FilterChip(on, onClick, { Text(text) }, FilterChipDefaults.shapes(), Modifier.bouncy(touch), leadingIcon = if (on) ({ Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null, interactionSource = touch) }
}

@Composable
private fun ButtonContent(text: String, icon: ImageVector?, loading: Boolean) {
    if (loading) return Loading(Modifier.size(32.dp), LocalContentColor.current)
    if (icon != null) { Icon(icon, null, Modifier.size(ButtonDefaults.iconSizeFor(HEIGHT))); Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(HEIGHT))) }
    Text(text, style = ButtonDefaults.textStyleFor(HEIGHT), textAlign = TextAlign.Center)
}

/** Yes and no side by side. The pressed one grows and its neighbour makes room. */
@Composable
fun YesNo(yes: String, onYes: () -> Unit, no: String, onNo: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false) {
    val yesTouch = rememberTouch()
    val noTouch = rememberTouch()
    ButtonGroup({ }, modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        customItem({ SecondaryButton(no, onNo, Modifier.weight(1f).animateWidth(noTouch), enabled && !loading, touch = noTouch) }) { }
        customItem({ PrimaryButton(yes, onYes, Modifier.weight(1f).animateWidth(yesTouch), enabled, loading, touch = yesTouch) }) { }
    }
}

/**
 * What an action just did, shown as well as spoken: with the voice off, or under TalkBack, the spoken line alone would be missed.
 * TalkBack reads it once when it appears.
 */
@Composable
fun DoneText(text: String?) {
    if (text != null) Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, MaterialTheme.shapes.large, MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Asks before something that can't be undone. [confirm] says what the button does ("Decline"), never just "OK". */
@Composable
fun AskFirst(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { PlainButton(confirm, { onDismiss(); onConfirm() }) },
    dismissButton = { PlainButton(tr("না", "No"), onDismiss) },
)

/** Never colour alone: the icon says it's a problem too. */
@Composable
fun ErrorText(text: String?) {
    if (text != null) Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Assertive }, MaterialTheme.shapes.large, MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Icon(Icons.Rounded.Error, null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * A screen with an app bar. [onBack] is null on tabs. [tall] gives the larger title that shrinks on scroll, for screens that are a list;
 * screens for doing one thing keep the small bar, so the keys and buttons get the room. The tall bar has a row for icons above the title,
 * so with neither a back button nor [actions] the large title goes in a single row instead. Without a [title] there is no bar.
 */
@Composable
fun OmniScaffold(title: String, onBack: (() -> Unit)? = null, tall: Boolean = false, subtitle: String? = null, actions: (@Composable RowScope.() -> Unit)? = null, content: @Composable (PaddingValues) -> Unit) {
    val iconRow = onBack != null || actions != null
    val titleStyle = MaterialTheme.typography.headlineMedium
    val scroll = if (tall && iconRow) TopAppBarDefaults.exitUntilCollapsedScrollBehavior() else TopAppBarDefaults.pinnedScrollBehavior()
    val colors = TopAppBarDefaults.topAppBarColors(containerColor = pageColor, scrolledContainerColor = pageColor)
    // At large text sizes a long Bangla title shrinks to fit, instead of being cut off.
    val heading: @Composable () -> Unit = { Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = fitting()) }
    val back: @Composable () -> Unit = { if (onBack != null) RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, tr("পেছনে যান", "Back"), onBack) }
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = pageColor,
        topBar = {
            if (title.isEmpty()) Unit
            else if (tall && iconRow) MediumFlexibleTopAppBar(heading, subtitle = subtitle?.let { { Text(it) } }, navigationIcon = back, actions = actions ?: {}, colors = colors, scrollBehavior = scroll)
            else if (tall) {
                val height = with(LocalDensity.current) { titleStyle.lineHeight.toDp() } + 16.dp // the bar doesn't grow with large text by itself
                TopAppBar({ ProvideTextStyle(titleStyle) { heading() } }, expandedHeight = maxOf(TopAppBarDefaults.TopAppBarExpandedHeight, height), colors = colors, scrollBehavior = scroll)
            } else TopAppBar(heading, navigationIcon = back, actions = actions ?: {}, colors = colors, scrollBehavior = scroll)
        },
        content = content,
    )
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.omnipay_empty_state), contentDescription = null, modifier = Modifier.size(128.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Publishes what read_screen_aloud should say for this screen. */
@Composable
fun ScreenSummary(ui: UiController, text: String) {
    LaunchedEffect(text) { ui.screenSummary.value = text }
}

@Composable
fun LabelValue(label: String, value: String, big: Boolean = false, spoken: String? = null) {
    val words = Modifier.fillMaxWidth().padding(vertical = 6.dp).let { m ->
        if (spoken != null) m.clearAndSetSemantics { contentDescription = "$label: $spoken" } else m.semantics(mergeDescendants = true) {}
    }
    Row(words, Arrangement.spacedBy(16.dp), Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = if (big) MaterialTheme.typography.titleLargeEmphasized else MaterialTheme.typography.titleSmall, textAlign = TextAlign.End, modifier = Modifier.weight(1.6f))
    }
}
