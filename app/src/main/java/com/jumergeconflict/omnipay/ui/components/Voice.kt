package com.jumergeconflict.omnipay.ui.components

import com.jumergeconflict.omnipay.AppContainer
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.pm.PackageManager
import android.content.Context
import android.Manifest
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.tr

@Composable
fun MicButton(onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 80.dp, listening: Boolean = false, level: Float = 0f) {
    val halo by animateFloatAsState(if (listening) 1.1f + level * 0.35f else 1f, tween(120), label = "halo")
    val color = MaterialTheme.colorScheme.primary
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).scale(halo).background(color.copy(alpha = 0.25f), CircleShape))
        Surface(onClick = onClick, shape = CircleShape, color = color, contentColor = MaterialTheme.colorScheme.onPrimary, shadowElevation = 4.dp, modifier = Modifier.size(size)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    if (listening) tr("শোনা বন্ধ করুন", "Stop listening") else tr("মাইক চালু করে কথা বলুন", "Turn on the mic and speak"),
                    Modifier.size(size * 0.48f),
                )
            }
        }
    }
}

/** Scrolling bars driven by the recogniser's live volume. */
@Composable
fun Waveform(level: Float, modifier: Modifier = Modifier, bars: Int = 28) {
    val history = remember { mutableStateListOf<Float>().apply { repeat(bars) { add(0f) } } }
    LaunchedEffect(level) { history.removeAt(0); history.add(level) }
    val idle by rememberInfiniteTransition(label = "idle").animateFloat(0.06f, 0.14f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "idle")
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val slot = size.width / bars
        history.forEachIndexed { i, v ->
            val h = size.height * (idle + v * 0.85f).coerceAtMost(1f)
            drawRoundRect(color.copy(alpha = 0.35f + 0.65f * i / bars), Offset(slot * i + slot * 0.25f, (size.height - h) / 2), Size(slot * 0.5f, h), CornerRadius(slot / 4))
        }
    }
}

/** User: green, right. Assistant: white, left. */
@Composable
fun ChatBubble(text: String, fromUser: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            color = if (fromUser) MaterialTheme.colorScheme.primary else cardColor,
            contentColor = if (fromUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(24.dp, 24.dp, if (fromUser) 6.dp else 24.dp, if (fromUser) 24.dp else 6.dp),
            shadowElevation = 1.dp,
            modifier = Modifier.widthIn(max = maxWidth * 0.85f),
        ) { Text(text, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
    }
}

fun micAllowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Returns a function that runs its argument once the mic may be used, after explaining why it is needed. */
@Composable
fun rememberMicAccess(c: AppContainer, onDenied: () -> Unit = {}): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    var explain by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) waiting?.invoke() else onDenied()
        waiting = null
    }
    val reason = tr(
        "আপনার কথা শুনে কাজ করার জন্য OmniPay-র মাইক ব্যবহারের পারমিশন লাগবে। শুধু আপনি মাইক চালু করলেই শোনা হবে।",
        "OmniPay needs the microphone to hear your commands. It only listens when you turn the mic on.",
    )
    if (explain) {
        LaunchedEffect(Unit) { c.say(reason) }
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text(tr("মাইকের পারমিশন", "Microphone permission")) },
            text = { Text(reason) },
            confirmButton = { TextButton({ explain = false; permission.launch(Manifest.permission.RECORD_AUDIO) }) { Text(tr("ঠিক আছে", "Continue")) } },
            dismissButton = { TextButton({ explain = false; onDenied() }) { Text(tr("লিখব", "I'll type")) } },
        )
    }
    return { action -> if (micAllowed(context)) action() else { waiting = action; explain = true } }
}
