package com.jumergeconflict.omnipay.ui.screens.comingsoon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jumergeconflict.omnipay.AppContainer
import com.jumergeconflict.omnipay.navigation.Screen
import com.jumergeconflict.omnipay.ui.components.Mascot
import com.jumergeconflict.omnipay.ui.components.OmniScaffold
import com.jumergeconflict.omnipay.ui.components.ScreenSummary
import com.jumergeconflict.omnipay.ui.theme.LocalLang
import com.jumergeconflict.omnipay.ui.theme.tr

@Composable
fun ComingSoonScreen(c: AppContainer, screen: Screen, onBack: (() -> Unit)?) {
    val lang = LocalLang.current
    val about = when (screen) {
        Screen.CREDIT -> tr("ব্যাংকের ক্রেডিট হিস্ট্রি না থাকলেও, লেনদেন আর রিচার্জের ডেটা থেকে ন্যায্য ক্রেডিট স্কোর পাবেন।", "Get a fair credit score from your payments and recharges, even with no bank credit history.")
        Screen.ACCOUNT_HEALTH -> tr("আপনার আয়, খরচ আর সঞ্চয় কেমন চলছে, সহজ ভাষায় জানবেন।", "See how your income, spending and savings are doing, in plain words.")
        Screen.IMPORT_CREDIT -> tr("অন্য অ্যাপ বা সার্ভিসের লেনদেনের ডেটা এনে ক্রেডিট স্কোর বাড়াতে পারবেন।", "Bring in payment data from other services to build your credit score.")
        else -> tr("বিদ্যুৎ, গ্যাস, পানি আর ইন্টারনেট বিল কথা বলেই দিতে পারবেন।", "Pay electricity, gas, water and internet bills by voice.")
    }
    val soon = tr("শীঘ্রই আসছে", "Coming soon")
    ScreenSummary(c.ui, "${screen.title(lang)}। $soon। $about")
    OmniScaffold(screen.title(lang), onBack) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Mascot(200.dp)
            Text(soon, style = MaterialTheme.typography.headlineMediumEmphasized, color = MaterialTheme.colorScheme.primary)
            Text(about, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
