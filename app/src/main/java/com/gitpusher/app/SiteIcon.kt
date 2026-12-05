package com.gitpusher.app

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

private val client by lazy { OkHttpClient() }

/** The saved copy, or the site's icon fetched once. Null when offline or not an image. */
private fun fetchIcon(context: Context, domain: String): ImageBitmap? {
    val saved = File(context.filesDir, "icon-$domain")
    if (saved.isFile) BitmapFactory.decodeFile(saved.path)?.let { return it.asImageBitmap() }
    // Google's service gives a large PNG of a site's own icon; the site itself is the second choice.
    for (url in listOf("https://www.google.com/s2/favicons?domain=$domain&sz=128", "https://$domain/favicon.ico")) {
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { res ->
                val body = res.body
                if (res.isSuccessful && body != null && body.contentLength() < 500_000) {
                    val bytes = body.bytes()
                    val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    // A tiny image is the service's "no icon" placeholder.
                    if (image != null && image.width > 16) {
                        saved.writeBytes(bytes)
                        return image.asImageBitmap()
                    }
                }
            }
        } catch (e: Exception) {
            // Try the next source; [fallback] stays on screen meanwhile.
        }
    }
    return null
}

/** A website's own icon, with [fallback] until it is available. */
@Composable
fun SiteIcon(domain: String, description: String, modifier: Modifier, fallback: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val image by produceState<ImageBitmap?>(null, domain) { value = withContext(Dispatchers.IO) { fetchIcon(context, domain) } }
    val loaded = image
    if (loaded != null) Image(loaded, contentDescription = description, modifier = modifier) else fallback()
}
