package com.jumergeconflict.omnipay.ui.screens.home

import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import androidx.compose.ui.unit.em
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import com.jumergeconflict.omnipay.ui.components.rememberTouch
import com.jumergeconflict.omnipay.ui.components.bouncy
import com.jumergeconflict.omnipay.ui.components.SpringRow
import com.jumergeconflict.omnipay.ui.components.TonalRoundButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.RequestQuote
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Redeem
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.Avatar
import com.jumergeconflict.omnipay.ui.components.BalanceCard
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.cardColor
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

@Composable
fun HomeScreen(c: AppContainer, open: (Screen) -> Unit) {
    val lang = LocalLang.current
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val notices by c.notices.notices.collectAsStateWithLifecycle(emptyList())
    val more by c.ui.moreExpanded.collectAsStateWithLifecycle()
    val stale by c.account.stale.collectAsStateWithLifecycle()
    val unread = notices.count { !it.read }
    val asking by c.asks.waiting.collectAsStateWithLifecycle(emptyList())
    val due by c.everyday.due.collectAsStateWithLifecycle(emptyList())

    ScreenSummary(
        c.ui,
        tr(
            "আপনি হোম স্ক্রিনে আছেন। ব্যালান্স ${BanglaFormat.money(account?.balance ?: 0, lang)}। এখান থেকে টাকা পাঠাতে, রিচার্জ করতে, AI এজেন্ট দেখতে বা QR স্ক্যান করতে পারেন।",
            "You're on the home screen. Your balance is ${BanglaFormat.money(account?.balance ?: 0, lang)}. You can send money, recharge, see AI agents or scan a QR code.",
        ) + asking.joinToString("") { " " + c.tools.describeAsk(it) } + due.joinToString("") { " " + c.tools.everyday.describe(it) },
    )

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 112.dp),
        Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val me = rememberTouch()
            Row(
                Modifier.weight(1f).bouncy(me, 0.97f).clip(MaterialTheme.shapes.extraLarge)
                    .clickable(me, LocalIndication.current, onClickLabel = tr("অ্যাকাউন্ট খুলুন", "open your account"), role = Role.Button) { open(Screen.ACCOUNT) },
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Avatar(account?.name(lang) ?: "O", 56.dp, MaterialShapes.Cookie9Sided.toShape())
                Column {
                    Text(account?.name(lang).orEmpty(), style = MaterialTheme.typography.titleLargeEmphasized)
                    Text(BanglaFormat.digits(account?.phone.orEmpty(), lang), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val bell = if (unread > 0) tr("নোটিফিকেশন, ${BanglaFormat.toBangla("$unread")}টা নতুন", "Notifications, $unread new") else tr("নোটিফিকেশন", "Notifications")
            // The badge sits on the rim. On the bell itself it hides half of it, and the bell looks off-centre.
            Box {
                TonalRoundButton({ open(Screen.NOTIFICATIONS) }, Modifier.semantics { contentDescription = bell }) { Icon(Icons.Rounded.Notifications, null, Modifier.size(28.dp)) }
                if (unread > 0) Badge(Modifier.align(Alignment.TopEnd).clearAndSetSemantics { }) { Text(BanglaFormat.digits("$unread", lang), style = MaterialTheme.typography.labelSmall.copy(lineHeight = 1.em)) }
            }
        }

        BalanceCard(account?.balance, ui = c.ui, note = if (stale) tr("সার্ভারে পৌঁছানো যাচ্ছে না। এটা শেষ জানা ব্যালান্স।", "Can't reach the server. This is the last known balance.") else null)

        // Someone is waiting for an answer: shown before anything else, and said in the screen's summary.
        if (asking.isNotEmpty()) {
            val touch = rememberTouch()
            val first = asking.first()
            Surface(
                { open(Screen.REQUEST_MONEY) }, Modifier.fillMaxWidth().bouncy(touch, 0.97f), shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.secondaryContainer, interactionSource = touch,
            ) {
                Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.RequestQuote, container = MaterialTheme.colorScheme.secondary)
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (asking.size == 1) tr("${BanglaFormat.digits(first.nameBn, lang)} ${BanglaFormat.money(first.amount, lang)} চেয়েছেন", "${first.nameEn} asked for ${BanglaFormat.money(first.amount, lang)}")
                            else tr("${BanglaFormat.toBangla("${asking.size}")}টা টাকার অনুরোধ", "${asking.size} money requests"),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                        )
                        Text(tr("দেখতে চাপুন", "Tap to see"), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // A repeating payment is due: it never pays by itself, so the owner is asked here and by voice.
        if (due.isNotEmpty()) {
            val touch = rememberTouch()
            val first = due.first()
            Surface(
                { open(Screen.SCHEDULES) }, Modifier.fillMaxWidth().bouncy(touch, 0.97f), shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.tertiaryContainer, interactionSource = touch,
            ) {
                Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    IconBadge(Icons.Rounded.EventRepeat, container = MaterialTheme.colorScheme.tertiary)
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (due.size == 1) tr("${BanglaFormat.ke(BanglaFormat.digits(first.nameBn, lang))} ${BanglaFormat.money(first.amount, lang)} দেওয়ার দিন", "Time to pay ${first.nameEn} ${BanglaFormat.money(first.amount, lang)}")
                            else tr("${BanglaFormat.toBangla("${due.size}")}টা নিয়মিত পেমেন্ট বাকি", "${due.size} repeating payments due"),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                        )
                        Text(tr("দেখতে চাপুন", "Tap to see"), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        // One group: the pieces sit close together and only the outer corners are fully round.
        val scheme = MaterialTheme.colorScheme
        val big = MaterialTheme.shapes.extraLarge
        val small = MaterialTheme.shapes.small
        Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
            TileRow(
                { Tile(tr("টাকা পাঠান", "Send money"), Icons.AutoMirrored.Rounded.Send, it, small.copy(topStart = big.topStart), MaterialShapes.Sunny, scheme.primary, scheme.primaryContainer) { open(Screen.SEND_MONEY) } },
                { Tile(tr("টাকা চান", "Request money"), Icons.Rounded.RequestQuote, it, small.copy(topEnd = big.topEnd), MaterialShapes.Cookie6Sided, badge = scheme.secondaryContainer) { open(Screen.REQUEST_MONEY) } },
            )
            TileRow(
                { Tile(tr("AI এজেন্ট", "AI agent"), Icons.Rounded.SmartToy, it, small, MaterialShapes.Clover4Leaf, badge = scheme.tertiaryContainer) { open(Screen.AI_AGENT) } },
                { Tile(tr("বিল পেমেন্ট", "Bill payment"), Icons.AutoMirrored.Rounded.ReceiptLong, it, small, MaterialShapes.Cookie12Sided, badge = scheme.secondaryContainer) { open(Screen.BILL_PAYMENT) } },
            )
            val spring = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
            val still = LocalReducedMotion.current // with reduced motion the tiles only fade in, nothing grows
            AnimatedVisibility(more, enter = if (still) fadeIn() else expandVertically(spring) + fadeIn(), exit = if (still) fadeOut() else shrinkVertically(spring) + fadeOut()) {
                Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
                    TileRow(
                        { Tile(tr("মোবাইল রিচার্জ", "Mobile recharge"), Icons.Rounded.PhoneAndroid, it, small, MaterialShapes.Cookie4Sided, badge = scheme.primaryContainer) { open(Screen.MOBILE_RECHARGE) } },
                        { Tile(tr("আমার QR", "My QR"), Icons.Rounded.QrCode2, it, small, MaterialShapes.Slanted, badge = scheme.tertiaryContainer) { open(Screen.MY_QR) } },
                    )
                    TileRow(
                        { Tile(tr("একসাথে কয়েকজনকে", "Group send"), Icons.Rounded.Groups, it, small, MaterialShapes.Flower, badge = scheme.primaryContainer) { open(Screen.GROUP_SEND) } },
                        { Tile(tr("নিয়মিত পেমেন্ট", "Repeating payments"), Icons.Rounded.EventRepeat, it, small, MaterialShapes.Cookie7Sided, badge = scheme.tertiaryContainer) { open(Screen.SCHEDULES) } },
                    )
                    TileRow(
                        { Tile(tr("অ্যাড মানি", "Add money"), Icons.Rounded.AccountBalance, it, small, MaterialShapes.Cookie12Sided, badge = scheme.primaryContainer) { open(Screen.ADD_MONEY) } },
                        { Tile(tr("ক্যাশ আউট", "Cash out"), Icons.Rounded.Payments, it, small, MaterialShapes.Clover8Leaf, badge = scheme.secondaryContainer) { open(Screen.CASH_OUT) } },
                    )
                    TileRow(
                        { Tile(tr("স্টোর", "Store"), Icons.Rounded.ShoppingBag, it, small, MaterialShapes.Cookie9Sided, badge = scheme.secondaryContainer) { open(Screen.STORE) } },
                        { Tile(tr("দান", "Donate"), Icons.Rounded.VolunteerActivism, it, small, MaterialShapes.Arch, badge = scheme.tertiaryContainer) { open(Screen.DONATE) } },
                    )
                    TileRow(
                        { Tile(tr("অফার", "Offers"), Icons.Rounded.Redeem, it, small, MaterialShapes.Gem, badge = scheme.secondaryContainer) { open(Screen.OFFERS) } },
                        { Tile(tr("সব সেবা", "All services"), Icons.Rounded.Apps, it, small, MaterialShapes.Square, badge = scheme.primaryContainer) { open(Screen.SERVICES) } },
                    )
                    TileRow(
                        { Tile(tr("অ্যাকাউন্ট হেলথ", "Account health"), Icons.Rounded.MonitorHeart, it, small, MaterialShapes.Pentagon, badge = scheme.secondaryContainer, soon = true) { open(Screen.ACCOUNT_HEALTH) } },
                        { Tile(tr("ক্রেডিট ডেটা ইমপোর্ট", "Import credit data"), Icons.Rounded.CloudDownload, it, small, MaterialShapes.Pill, badge = scheme.secondaryContainer, soon = true) { open(Screen.IMPORT_CREDIT) } },
                    )
                }
            }
            val moreState = if (more) tr("খোলা", "Expanded") else tr("বন্ধ", "Collapsed")
            val arrow by animateFloatAsState(if (more) 180f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "arrow")
            val touch = rememberTouch()
            Surface(
                { c.ui.moreExpanded.value = !more }, Modifier.fillMaxWidth().bouncy(touch, 0.97f).heightIn(min = 56.dp).semantics { stateDescription = moreState },
                shape = small.copy(bottomStart = big.bottomStart, bottomEnd = big.bottomEnd), color = cardColor, interactionSource = touch,
            ) {
                Row(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Text(if (more) tr("কম দেখান", "Show less") else tr("আরও", "More"), style = MaterialTheme.typography.titleSmall)
                    Icon(Icons.Rounded.ExpandMore, null, Modifier.rotate(arrow))
                }
            }
        }

        // For anyone who can see it. Those who can't hear the same thing when the app opens.
        OmniCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, color = scheme.tertiaryContainer, padding = PaddingValues(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.AutoMirrored.Rounded.VolumeUp, container = scheme.tertiary)
                Column {
                    val quiet = !c.settings.settings.collectAsStateWithLifecycle().value.speaks
                    Text(if (quiet) tr("ভয়েস বন্ধ আছে", "The voice is off") else tr("ভলিউম + চেপে ধরে কথা বলুন", "Hold volume + and speak"), style = MaterialTheme.typography.titleSmallEmphasized)
                    Text(
                        if (quiet) tr("চালু করতে ভলিউম + চেপে ধরুন, অথবা \"জিজ্ঞেস করুন\" চেপে লিখুন।", "Hold volume + to turn it on, or tap Ask to type.") else tr("যেমন, “আমার ব্যালান্স কত?”", "For example, “What's my balance?”"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

private val GAP = 4.dp

@Composable
private fun TileRow(vararg tiles: @Composable (TilePlace) -> Unit) =
    SpringRow(tiles.size, GAP, Modifier.height(IntrinsicSize.Max), grow = 0.08f) { i, touch, width -> tiles[i](TilePlace(width.fillMaxHeight(), touch)) }

private class TilePlace(val modifier: Modifier, val touch: MutableInteractionSource)

/** Grows and rounds its corners while pressed, like every other expressive control. */
@Composable
private fun Tile(
    label: String, icon: ImageVector, place: TilePlace, shape: CornerBasedShape, badgeShape: RoundedPolygon,
    color: Color = cardColor, badge: Color, soon: Boolean = false, onClick: () -> Unit,
) {
    val pressed by place.touch.collectIsPressedAsState()
    val extra by animateDpAsState(if (pressed) 20.dp else 0.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corner")
    Card(onClick, place.modifier, shape = shape.atLeast(extra), colors = CardDefaults.cardColors(color, contentColorFor(color)), interactionSource = place.touch) {
        Column(Modifier.fillMaxHeight().heightIn(min = 112.dp).padding(16.dp), Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                IconBadge(icon, container = badge, size = 48.dp, shape = badgeShape.toShape())
                if (soon) Text(tr("শীঘ্রই", "Soon"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(label, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun CornerBasedShape.atLeast(size: Dp) = copy(topStart.atLeast(size), topEnd.atLeast(size), bottomEnd.atLeast(size), bottomStart.atLeast(size))
private fun CornerSize.atLeast(size: Dp) = object : CornerSize { override fun toPx(shapeSize: Size, density: Density) = maxOf(this@atLeast.toPx(shapeSize, density), with(density) { size.toPx() }) }
