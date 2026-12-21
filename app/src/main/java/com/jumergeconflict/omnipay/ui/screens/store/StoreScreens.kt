package com.jumergeconflict.omnipay.ui.screens.store

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.R
import com.jumergeconflict.omnipay.agent.StoreTools
import com.jumergeconflict.omnipay.data.Catalogue
import com.jumergeconflict.omnipay.data.Charity
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Order
import com.jumergeconflict.omnipay.data.StoreItem
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.security.DraftKind
import com.jumergeconflict.omnipay.security.Errors
import com.jumergeconflict.omnipay.ui.components.EmptyState
import com.jumergeconflict.omnipay.ui.components.ErrorText
import com.jumergeconflict.omnipay.ui.components.IconBadge
import com.jumergeconflict.omnipay.ui.components.LabelValue
import com.jumergeconflict.omnipay.ui.components.ListGroup
import com.jumergeconflict.omnipay.ui.components.ListRow
import com.jumergeconflict.omnipay.ui.components.Loading
import com.jumergeconflict.omnipay.ui.components.OmniCard
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.PrimaryButton
import com.jumergeconflict.omnipay.ui.components.RoundButton
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.components.SecondaryButton
import com.jumergeconflict.omnipay.ui.screens.everyday.Explainer
import com.jumergeconflict.omnipay.ui.screens.send.AmountStep
import com.jumergeconflict.omnipay.ui.screens.send.ConfirmStep
import com.jumergeconflict.omnipay.ui.screens.send.PayStep
import com.jumergeconflict.omnipay.ui.screens.send.PaymentFlowViewModel
import com.jumergeconflict.omnipay.ui.screens.send.SuccessStep
import com.jumergeconflict.omnipay.ui.screens.send.flowSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr
import com.jumergeconflict.omnipay.util.BanglaFormat

private val categoryIcon = mapOf(
    "bus" to Icons.Rounded.DirectionsBus, "train" to Icons.Rounded.Train, "movie" to Icons.Rounded.Movie,
    "game" to Icons.Rounded.SportsEsports, "voucher" to Icons.Rounded.CardGiftcard, "pack" to Icons.Rounded.SimCard,
)

private fun icon(category: String): ImageVector = categoryIcon[category] ?: Icons.Rounded.ShoppingBag

/** The catalogue, asked for once. Null while it comes, [failed] when it couldn't. */
@Composable
private fun rememberCatalogue(c: AppContainer, attempt: Int): Pair<Catalogue?, Boolean> {
    val shop by produceState<Pair<Catalogue?, Boolean>>(null to false, attempt) { value = c.store.catalogue().let { it to (it == null) } }
    return shop
}

/**
 * Tickets, game top-ups, vouchers and packs from sample sellers. Choosing one orders it, then it is read back and confirmed
 * like any payment. Browsing is: category, item, details.
 */
