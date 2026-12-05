package com.gitpusher.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/** Your PayPal.me link, e.g. "https://paypal.me/yourname". The PayPal card stays hidden while empty. */
private const val PAYPAL_URL = ""

private enum class Provider(val title: String, val color: Color, val logoName: String, val domain: String) {
    REDOTPAY("RedotPay", Color(0xFFD7263D), "logo_redotpay", "redotpay.com"),
    BINANCE("Binance", Color(0xFFB7860B), "logo_binance", "binance.com"),
}

/** [network] is null for an account ID. [tab] is the short label of the selector. */
private class Wallet(val provider: Provider, val tab: String, val network: String?, val value: String, @DrawableRes val qr: Int)

// Check every character before changing these: money sent to a wrong address cannot be recovered.
private val wallets = listOf(
    Wallet(Provider.REDOTPAY, "ID", null, "1835444852", R.drawable.qr_redot_id),
    Wallet(Provider.REDOTPAY, "TRC20", "Tron (TRC20)", "TFnaGWKEeWD4hdv1XdWM3WghK7pAdvQg7h", R.drawable.qr_redot_trc20),
    Wallet(Provider.REDOTPAY, "Solana", "Solana", "GmwAUcoYB8QZ14TUx6LaywZ6Z81ZjeZBs9k2VhXqovoU", R.drawable.qr_redot_sol),
    Wallet(Provider.BINANCE, "UID", null, "842507616", R.drawable.qr_binance_pay),
    Wallet(Provider.BINANCE, "TON", "TON", "UQA02pjpMsdX6sHBt5XjocTp_EL5Km1V2bKJ-KUD1Rcz-g-J", R.drawable.qr_binance_ton),
    Wallet(Provider.BINANCE, "Solana", "Solana", "6uk8Vx39RK7piSmfuskP7qRQ42LZytoAjfkkDrv747Gp", R.drawable.qr_binance_sol),
)

private val coffee = Color(0xFFFFC439)

@Composable
fun CoffeeButton(vm: MainViewModel) {
    var open by remember { mutableStateOf(false) }
    val ink = Color(0xFF2B1D00)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFFFFD66B), Color(0xFFFFB020))))
            .clickable { open = true }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(48.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
            SiteIcon("buymeacoffee.com", "Buy Me a Coffee", Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))) { Glyph(R.drawable.ic_cup, ink, 26.dp) }
        }
        Column(Modifier.weight(1f)) {
            Text(vm.t("اشترِ لي قهوة", "Buy me a coffee"), color = ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("RedotPay · Binance", color = ink.copy(alpha = 0.75f), fontSize = 12.sp)
        }
    }
    if (open) CoffeeDialog(vm) { open = false }
}

/**
 * The provider's logo, taken from res/drawable-nodpi/logo_redotpay.png or logo_binance.png when the
 * file is there (use the official brand kit). Otherwise the website's icon, or a letter badge offline.
 */
