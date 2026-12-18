package com.jumergeconflict.omnipay.ui.components

import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.graphics.shapes.Morph
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.tr

/** The floating mic that is on almost every screen: Material's standard 56 dp size, which doesn't crowd the content. [expanded] adds the words. */
@Composable
fun MicFab(onClick: () -> Unit, modifier: Modifier = Modifier, expanded: Boolean = false, listening: Boolean = false, typing: Boolean = false) {
    // With the voice assistant off, the same button opens the assistant for typing.
    val label = when {
        listening -> tr("শোনা বন্ধ করুন", "Stop listening")
        typing -> tr("সহকারীকে লিখে জিজ্ঞেস করুন", "Ask the assistant by typing")
        else -> tr("মাইক চালু করে কথা বলুন", "Turn on the mic and speak")
    }
    val touch = rememberTouch()
    SmallExtendedFloatingActionButton(
        { Text(if (typing) tr("জিজ্ঞেস করুন", "Ask") else tr("কথা বলুন", "Speak")) },
        { Icon(if (listening) Icons.Rounded.Stop else if (typing) Icons.Rounded.Keyboard else MicIcon, null, Modifier.size(24.dp)) },
        onClick, modifier.bouncy(touch, 0.92f).semantics { contentDescription = label }, expanded = expanded, interactionSource = touch,
        containerColor = if (listening) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
    )
}

/** The assistant's mic. While it listens, the circle turns into a turning cookie that swells with the voice. */
@Composable
fun BigMic(onClick: () -> Unit, listening: Boolean, level: Float, modifier: Modifier = Modifier) {
    val touch = rememberTouch()
    val still = LocalReducedMotion.current
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val progress by animateFloatAsState(if (listening) 1f else 0f, spring, label = "shape")
    val swell by animateFloatAsState(if (still) 1f else if (listening) 1.12f + level * 0.3f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "swell")
    val turn = if (listening && !still) rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(12_000, easing = LinearEasing)), label = "turn").value else 0f
    val color by animateColorAsState(if (listening) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "color")
    val shape = MorphShape(morph, progress.coerceIn(0f, 1f))
    Box(modifier.size(104.dp).bouncy(touch, 0.9f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(MIC).graphicsLayer { rotationZ = turn; scaleX = swell; scaleY = swell }.clip(shape).background(color.copy(alpha = 0.3f)))
        Box(Modifier.size(MIC).graphicsLayer { rotationZ = turn }.clip(shape).background(color))
        Surface(onClick = onClick, shape = CircleShape, color = Color.Transparent, contentColor = if (listening) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(MIC), interactionSource = touch) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    if (listening) Icons.Rounded.Stop else MicIcon,
                    if (listening) tr("শোনা বন্ধ করুন", "Stop listening") else tr("মাইক চালু করে কথা বলুন", "Turn on the mic and speak"),
                    Modifier.size(28.dp),
                )
            }
        }
    }
}

private val MIC = 80.dp

/** Part of the way from one of Material's shapes to another. */
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress) // in a 1 × 1 square
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}

/** Scrolling bars driven by the recogniser's live volume. */
@Composable
fun Waveform(level: Float, modifier: Modifier = Modifier, bars: Int = 28) {
    val history = remember { mutableStateListOf<Float>().apply { repeat(bars) { add(0f) } } }
    LaunchedEffect(level) { history.removeAt(0); history.add(level) }
    // The bars follow the voice, which shows that the app hears something, so they stay. Only the idle breathing stops.
    val idle = if (LocalReducedMotion.current) 0.1f else rememberInfiniteTransition(label = "idle").animateFloat(0.06f, 0.14f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "idle").value
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val slot = size.width / bars
        history.forEachIndexed { i, v ->
            val h = size.height * (idle + v * 0.85f).coerceAtMost(1f)
            drawRoundRect(color.copy(alpha = 0.35f + 0.65f * i / bars), Offset(slot * i + slot * 0.25f, (size.height - h) / 2), Size(slot * 0.5f, h), CornerRadius(slot / 4))
        }
    }
}

/** User: green, right. Assistant: light, left. */
@Composable
fun ChatBubble(text: String, fromUser: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        val round = MaterialTheme.shapes.largeIncreased
        val tail = MaterialTheme.shapes.extraSmall.topStart
        Surface(
            color = if (fromUser) MaterialTheme.colorScheme.primary else cardColor,
            shape = if (fromUser) round.copy(bottomEnd = tail) else round.copy(bottomStart = tail),
            modifier = Modifier.widthIn(max = maxWidth * 0.85f),
        ) { Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
    }
}

fun micAllowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

internal fun talkBackOn(context: Context) = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

/** Gets permission for the mic, then runs an action. Both ways say why it is needed first. */
class MicAccess(
    /** After a tap: explains in a dialog. */
    val touch: (() -> Unit) -> Unit,
    /** After the volume key, or by itself: explains out loud, because whoever uses it may not see the screen. A refusal is only questioned when they asked. */
    val spoken: (asked: Boolean, () -> Unit) -> Unit,
)

@Composable
fun rememberMicAccess(c: AppContainer, onDenied: () -> Unit = {}): MicAccess {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    var explain by remember { mutableStateOf(false) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) waiting?.invoke() else { refused = true; onDenied() }
        waiting = null
    }
    val reason = tr(
        "আপনার কথা শুনে কাজ করার জন্য OmniPay-র মাইক ব্যবহারের পারমিশন লাগবে। শুধু আপনি মাইক চালু করলেই শোনা হবে।",
        "OmniPay needs the microphone to hear your commands. It only listens when you turn the mic on.",
    )
    val where = tr(
        "OmniPay-র মাইক ব্যবহারের পারমিশন লাগবে। এখন ফোন অনুমতি চাইবে। স্ক্রিনের ঠিক মাঝখানের একটু নিচে চাপ দিলেই অনুমতি দেওয়া হবে।",
        "OmniPay needs permission to use the microphone. Your phone will ask now. Tap just below the middle of the screen to allow it.",
    )
    if (explain) {
        LaunchedEffect(Unit) { c.say(reason) }
        AlertDialog(
            onDismissRequest = { explain = false },
            icon = { Icon(MicIcon, null) },
            title = { Text(tr("মাইকের পারমিশন", "Microphone permission")) },
            text = { Text(reason) },
            confirmButton = { PlainButton(tr("ঠিক আছে", "Continue"), { explain = false; permission.launch(Manifest.permission.RECORD_AUDIO) }) },
            dismissButton = { PlainButton(tr("লিখব", "I'll type"), { explain = false; onDenied() }) },
        )
    }
    return MicAccess(
        touch = { action -> if (micAllowed(context)) action() else { waiting = action; explain = true } },
        spoken = { asked, action ->
            if (micAllowed(context)) action()
            else if (waiting == null && (asked || !refused)) {
                waiting = action
                val ask = { permission.launch(Manifest.permission.RECORD_AUDIO) }
                if (talkBackOn(context)) ask() else c.say(where) { if (waiting != null) ask() }
            }
        },
    )
}