@Composable
fun StoreScreen(c: AppContainer, onBack: () -> Unit, open: (Screen) -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.PURCHASE) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (shop, failed) = rememberCatalogue(c, attempt)
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var itemId by rememberSaveable { mutableStateOf<String?>(null) }
    val item = shop?.items?.firstOrNull { it.id == itemId }
    val back = {
        when {
            state.step != PayStep.RECIPIENT -> { if (!vm.back()) onBack() }
            itemId != null -> itemId = null
            category != null -> category = null
            else -> onBack()
        }
    }
    BackHandler { back() }

    val browsing = when {
        shop == null -> tr("স্টোর খুলছে।", "Opening the store.")
        item != null -> "${item.name(lang)}, ${item.about(lang)}, ${BanglaFormat.money(item.amount, lang)}" + (if (item.seats) tr(" প্রতি সিট।", " a seat.") else "।") +
            tr(" কিনতে \"কিনুন\" চাপুন।", " Tap Buy to buy it.")
        category != null -> shop.categories.firstOrNull { it.key == category }?.name(lang).orEmpty() + ": " +
            shop.items.filter { it.category == category }.joinToString(", ") { "${it.name(lang)} ${BanglaFormat.money(it.amount, lang)}" } + "।"
        else -> tr("স্টোর। ", "Store. ") + shop.categories.joinToString(", ") { it.name(lang) } +
            tr("। মুখে বলেও কেনা যায়, যেমন, \"চট্টগ্রামের বাসের টিকিট কাটো\"। বিক্রেতারা নমুনা, টাকা ডেমো।", ". You can also buy by voice, for example, \"buy a bus ticket to Chattogram\". The sellers are samples and the money is demo money.")
    }
    ScreenSummary(c.ui, flowSummary(state, browsing))

    OmniScaffold(Screen.STORE.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> Column {
                    SuccessStep(state, c) { open(Screen.HOME) }
                    SecondaryButton(tr("আমার কেনাকাটা", "My purchases"), { open(Screen.PURCHASES) }, Modifier.padding(horizontal = 16.dp))
                }
                else -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    if (shop != null && category == null && item == null) {
                        Box(
                            Modifier.fillMaxWidth().height(172.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.omnipay_store_cover),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                    when {
                        shop == null && failed -> {
                            ErrorText(Errors.NO_SERVER.text(lang))
                            PrimaryButton(tr("আবার চেষ্টা করুন", "Try again"), { attempt++ })
                        }
                        shop == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        item != null -> ItemDetails(item, state.busy, state.error?.text(lang)) { quantity, input -> vm.buy(item, quantity, input) }
                        category != null -> ListGroup(shop.items.filter { it.category == category }.map { i ->
                            { shapes ->
                                ListRow(
                                    shapes, i.name(lang), supporting = "${i.about(lang)} · ${BanglaFormat.money(i.amount, lang)}" + if (i.seats) tr(" প্রতি সিট", " a seat") else "",
                                    leading = { IconBadge(icon(i.category)) }, onClickLabel = tr("বেছে নিন", "Choose"),
                                ) { itemId = i.id }
                            }
                        }, title = shop.categories.firstOrNull { it.key == category }?.name(lang))
                        else -> {
                            Explainer(tr("বিক্রেতারা নমুনা, আসল নয়। টাকা ডেমো।", "The sellers are samples, not real ones. The money is demo money."))
                            ListGroup(shop.categories.map { k ->
                                { shapes ->
                                    ListRow(
                                        shapes, k.name(lang), supporting = shop.items.filter { it.category == k.key }.joinToString(", ") { it.seller(lang) }.let { s -> s.split(", ").distinct().joinToString(", ") },
                                        leading = { IconBadge(icon(k.key)) }, onClickLabel = tr("খুলুন", "Open"),
                                    ) { category = k.key }
                                }
                            })
                            SecondaryButton(tr("আমার কেনাকাটা", "My purchases"), { open(Screen.PURCHASES) }, icon = Icons.Rounded.ConfirmationNumber)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemDetails(item: StoreItem, busy: Boolean, error: String?, buy: (Int, String?) -> Unit) {
    val lang = LocalLang.current
    var quantity by rememberSaveable(item.id) { mutableIntStateOf(1) }
    var input by rememberSaveable(item.id) { mutableStateOf("") }
    OmniCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(item.name(lang), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(item.about(lang), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(8.dp))
        LabelValue(tr("বিক্রেতা", "Seller"), item.seller(lang))
        LabelValue(if (item.seats) tr("প্রতি সিট", "Per seat") else tr("দাম", "Price"), BanglaFormat.money(item.amount, lang))
    }
    if (item.seats) {
        val words = tr("সিট: ${BanglaFormat.toBangla("$quantity")}টা", "Seats: $quantity")
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            RoundButton(Icons.Rounded.Remove, tr("একটা সিট কম", "One seat fewer"), { quantity-- }, enabled = quantity > 1)
            Text(words, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge)
            RoundButton(Icons.Rounded.Add, tr("একটা সিট বেশি", "One seat more"), { quantity++ }, enabled = quantity < 4)
        }
    }
    if (item.needs != "none") OutlinedTextField(
        input, { input = BanglaFormat.toLatin(it).filter(Char::isDigit).take(12) }, Modifier.fillMaxWidth(), shape = OutlinedTextFieldDefaults.roundedShape, singleLine = true,
        label = { Text(if (item.needs == "player_id") tr("প্লেয়ার আইডি", "Player ID") else tr("কোন নম্বরে", "For which number")) },
        keyboardOptions = KeyboardOptions(keyboardType = if (item.needs == "phone") KeyboardType.Phone else KeyboardType.Number),
    )
    val total = item.amount * quantity
    Text(
        tr("মোট ", "Total ") + BanglaFormat.money(total, lang), Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.headlineSmallEmphasized, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center,
    )
    ErrorText(error)
    PrimaryButton(tr("কিনুন", "Buy"), { buy(quantity, input.ifBlank { null }) }, enabled = item.needs == "none" || input.isNotBlank(), loading = busy)
    Text(
        tr("কেনার আগে সব পড়ে শোনানো হবে, তারপর ভেরিফাই করতে হবে।", "Everything is read back before you buy, then you verify that it's you."),
        Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
}

/** Giving to one of the sample charities: choose one, then an amount, then the usual read-back and yes. */
@Composable
fun DonateScreen(c: AppContainer, onBack: () -> Unit, onDone: () -> Unit) {
    val vm = viewModel { PaymentFlowViewModel(c, DraftKind.DONATION) }
    val state by vm.state.collectAsStateWithLifecycle()
    val account by c.account.account.collectAsStateWithLifecycle(null)
    val lang = LocalLang.current
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val (shop, failed) = rememberCatalogue(c, attempt)
    val back = { if (!vm.back()) onBack() }
    BackHandler { back() }
    ScreenSummary(
        c.ui, flowSummary(
            state,
            tr("দান। ", "Donate. ") + shop?.charities.orEmpty().joinToString(" ") { "${it.name(lang)}: ${it.about(lang)}।" } +
                tr(" কাকে দেবেন, বেছে নিন। মুখে বলতেও পারেন, যেমন, \"আশার আলোতে ১০০ টাকা দান করো\"।", " Choose who to give to. You can also say, for example, \"donate 100 taka to Ashar Alo\"."),
        ),
    )
    OmniScaffold(Screen.DONATE.title(lang), onBack = back) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 112.dp)) {
            when (state.step) {
                PayStep.CONFIRM -> ConfirmStep(state, vm) { back() }
                PayStep.SUCCESS -> SuccessStep(state, c, onDone)
                PayStep.AMOUNT -> AmountStep(state, vm, account?.balance, c.ui)
                PayStep.RECIPIENT -> Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                    when {
                        shop == null && failed -> {
                            ErrorText(Errors.NO_SERVER.text(lang))
                            PrimaryButton(tr("আবার চেষ্টা করুন", "Try again"), { attempt++ })
                        }
                        shop == null -> Loading(Modifier.align(Alignment.CenterHorizontally).padding(32.dp))
                        else -> {
                            Explainer(
                                tr("সংস্থাগুলো নমুনা, আসল নয়, টাকাও ডেমো। কমপক্ষে ${BanglaFormat.money(shop.donationMin, lang)}।", "These charities are samples, not real ones, and the money is demo money. At least ${BanglaFormat.money(shop.donationMin, lang)}."),
                            )
                            CharityList(shop.charities) { ch -> vm.pick(Contact(ch.phone, ch.nameBn, ch.nameEn, ch.phone)) }
                        }
                    }
                }
            }
        }
    }
}

/** The sample charities. [onPick] makes each one a button. */
@Composable
fun CharityList(items: List<Charity>, onPick: ((Charity) -> Unit)? = null) {
    val lang = LocalLang.current
    ListGroup(items.map { ch ->
        { shapes ->
            ListRow(
                shapes, ch.name(lang), supporting = ch.about(lang),
                leading = { IconBadge(Icons.Rounded.VolunteerActivism, container = MaterialTheme.colorScheme.tertiaryContainer) },
                onClickLabel = onPick?.let { tr("দান করুন", "Donate") }, onClick = onPick?.let { { it(ch) } },
            )
        }
    })
}

/** Store items, as the assistant lists them. */
@Composable
fun StoreItemList(items: List<StoreItem>) {
    val lang = LocalLang.current
    ListGroup(items.take(8).map { i ->
        { shapes -> ListRow(shapes, i.name(lang), supporting = "${i.about(lang)} · ${BanglaFormat.money(i.amount, lang)}", leading = { IconBadge(icon(i.category)) }) }
    })
}

/** Paid orders with their codes. The code is said one character at a time, so it can be written down. */
@Composable
fun PurchaseList(items: List<Order>) {
    val lang = LocalLang.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { o ->
            OmniCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    IconBadge(icon(o.category))
                    Column(Modifier.weight(1f)) {
                        Text(o.detail(lang), style = MaterialTheme.typography.titleMedium)
                        Text(
                            listOfNotNull(o.seller(lang), BanglaFormat.money(o.amount, lang), o.paidAt?.let { BanglaFormat.dateTime(it, lang) }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                o.code?.let { code ->
                    Spacer(Modifier.height(8.dp))
                    LabelValue(o.codeName(lang), code, big = true, spoken = StoreTools.spell(code, lang))
                }
            }
        }
    }
}

@Composable
fun PurchasesScreen(c: AppContainer, onBack: () -> Unit, open: (Screen) -> Unit) {
    val items by c.store.purchases.collectAsStateWithLifecycle(c.store.purchases())
    val lang = LocalLang.current
    LaunchedEffect(Unit) { c.account.refresh(0) }
    ScreenSummary(
        c.ui, tr("আমার কেনাকাটা। ", "My purchases. ") + if (items.isEmpty()) tr("এখনো কিছু কেনেননি।", "Nothing bought yet.")
        else items.take(3).joinToString(" ") { o -> o.detail(lang) + "। " + o.codeName(lang) + " " + StoreTools.spell(o.code.orEmpty(), lang) + "।" },
    )
    OmniScaffold(Screen.PURCHASES.title(lang), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 112.dp), Arrangement.spacedBy(16.dp)) {
            if (items.isEmpty()) {
                EmptyState(tr("এখনো কিছু কেনেননি। টিকিট, গেম টপ-আপ বা ভাউচার কিনলে তার কোড এখানে থাকবে।", "Nothing bought yet. Tickets, game top-ups and vouchers you buy keep their codes here."))
                PrimaryButton(tr("স্টোরে যান", "Go to the store"), { open(Screen.STORE) })
            } else PurchaseList(items)
        }
    }
}