@Composable
private fun ProviderLogo(provider: Provider) {
    val context = LocalContext.current
    val id = remember(provider) { context.resources.getIdentifier(provider.logoName, "drawable", context.packageName) }
    if (id != 0) Image(painterResource(id), contentDescription = provider.title, modifier = Modifier.size(40.dp))
    else SiteIcon(provider.domain, provider.title, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))) {
        Box(Modifier.size(40.dp).background(provider.color, CircleShape), contentAlignment = Alignment.Center) {
            Text(provider.title.take(1), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CoffeeDialog(vm: MainViewModel, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var provider by remember { mutableStateOf(Provider.REDOTPAY) }
    var wallet by remember { mutableStateOf(wallets.first()) }
    var confirming by remember { mutableStateOf<Wallet?>(null) }
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(28.dp), color = scheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SiteIcon("buymeacoffee.com", "Buy Me a Coffee", Modifier.size(28.dp).clip(RoundedCornerShape(6.dp))) { Glyph(R.drawable.ic_cup, coffee, 26.dp) }
                    Text(vm.t("ادعم GitGoUp", "Support GitGoUp"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PayPalButton(vm)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Provider.values().forEach { item ->
                            val selected = item == provider
                            val shape = RoundedCornerShape(18.dp)
                            Column(
                                Modifier.weight(1f).clip(shape)
                                    .background(if (selected) item.color.copy(alpha = 0.18f) else scheme.surfaceVariant)
                                    .border(2.dp, if (selected) item.color else Color.Transparent, shape)
                                    .clickable { provider = item; wallet = wallets.first { it.provider == item } }
                                    .padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ProviderLogo(item)
                                Text(item.title, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        wallets.filter { it.provider == provider }.forEach { item ->
                            FilterChip(selected = item == wallet, onClick = { wallet = item }, label = { Text(item.tab) })
                        }
                    }
                    Text(
                        wallet.network?.let { "USDT · $it" } ?: "${provider.title} ${wallet.tab}",
                        color = scheme.primary, fontWeight = FontWeight.Bold,
                    )
                    Image(painterResource(wallet.qr), contentDescription = "QR", modifier = Modifier.size(210.dp).clip(RoundedCornerShape(16.dp)))
                    LtrAddress(wallet.value)
                    Text(
                        wallet.network?.let { vm.t("USDT على شبكة $it فقط", "USDT on $it only") }
                            ?: vm.t("تأكد من المعرّف قبل الإرسال", "Check the ID before sending"),
                        color = scheme.error, fontSize = 12.sp, textAlign = TextAlign.Center,
                    )
                    Button(onClick = { confirming = wallet }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(vm.t("نسخ", "Copy")) }
                }
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text(vm.t("إغلاق", "Close")) }
            }
        }
    }
    confirming?.let { ConfirmCopy(vm, it) { confirming = null } }
}

/** Two checks before the address reaches the clipboard: the network, then the address itself. */
@Composable
private fun ConfirmCopy(vm: MainViewModel, wallet: Wallet, onDone: () -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableStateOf(1) }
    val amber = Color(0xFFF5A524)
    if (step == 1) AppDialog(
        icon = R.drawable.gh_alert, tone = amber,
        title = vm.t("تحقق ١ من ٢", "Check 1 of 2"),
        message = wallet.network?.let {
            vm.t("سترسل USDT على شبكة $it إلى ${wallet.provider.title}.\nالإرسال على شبكة أخرى يضيّع المال ولا يمكن استرجاعه.",
                "You will send USDT on $it to ${wallet.provider.title}.\nSending on another network loses the money for good.")
        } ?: vm.t("سترسل إلى حساب ${wallet.provider.title} بالمعرّف التالي. التحويل لا يمكن التراجع عنه.",
            "You will send to this ${wallet.provider.title} account. A transfer cannot be undone."),
        confirm = vm.t("فهمت", "I understand"), onConfirm = { step = 2 },
        cancel = vm.t("إلغاء", "Cancel"), onDismiss = onDone,
    ) else AppDialog(
        icon = R.drawable.gh_check, tone = amber,
        title = vm.t("تحقق ٢ من ٢", "Check 2 of 2"),
        // Isolated left-to-right so the two ends do not swap places in Arabic.
        message = "\u2066${wallet.value}\u2069\n\n" + vm.t(
            "يبدأ بـ \u2066${wallet.value.take(5)}\u2069 وينتهي بـ \u2066${wallet.value.takeLast(5)}\u2069\nقارنهما مرة أخرى بعد اللصق وقبل الإرسال.",
            "Starts with ${wallet.value.take(5)}, ends with ${wallet.value.takeLast(5)}.\nCompare both again after pasting, before you send.",
        ),
        confirm = vm.t("نسخ الآن", "Copy now"),
        onConfirm = {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(wallet.provider.title, wallet.value))
            Toast.makeText(context, vm.t("تم النسخ", "Copied"), Toast.LENGTH_SHORT).show()
            onDone()
        },
        cancel = vm.t("إلغاء", "Cancel"), onDismiss = onDone,
    )
}

@Composable
private fun LtrAddress(value: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            value, fontFamily = FontFamily.Monospace, fontSize = 13.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(10.dp),
        )
    }
}

@Composable
private fun PayPalButton(vm: MainViewModel) {
    val context = LocalContext.current
    if (PAYPAL_URL.isNotEmpty()) Button(
        onClick = {
            try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAYPAL_URL))) }
            catch (e: ActivityNotFoundException) { vm.error = PAYPAL_URL }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("PayPal") }
}
