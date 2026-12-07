package me.sakib.prism

import android.graphics.Bitmap
import android.os.CancellationSignal
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class Pal(
    val bg: Color, val surface: Color, val surface2: Color, val text: Color, val sub: Color,
    val accent: Color, val onAccent: Color, val line: Color, val dark: Boolean,
) { val fav = Color(0xFFFF5D73); val danger = Color(0xFFFF5252); val ok = Color(0xFF3DDC97) }

val ACCENTS = listOf(Color(0xFF7C5CFF), Color(0xFF2E9BFF), Color(0xFF14C8A5), Color(0xFFFF8A3D), Color(0xFFFF4D8D), Color(0xFFC6D23A))
val LocalPal = staticCompositionLocalOf { palette(true, false, 0) }

fun palette(dark: Boolean, amoled: Boolean, accentIdx: Int): Pal {
    val a = ACCENTS[accentIdx.coerceIn(0, ACCENTS.lastIndex)]
    return if (dark) Pal(if (amoled) Color.Black else Color(0xFF0B0C0F), if (amoled) Color(0xFF0E0F12) else Color(0xFF15171C), if (amoled) Color(0xFF17181D) else Color(0xFF1E2128),
        Color(0xFFF2F3F7), Color(0xFF8F94A3), a, Color.White, Color(0xFF262A33), true)
    else Pal(Color(0xFFF6F6F9), Color.White, Color(0xFFECEDF2), Color(0xFF12141A), Color(0xFF6B7080), a, Color.White, Color(0xFFDDDFE6), false)
}

object T {
    val display = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
    val title = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
    val head = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp)
    val body = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal)
    val small = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium)
    val tiny = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun PrismTheme(content: @Composable () -> Unit) {
    val dark = when (Prefs.theme) { 1 -> false; 2, 3 -> true; else -> isSystemInDarkTheme() }
    val p = palette(dark, Prefs.theme == 3, Prefs.accent)
    val cs = if (dark) darkColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text, onBackground = p.text, surfaceContainer = p.surface, surfaceContainerHigh = p.surface2)
    else lightColorScheme(primary = p.accent, background = p.bg, surface = p.surface, onSurface = p.text, onBackground = p.text, surfaceContainer = p.surface, surfaceContainerHigh = p.surface2)
    CompositionLocalProvider(LocalPal provides p) { MaterialTheme(colorScheme = cs, content = content) }
}

object Thumbs {
    private val mem = (Runtime.getRuntime().maxMemory() / 6).toInt().coerceAtMost(160 * 1024 * 1024)
    private val cache = object : LruCache<Long, Bitmap>(mem) { override fun sizeOf(k: Long, v: Bitmap) = v.allocationByteCount }
    private val pool = Executors.newFixedThreadPool(4).asCoroutineDispatcher()
    fun key(id: Long, px: Int) = id * 8 + (when { px <= 160 -> 0; px <= 256 -> 1; px <= 384 -> 2; else -> 3 })
    fun peek(item: MediaItem, px: Int): Bitmap? = cache.get(key(item.id, px))
    suspend fun get(item: MediaItem, px: Int): Bitmap? {
        val k = key(item.id, px); cache.get(k)?.let { return it }
        return withContext(pool) {
            val sig = CancellationSignal()
            val h = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) sig.cancel() }
            try {
                val b = Lib.app.contentResolver.loadThumbnail(item.uri, Size(px, px), sig)
                cache.put(k, b); b
            } catch (e: Exception) { null } finally { h?.dispose() }
        }
    }
    fun bucketPx(px: Int) = when { px <= 160 -> 160; px <= 256 -> 256; px <= 384 -> 384; else -> 512 }
    fun clear() = cache.evictAll()
}
