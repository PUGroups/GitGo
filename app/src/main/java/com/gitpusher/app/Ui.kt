package com.gitpusher.app

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

@Composable
fun Glyph(@DrawableRes icon: Int, tint: Color = LocalContentColor.current, size: Dp = 16.dp) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(size), tint = tint)
}

@Composable
fun IconLabel(@DrawableRes icon: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Glyph(icon)
        Text(text)
    }
}

/** App logo and name, with the language switch. */
@Composable
fun Header(vm: MainViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Color(0xFFF09A72), Color(0xFFC4512F)))),
            contentAlignment = Alignment.Center,
        ) {
            // The drawable keeps the launcher safe zone, so it is drawn larger than its box.
            Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.requiredSize(82.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(stringResource(R.string.app_name), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(vm.t("ارفع مشروعك إلى GitHub", "Push your project to GitHub"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        TextButton(onClick = vm::toggleLanguage) { Text(if (vm.arabic) "EN" else "AR") }
    }
}

private val avatars = LruCache<String, ImageBitmap>(20)
private val imageClient by lazy { OkHttpClient() }

/** A GitHub avatar; shows [fallback] while loading or when offline. No token is sent. */
@Composable
fun Avatar(url: String?, @DrawableRes fallback: Int, modifier: Modifier) {
    val image by produceState<ImageBitmap?>(null, url) {
        value = url?.let { avatars.get(it) }
        if (url != null && value == null) value = withContext(Dispatchers.IO) {
            try {
                imageClient.newCall(Request.Builder().url(url).build()).execute().use { res ->
                    val bytes = if (res.isSuccessful) res.body?.bytes() else null
                    bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
                }
            } catch (e: Exception) { null }
        }?.also { avatars.put(url, it) }
    }
    val loaded = image
    if (loaded != null) Image(loaded, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Glyph(fallback, size = 22.dp) }
}

/** Logo and details of the repository the app is connected to. */
@Composable
fun ConnectedRepo(vm: MainViewModel, info: RepoInfo) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.primary, shape).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(info.avatarUrl, R.drawable.gh_repo, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(info.fullName.substringAfter('/'), fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(info.fullName.substringBefore('/'), color = muted, fontSize = 12.sp)
            info.description?.let { Text(it, fontSize = 12.sp, maxLines = 2) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Glyph(if (info.isPrivate) R.drawable.gh_lock else R.drawable.gh_globe, muted, 12.dp)
                Text(if (info.isPrivate) vm.t("خاص", "Private") else vm.t("عام", "Public"), color = muted, fontSize = 12.sp)
                Spacer(Modifier.width(6.dp))
                Glyph(R.drawable.gh_branch, muted, 12.dp)
                Text(info.defaultBranch, color = muted, fontSize = 12.sp, maxLines = 1)
                Spacer(Modifier.width(6.dp))
                Glyph(R.drawable.gh_star, muted, 12.dp)
                Text("${info.stars}", color = muted, fontSize = 12.sp)
            }
            info.language?.let { Text(it, color = muted, fontSize = 12.sp) }
        }
    }
}
