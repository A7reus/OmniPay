package com.jumergeconflict.omnipay.navigation

import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.History
import com.jumergeconflict.omnipay.ui.components.fitting
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import com.jumergeconflict.omnipay.ui.screens.settings.AccountScreen
import com.jumergeconflict.omnipay.ui.theme.LocalReducedMotion
import com.jumergeconflict.omnipay.ui.components.rememberTouch
import com.jumergeconflict.omnipay.ui.components.bouncy
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.CreditScore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.ui.components.MicFab
import com.jumergeconflict.omnipay.ui.screens.activities.ActivitiesScreen
import com.jumergeconflict.omnipay.ui.screens.agents.AiAgentScreen
import com.jumergeconflict.omnipay.ui.screens.auth.FaceStep
import com.jumergeconflict.omnipay.ui.screens.comingsoon.ComingSoonScreen
import com.jumergeconflict.omnipay.ui.screens.credit.CreditScreen
import com.jumergeconflict.omnipay.ui.screens.credit.LoanScreen
import com.jumergeconflict.omnipay.ui.screens.credit.OpenSavingsScreen
import com.jumergeconflict.omnipay.ui.screens.credit.SavingsScreen
import com.jumergeconflict.omnipay.ui.screens.everyday.GroupSendScreen
import com.jumergeconflict.omnipay.ui.screens.everyday.LimitsScreen
import com.jumergeconflict.omnipay.ui.screens.everyday.OffersScreen
import com.jumergeconflict.omnipay.ui.screens.everyday.SchedulesScreen
import com.jumergeconflict.omnipay.ui.screens.everyday.ServicesScreen
import com.jumergeconflict.omnipay.ui.screens.everyday.StatementsScreen
import com.jumergeconflict.omnipay.ui.screens.home.HomeScreen
import com.jumergeconflict.omnipay.ui.screens.notifications.NotificationsScreen
import com.jumergeconflict.omnipay.ui.screens.qr.MyQrScreen
import com.jumergeconflict.omnipay.ui.screens.qr.QrPayScreen
import com.jumergeconflict.omnipay.ui.screens.qr.ScanQrScreen
import com.jumergeconflict.omnipay.ui.screens.recharge.RechargeScreen
import com.jumergeconflict.omnipay.ui.screens.requests.RequestMoneyScreen
import com.jumergeconflict.omnipay.ui.screens.bills.BillScreen
import com.jumergeconflict.omnipay.ui.screens.store.DonateScreen
import com.jumergeconflict.omnipay.ui.screens.banking.AddMoneyScreen
import com.jumergeconflict.omnipay.ui.screens.banking.AgentsScreen
import com.jumergeconflict.omnipay.ui.screens.banking.BankTransferScreen
import com.jumergeconflict.omnipay.ui.screens.banking.CashInScreen
import com.jumergeconflict.omnipay.ui.screens.banking.CashOutScreen
import com.jumergeconflict.omnipay.ui.screens.banking.RemittanceScreen
import com.jumergeconflict.omnipay.ui.screens.store.PurchasesScreen
import com.jumergeconflict.omnipay.ui.screens.store.StoreScreen
import com.jumergeconflict.omnipay.ui.screens.send.SendMoneyScreen
import com.jumergeconflict.omnipay.ui.screens.settings.SettingsScreen
import com.jumergeconflict.omnipay.ui.screens.settings.SupportScreen
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.pageColor
import kotlinx.coroutines.launch

private val Screen.tabIcon
    get() = when (this) {
        Screen.HOME -> Icons.Rounded.Home
        Screen.ACTIVITIES -> Icons.Rounded.History
        Screen.SCAN_QR -> Icons.Rounded.QrCodeScanner
        Screen.CREDIT -> Icons.Rounded.CreditScore
        else -> Icons.Rounded.Settings
    }

private val AnimatedContentTransitionScope<NavBackStackEntry>.betweenTabs
    get() = listOf(initialState, targetState).all { Screen.fromKey(it.destination.route)?.isTab == true }

private val LIVE = setOf(Screen.HOME, Screen.ACTIVITIES, Screen.NOTIFICATIONS, Screen.REQUEST_MONEY, Screen.SCHEDULES)
private const val REFRESH_MS = 30_000L

private fun NavHostController.open(screen: Screen) = navigate(screen.key) {
    launchSingleTop = true
    if (screen.isTab) popUpTo(graph.findStartDestination().id)
}

