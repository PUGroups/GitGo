package com.gitpusher.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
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

private class Wallet(val title: String, val network: String?, val value: String, @DrawableRes val qr: Int)

// Check every character before changing these: money sent to a wrong address cannot be recovered.
private val wallets = listOf(
    Wallet("RedotPay ID", null, "1835444852", R.drawable.qr_redot_id),
    Wallet("RedotPay · USDT", "Tron (TRC20)", "TFnaGWKEeWD4hdv1XdWM3WghK7pAdvQg7h", R.drawable.qr_redot_trc20),
    Wallet("RedotPay · USDT", "Solana", "GmwAUcoYB8QZ14TUx6LaywZ6Z81ZjeZBs9k2VhXqovoU", R.drawable.qr_redot_sol),
    Wallet("Binance UID", null, "842507616", R.drawable.qr_binance_pay),
    Wallet("Binance · USDT", "TON", "UQA02pjpMsdX6sHBt5XjocTp_EL5Km1V2bKJ-KUD1Rcz-g-J", R.drawable.qr_binance_ton),
    Wallet("Binance · USDT", "Solana", "6uk8Vx39RK7piSmfuskP7qRQ42LZytoAjfkkDrv747Gp", R.drawable.qr_binance_sol),
)

private val coffee = Color(0xFFFFC439)

@Composable
fun CoffeeButton(vm: MainViewModel) {
    var open by remember { mutableStateOf(false) }
    Button(
        onClick = { open = true }, modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = coffee, contentColor = Color(0xFF2B1D00)),
    ) { Text(vm.t("☕ اشترِ لي قهوة", "☕ Buy me a coffee"), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
    if (open) CoffeeDialog(vm) { open = false }
}

@Composable
private fun CoffeeDialog(vm: MainViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun copy(wallet: Wallet) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(wallet.title, wallet.value))
        Toast.makeText(context, vm.t("تم النسخ", "Copied"), Toast.LENGTH_SHORT).show()
    }
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(vm.t("☕ ادعم GitGo", "☕ Support GitGo"), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (PAYPAL_URL.isNotEmpty()) Button(
                        onClick = {
                            try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAYPAL_URL))) }
                            catch (e: ActivityNotFoundException) { vm.error = PAYPAL_URL }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("PayPal") }
                    wallets.forEach { wallet ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(wallet.title, fontWeight = FontWeight.Bold)
                            wallet.network?.let { Text(vm.t("الشبكة: ", "Network: ") + it, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp) }
                            // Addresses are always left-to-right and shown in full.
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(wallet.value, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = muted)
                            }
                            Image(
                                painterResource(wallet.qr), contentDescription = "QR",
                                modifier = Modifier.size(200.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp)),
                            )
                            TextButton(onClick = { copy(wallet) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                                Text(vm.t("نسخ العنوان", "Copy address"))
                            }
                        }
                    }
                    Text(vm.t("أرسل USDT على الشبكة المذكورة فقط.", "Send USDT only on the network shown."), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text(vm.t("إغلاق", "Close")) }
            }
        }
    }
}
