package pl.mati.carlauncher.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Proste ładowanie obrazków z sieci (ikony i zrzuty w sklepie): pamięć + dysk, zmniejszanie do rozmiaru. */
object NetImages {
    private val mem = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val gate = Semaphore(4)

    suspend fun load(dir: File, url: String, maxPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = "$url@$maxPx"
        mem.get(key)?.let { return@withContext it.asImageBitmap() }
        try {
            val f = File(File(dir, "img").apply { mkdirs() }, url.hashCode().toUInt().toString(16) + ".bin")
            if (!f.exists() || f.length() == 0L) gate.withPermit {
                val c = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000; readTimeout = 20_000; instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "CarOS-Store")
                }
                try {
                    if (c.responseCode !in 200..299) return@withContext null
                    c.inputStream.use { i -> f.outputStream().use { i.copyTo(it) } }
                } finally {
                    c.disconnect()
                }
            }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (o.outWidth / (s * 2) >= maxPx && o.outHeight / (s * 2) >= maxPx) s *= 2
            val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return@withContext null
            mem.put(key, b)
            b.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
fun NetImage(url: String?, maxPx: Int, modifier: Modifier, scale: ContentScale = ContentScale.Crop, placeholder: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    var img by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) { if (url != null) img = NetImages.load(ctx.cacheDir, url, maxPx) }
    val b = img
    if (b != null) Image(b, null, modifier, contentScale = scale) else Box(modifier.background(CarColors.Card2)) { placeholder() }
}