@Composable
fun OmniNavGraph(c: AppContainer, nav: NavHostController, onMic: () -> Unit) {
    val entry by nav.currentBackStackEntryAsState()
    val current = Screen.fromKey(entry?.destination?.route) ?: Screen.HOME
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val open: (Screen) -> Unit = { nav.open(it) }
    val back: () -> Unit = { if (!nav.popBackStack()) nav.open(Screen.HOME) }

    LaunchedEffect(current) { c.ui.currentScreen.value = current }
    LaunchedEffect(nav) {
        c.ui.events.collect { event ->
            when (event) {
                is UiEvent.Navigate -> open(event.screen)
                UiEvent.Back -> back()
                else -> Unit
            }
        }
    }

    // A shop's "Pay with OmniPay" link: the same as scanning its QR code.
    val link by c.ui.openedLink.collectAsStateWithLifecycle()
    LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        c.ui.openedLink.value = null
        c.ui.scannedQr.value = l
        nav.popBackStack(Screen.QR_PAY.key, inclusive = true)
        open(Screen.QR_PAY)
    }

    // Money can arrive at any time. Only these screens show it, so only they keep asking.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(current) {
        if (current in LIVE) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { c.account.refresh(); delay(REFRESH_MS) } }
    }

    val still = LocalReducedMotion.current
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val quick = motion.fastEffectsSpec<Float>()
    fun <T> move() = motion.defaultSpatialSpec<T>()

    Scaffold(
        containerColor = pageColor,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (current.isTab) ShortNavigationBar {
                Screen.entries.filter { it.isTab }.forEach { tab ->
                    val touch = rememberTouch()
                    ShortNavigationBarItem(
                        selected = tab == current,
                        onClick = { open(tab) },
                        icon = { Icon(tab.tabIcon, contentDescription = null, Modifier.bouncy(touch, 0.8f)) },
                        interactionSource = touch,
                        label = { Text(tab.title(LocalLang.current), Modifier.padding(horizontal = 2.dp), maxLines = 1, autoSize = fitting(8.sp)) },
                    )
                }
            }
        },
        // The same button in the same corner everywhere. On Home it also says what it does.
        floatingActionButton = { if (current != Screen.FACE_SETUP) MicFab(onMic, if (current.isTab) Modifier else Modifier.navigationBarsPadding(), expanded = current == Screen.HOME, typing = !settings.speaks) },
    ) { padding ->
        NavHost(
            nav, startDestination = Screen.HOME.key, modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            // Tabs fade through. Going deeper moves forward, going back moves back. With reduced motion, everything only fades.
            enterTransition = { if (still) fadeIn(fade) else if (betweenTabs) fadeIn(fade) + scaleIn(move(), 0.92f) else fadeIn(fade) + slideInHorizontally(move()) { it / 4 } },
            exitTransition = { if (still || betweenTabs) fadeOut(quick) else fadeOut(quick) + slideOutHorizontally(move()) { -it / 4 } },
            popEnterTransition = { if (still) fadeIn(fade) else if (betweenTabs) fadeIn(fade) + scaleIn(move(), 0.92f) else fadeIn(fade) + slideInHorizontally(move()) { -it / 4 } },
            popExitTransition = { if (still || betweenTabs) fadeOut(quick) else fadeOut(quick) + slideOutHorizontally(move()) { it / 4 } },
        ) {
            composable(Screen.HOME.key) { HomeScreen(c, open) }
            composable(Screen.ACTIVITIES.key) { ActivitiesScreen(c, open) }
            composable(Screen.SCAN_QR.key) { ScanQrScreen(c) { open(Screen.QR_PAY) } }
            composable(Screen.SETTINGS.key) { SettingsScreen(c, open) }
            composable(Screen.ACCOUNT.key) { AccountScreen(c, back, open) }
            composable(Screen.SEND_MONEY.key) { SendMoneyScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.MOBILE_RECHARGE.key) { RechargeScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.REQUEST_MONEY.key) { RequestMoneyScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.BILL_PAYMENT.key) { BillScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.SERVICES.key) { ServicesScreen(c, open, back) }
            composable(Screen.GROUP_SEND.key) { GroupSendScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.SCHEDULES.key) { SchedulesScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.LIMITS.key) { LimitsScreen(c, back) }
            composable(Screen.OFFERS.key) { OffersScreen(c, back) }
            composable(Screen.STATEMENTS.key) { StatementsScreen(c, back) }
            composable(Screen.STORE.key) { StoreScreen(c, back, open) }
            composable(Screen.DONATE.key) { DonateScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.PURCHASES.key) { PurchasesScreen(c, back, open) }
            composable(Screen.ADD_MONEY.key) { AddMoneyScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.BANK_TRANSFER.key) { BankTransferScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.CASH_OUT.key) { CashOutScreen(c, back, open) }
            composable(Screen.CASH_IN.key) { CashInScreen(c, back, open) }
            composable(Screen.AGENTS.key) { AgentsScreen(c, back, open) }
            composable(Screen.REMITTANCE.key) { RemittanceScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.QR_PAY.key) { QrPayScreen(c, back) { open(Screen.HOME) } }
            composable(Screen.MY_QR.key) { MyQrScreen(c, back) }
            composable(Screen.AI_AGENT.key) { AiAgentScreen(c, back) }
            composable(Screen.NOTIFICATIONS.key) { NotificationsScreen(c, back) }
            composable(Screen.SUPPORT.key) { SupportScreen(c, back) }
            composable(Screen.FACE_SETUP.key) { FaceStep(c, null, back) { face ->
                c.scope.launch { val error = c.owner.saveFace(face); val l = c.settings.current.language; c.say(error?.text(l) ?: l.pick("হয়েছে। এখন থেকে মুখ দেখেই আপনাকে চিনব।", "Done. I'll recognise your face from now on.")) }
                back()
            } }
            composable(Screen.CREDIT.key) { CreditScreen(c, open) }
            composable(Screen.LOAN.key) { LoanScreen(c, back) { open(Screen.CREDIT) } }
            composable(Screen.SAVINGS.key) { SavingsScreen(c, back, open) }
            composable(Screen.OPEN_SAVINGS.key) { OpenSavingsScreen(c, back) { open(Screen.SAVINGS) } }
            listOf(Screen.ACCOUNT_HEALTH, Screen.IMPORT_CREDIT).forEach { s ->
                composable(s.key) { ComingSoonScreen(c, s, back) }
            }
        }
    }
}
