package me.sakib.prism

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.AudioManager
import android.content.Context
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun Zoomable(modifier: Modifier = Modifier, onScale: (Float) -> Unit = {}, onTap: () -> Unit = {}, content: @Composable (Float, Float, Float) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var ox by remember { mutableFloatStateOf(0f) }
    var oy by remember { mutableFloatStateOf(0f) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val scope = rememberCoroutineScope()
    fun clamp(s: Float, x: Float, y: Float): Offset {
        val mx = size.width * (s - 1f) / 2f; val my = size.height * (s - 1f) / 2f
        return Offset(x.coerceIn(-mx, mx), y.coerceIn(-my, my))
    }
    LaunchedEffect(scale) { onScale(scale) }
    Box(modifier.onSizeChanged { size = it }
        .pointerInput(Unit) {
            detectTapGestures(onTap = { onTap() }, onDoubleTap = { pos ->
                val target = if (scale > 1.2f) 1f else 2.6f
                val c = Offset(size.width / 2f, size.height / 2f)
                val from = scale; val fx = ox; val fy = oy
                val tx = (c.x - pos.x) * (target - 1f); val ty = (c.y - pos.y) * (target - 1f)
                scope.launch { animate(0f, 1f, animationSpec = tween(260, easing = FastOutSlowInEasing)) { t, _ ->
                    val s = from + (target - from) * t
                    val o = clamp(s, fx + ((if (target == 1f) 0f else tx) - fx) * t, fy + ((if (target == 1f) 0f else ty) - fy) * t)
                    scale = s; ox = o.x; oy = o.y } }
            })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val ev = awaitPointerEvent()
                    val multi = ev.changes.size > 1
                    if (multi || scale > 1.01f) {
                        val z = ev.calculateZoom(); val pan = ev.calculatePan()
                        val ns = (scale * z).coerceIn(1f, 8f)
                        val c = ev.calculateCentroid(useCurrent = false)
                        val cx = if (c.isSpecified) c.x - size.width / 2f else 0f; val cy = if (c.isSpecified) c.y - size.height / 2f else 0f
                        val k = ns / scale
                        val o = clamp(ns, (ox - cx) * k + cx + pan.x, (oy - cy) * k + cy + pan.y)
                        scale = ns; ox = o.x; oy = o.y
                        if (ev.changes.any { it.positionChanged() }) ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
                if (scale < 1.02f) { scale = 1f; ox = 0f; oy = 0f }
            }
        }) { content(scale, ox, oy) }
}

private val Offset.isSpecified get() = x == x && y == y

@Composable
fun ImagePage(item: MediaItem, onTap: () -> Unit, onZoom: (Boolean) -> Unit) {
    var maxDim by remember(item.id) { mutableIntStateOf(2048) }
    var bmp by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    var anim by remember(item.id) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    val thumb = remember(item.id) { Thumbs.peek(item, 512) }
    LaunchedEffect(item.id, maxDim) {
        val r = withContext(Dispatchers.IO) {
            try {
                val src = ImageDecoder.createSource(Lib.app.contentResolver, item.uri)
                if (item.isGif || item.mime == "image/webp") {
                    val d = ImageDecoder.decodeDrawable(src)
                    if (d is AnimatedImageDrawable) return@withContext d
                    // static webp falls through to bitmap
                }
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(Lib.app.contentResolver, item.uri)) { dec, info, _ ->
                    val m = max(info.size.width, info.size.height)
                    if (m > maxDim) dec.setTargetSize(info.size.width * maxDim / m, info.size.height * maxDim / m)
                }
            } catch (e: Throwable) { Thumbs.get(item, 512) }
        }
        if (r is AnimatedImageDrawable) anim = r else if (r is Bitmap) bmp = r
    }
    Zoomable(Modifier.fillMaxSize(), onScale = { s -> onZoom(s > 1.01f); if (s > 1.8f && maxDim < 4096) maxDim = 4096 }, onTap = onTap) { s, ox, oy ->
        val m = Modifier.fillMaxSize().graphicsLayer { scaleX = s; scaleY = s; translationX = ox; translationY = oy }
        val a = anim
        if (a != null) {
            AndroidView(factory = { c -> ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageDrawable(a); (a as AnimatedImageDrawable).start() } }, modifier = m)
        } else {
            val b = bmp ?: thumb
            if (b != null) Image(remember(b) { b.asImageBitmap() }, null, m, contentScale = ContentScale.Fit)
        }
    }
}

private fun fmtTime(ms: Long): String = fmtDur(ms.coerceAtLeast(0))

@OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoPlayer(uri: android.net.Uri, autoplay: Boolean, modifier: Modifier = Modifier, bottomInset: androidx.compose.ui.unit.Dp = 0.dp, onChrome: (Boolean) -> Unit = {}) {
    val ctx = LocalContext.current; val p = pal(); val view = LocalView.current
    val scope = rememberCoroutineScope()
    val player = remember(uri) { ExoPlayer.Builder(ctx).build().apply { setMediaItem(androidx.media3.common.MediaItem.fromUri(uri)); prepare(); playWhenReady = autoplay } }
    var playing by remember { mutableStateOf(autoplay) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1f) }
    var loop by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var controls by remember { mutableStateOf(true) }
    var seeking by remember { mutableStateOf(false) }
    var hud by remember { mutableStateOf<String?>(null) }
    var speedMenu by remember { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(b: Boolean) { playing = b; view.keepScreenOn = b }
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED) { playing = false; controls = true } }
        }
        player.addListener(l)
        val ob = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle.addObserver(ob)
        onDispose { lifecycle.removeObserver(ob); player.removeListener(l); player.release(); view.keepScreenOn = false
            if (landscape) Ops.host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    LaunchedEffect(player) { while (true) { if (!seeking) { pos = player.currentPosition; dur = player.duration.coerceAtLeast(0) }; delay(200) } }
    LaunchedEffect(controls, playing) { onChrome(controls); if (controls && playing) { delay(3500); controls = false } }
    LaunchedEffect(hud) { if (hud != null) { delay(900); hud = null } }

    Box(modifier.background(Color.Black)
        .pointerInput(Unit) {
            detectTapGestures(onTap = { controls = !controls }, onDoubleTap = { o ->
                val w = size.width
                if (o.x < w / 3) { player.seekTo((player.currentPosition - 10000).coerceAtLeast(0)); hud = "−10 s" }
                else if (o.x > w * 2 / 3) { player.seekTo((player.currentPosition + 10000).coerceAtMost(player.duration)); hud = "+10 s" }
                else { if (player.isPlaying) player.pause() else player.play() }
            })
        }
        .pointerInput(Unit) {
            var left = true
            detectVerticalDragGestures(onDragStart = { left = it.x < size.width / 2 }, onVerticalDrag = { c, dy ->
                c.consume()
                if (left) {
                    val w = Ops.host.window; val lp = w.attributes
                    val cur = if (lp.screenBrightness < 0) 0.5f else lp.screenBrightness
                    lp.screenBrightness = (cur - dy / 900f).coerceIn(0.02f, 1f); w.attributes = lp
                    hud = "Brightness ${(lp.screenBrightness * 100).roundToInt()}%"
                } else {
                    val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC); val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val nv = (cur - dy / 60f).roundToInt().coerceIn(0, mx)
                    if (nv != cur) am.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0)
                    hud = "Volume ${nv * 100 / mx}%"
                }
            })
        }) {
        AndroidView(factory = { c -> PlayerView(c).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; this.player = player
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) } }, modifier = Modifier.fillMaxSize())
        AnimatedVisibility(controls, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(50)).background(Color(0x88000000)).clickable { if (player.isPlaying) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }, Alignment.Center) {
                Ic(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", Color.White, 40.dp)
            }
        }
        hud?.let { Text(it, style = T.head, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 110.dp).clip(RoundedCornerShape(50)).background(Color(0xAA000000)).padding(horizontal = 16.dp, vertical = 8.dp)) }
        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(GradScrimUp).padding(bottom = bottomInset).padding(horizontal = 16.dp, vertical = 6.dp)) {
                Slider(value = if (dur > 0) (pos.toFloat() / dur) else 0f, onValueChange = { seeking = true; pos = (it * dur).toLong() },
                    onValueChangeFinished = { player.seekTo(pos); seeking = false },
                    colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = Color(0x55FFFFFF)))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${fmtTime(pos)} / ${fmtTime(dur)}", style = T.small, color = Color.White, modifier = Modifier.weight(1f))
                    Box {
                        Chip("${if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()}×", false, Icons.Rounded.Speed) { speedMenu = true }
                        DropdownMenu(speedMenu, { speedMenu = false }, containerColor = p.surface2) {
                            listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s -> DropdownMenuItem({ Text("${s}×", color = if (s == speed) p.accent else p.text) }, { speed = s; player.setPlaybackSpeed(s); speedMenu = false }) }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    IconBtn(Icons.Rounded.Repeat, "Loop", { loop = !loop; player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }, if (loop) p.accent else Color.White)
                    IconBtn(if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "Mute", { muted = !muted; player.volume = if (muted) 0f else 1f }, Color.White)
                    IconBtn(Icons.Rounded.ScreenRotation, "Rotate", { landscape = !landscape; Ops.host.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }, Color.White)
                }
            }
        }
    }
}

@Composable
fun ViewerScreen(r: Route.Viewer) {
    val p = pal(); val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(r.list) }
    val pager = rememberPagerState(r.index.coerceIn(0, (r.list.size - 1).coerceAtLeast(0))) { items.size }
    var chrome by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var vidChrome by remember { mutableStateOf(true) }
    val open = remember { Animatable(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var info by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var dlg by remember { mutableStateOf<String?>(null) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { open.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
    fun close() { if (closing) return; closing = true; scope.launch { animate(dragY, 0f, animationSpec = tween(120)) { v, _ -> dragY = v }; open.animateTo(0f, tween(230)); Nav.pop() } }
    BackHandler { if (info) info = false else close() }
    if (items.isEmpty()) { LaunchedEffect(Unit) { Nav.pop() }; return }
    val cur = items.getOrNull(pager.currentPage) ?: items.last()
    val isFav = cur.id in Lib.favs
    // keep the global list in sync after deletes made elsewhere
    LaunchedEffect(Lib.items.size, Lib.trash.size) {
        val live = (Lib.items.asSequence() + Lib.trash.asSequence()).map { it.id }.toHashSet()
        if (live.isNotEmpty()) { val n = items.filter { it.id in live }; if (n.size != items.size) items = n }
    }
    fun removeCurrent() { val i = pager.currentPage; val n = items.toMutableList(); if (i in n.indices) n.removeAt(i); items = n }

    Box(Modifier.fillMaxSize()) {
        val dim = (1f - abs(dragY) / 900f).coerceIn(0f, 1f)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = open.value * dim)))
        Box(Modifier.fillMaxSize()
            .graphicsLayer {
                val pr = open.value; val o = r.origin
                if (o != null && pr < 1f) {
                    val s = (o.width / size.width) + (1f - o.width / size.width) * pr
                    scaleX = s; scaleY = s
                    translationX = (o.center.x - size.width / 2f) * (1f - pr); translationY = (o.center.y - size.height / 2f) * (1f - pr)
                    alpha = (pr * 2f).coerceIn(0f, 1f)
                } else if (o == null) { alpha = pr; val s = 0.92f + 0.08f * pr; scaleX = s; scaleY = s }
                if (dragY != 0f) { translationY += dragY; val s2 = 1f - abs(dragY) / 3000f; scaleX *= s2; scaleY *= s2 }
            }
            .pointerInput(zoomed, cur.video) {
                if (!zoomed && !cur.video) detectVerticalDragGestures(
                    onDragEnd = { if (abs(dragY) > 220f) scope.launch { animate(dragY, if (dragY > 0) 1600f else -1600f, animationSpec = tween(180)) { v, _ -> dragY = v }; Nav.pop() } else scope.launch { animate(dragY, 0f) { v, _ -> dragY = v } } },
                    onDragCancel = { scope.launch { animate(dragY, 0f) { v, _ -> dragY = v } } },
                    onVerticalDrag = { c, dy -> c.consume(); dragY += dy })
            }
        ) {
            HorizontalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, beyondViewportPageCount = 1, key = { items.getOrNull(it)?.id ?: it }) { i ->
                val it = items.getOrNull(i) ?: return@HorizontalPager
                if (it.video) {
                    if (pager.currentPage == i) VideoPlayer(it.uri, true, Modifier.fillMaxSize(), bottomInset = 84.dp + 0.dp, onChrome = { c -> vidChrome = c })
                    else Box(Modifier.fillMaxSize()) { Thumb(it, 512, Modifier.fillMaxSize(), crop = false) }
                } else ImagePage(it, onTap = { chrome = !chrome }, onZoom = { z -> if (i == pager.currentPage) zoomed = z })
            }
        }
        val showTop = (if (cur.video) vidChrome else chrome) && open.value > 0.9f
        val showBottom = chrome && open.value > 0.9f || (cur.video && vidChrome && open.value > 0.9f)
        AnimatedVisibility(showTop, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().background(GradScrim).statusBarsPadding().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { close() }, Color.White)
                Column(Modifier.weight(1f)) {
                    Text(Dt.dayLabel(cur.date), style = T.head, color = Color.White, maxLines = 1)
                    Text("${Dt.full(cur.date).substringAfter("· ")}  ·  ${pager.currentPage + 1} / ${items.size}", style = T.small, color = Color(0xCCFFFFFF), maxLines = 1)
                }
                if (!r.trashMode) IconBtn(if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite", { Lib.toggleFav(listOf(cur.id), !isFav) }, if (isFav) p.fav else Color.White)
            }
        }
        AnimatedVisibility(showBottom, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().background(GradScrimUp).navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                if (r.trashMode) {
                    VAct(Icons.Rounded.RestoreFromTrash, "Restore") { Ops.trash(listOf(cur), false) { ok -> if (ok) removeCurrent() } }
                    VAct(Icons.Rounded.Info, "Info") { info = true }
                    VAct(Icons.Rounded.DeleteForever, "Delete") { dlg = "forever" }
                } else {
                    VAct(Icons.Rounded.Share, "Share") { Ops.share(listOf(cur)) }
                    if (!cur.video) VAct(Icons.Rounded.Tune, "Edit") { Nav.push(Route.Editor(cur)) }
                    VAct(Icons.Rounded.Info, "Info") { info = true }
                    VAct(Icons.Rounded.Delete, "Delete") { Ops.trash(listOf(cur)) { ok -> if (ok) removeCurrent() } }
                    Box {
                        VAct(Icons.Rounded.MoreHoriz, "More") { more = true }
                        DropdownMenu(more, { more = false }, containerColor = p.surface2) {
                            DropdownMenuItem({ Text("Slideshow", color = p.text) }, { more = false; Nav.push(Route.Slideshow(items, pager.currentPage)) })
                            if (!cur.video) DropdownMenuItem({ Text("Set as wallpaper…", color = p.text) }, { more = false; Ops.wallpaper(cur) })
                            DropdownMenuItem({ Text("Open with…", color = p.text) }, { more = false; Ops.openWith(cur) })
                            DropdownMenuItem({ Text("Rename", color = p.text) }, { more = false; dlg = "rename" })
                            DropdownMenuItem({ Text("Move to album", color = p.text) }, { more = false; dlg = "move" })
                            DropdownMenuItem({ Text("Copy to album", color = p.text) }, { more = false; dlg = "copy" })
                            DropdownMenuItem({ Text("Hide in Vault", color = p.text) }, { more = false; dlg = "vault" })
                            if (!cur.video) DropdownMenuItem({ Text("Share without location", color = p.text) }, { more = false; Ops.share(listOf(cur), true) })
                            if (!cur.video) DropdownMenuItem({ Text("Remove location from file", color = p.text) }, { more = false; Ops.removeLocation(listOf(cur)) })
                        }
                    }
                }
            }
        }
        when (dlg) {
            "rename" -> InputDialog("Rename", cur.name.substringBeforeLast('.'), "Name", "Rename", { dlg = null }) { Ops.rename(listOf(cur), it) }
            "move" -> AlbumPicker("Move to…", { dlg = null }) { n, rel -> Ops.move(listOf(cur), n, rel) }
            "copy" -> AlbumPicker("Copy to…", { dlg = null }) { n, rel -> Ops.copy(listOf(cur), n, rel) }
            "vault" -> VaultHide(listOf(cur), { dlg = null }) { removeCurrent() }
            "forever" -> ConfirmDialog("Delete permanently?", "This cannot be undone.", "Delete", true, { dlg = null }) { Ops.deleteForever(listOf(cur)) { ok -> if (ok) removeCurrent() } }
        }
        if (info) InfoSheet(cur) { info = false }
    }
}

@Composable
private fun VAct(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ic(icon, label, Color.White, 24.dp); Text(label, style = T.tiny, color = Color(0xCCFFFFFF))
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun InfoSheet(item: MediaItem, onDismiss: () -> Unit) {
    val p = pal()
    val exif by produceState<Map<String, String>>(emptyMap(), item.id) {
        value = withContext(Dispatchers.IO) {
            val m = LinkedHashMap<String, String>()
            if (!item.video) try {
                val u = try { android.provider.MediaStore.setRequireOriginal(item.uri) } catch (e: Exception) { item.uri }
                val s = try { Lib.app.contentResolver.openInputStream(u) } catch (e: SecurityException) { Lib.app.contentResolver.openInputStream(item.uri) }
                s?.use { st ->
                    val e = ExifInterface(st)
                    val mk = listOfNotNull(e.getAttribute(ExifInterface.TAG_MAKE), e.getAttribute(ExifInterface.TAG_MODEL)).joinToString(" ")
                    if (mk.isNotBlank()) m["Camera"] = mk
                    e.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { m["Aperture"] = "f/$it" }
                    e.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.let { v -> m["Shutter"] = v.toDoubleOrNull()?.let { d -> if (d < 1) "1/${(1 / d).roundToInt()} s" else "$d s" } ?: v }
                    e.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { m["ISO"] = it }
                    e.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { v -> m["Focal length"] = (v.split("/").let { a -> if (a.size == 2) a[0].toDouble() / a[1].toDouble() else v.toDoubleOrNull() ?: 0.0 }).roundToInt().toString() + " mm" }
                    e.getAttribute(ExifInterface.TAG_LENS_MODEL)?.let { m["Lens"] = it }
                    e.getAttribute(ExifInterface.TAG_SOFTWARE)?.let { m["Software"] = it }
                    e.getAttribute(ExifInterface.TAG_FLASH)?.let { m["Flash"] = if (it == "0" || it == "16") "Off" else "Fired/Auto ($it)" }
                    e.latLong?.let { m["Location"] = "%.5f, %.5f".format(it[0], it[1]) }
                    e.getAltitude(Double.NaN).takeIf { !it.isNaN() }?.let { m["Altitude"] = "${it.roundToInt()} m" }
                }
            } catch (e: Exception) { }
            m
        }
    }
    var tags by remember(item.id, Lib.rev) { mutableStateOf(Lib.tags(item.id)) }
    var addTag by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = p.surface, contentColor = p.text) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 36.dp)) {
            Text(item.name, style = T.title, color = p.text)
            Text(Dt.full(item.date), style = T.body, color = p.sub, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
            val rows = ArrayList<Pair<String, String>>()
            if (item.w > 0) rows.add("Resolution" to "${item.w} × ${item.h}  (${"%.1f".format(item.w.toLong() * item.h / 1_000_000.0)} MP)")
            rows.add("Size" to fmtSize(item.size)); rows.add("Type" to item.mime)
            if (item.video) rows.add("Duration" to fmtDur(item.dur))
            rows.add("Folder" to item.path.trimEnd('/'))
            rows.add("Added" to Dt.full(item.added))
            for ((k, v) in exif) rows.add(k to v)
            for ((k, v) in rows) Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                Text(k, style = T.small, color = p.sub, modifier = Modifier.width(110.dp)); Text(v, style = T.body, color = p.text, modifier = Modifier.weight(1f))
            }
            if (exif.containsKey("Location")) Text("This photo contains GPS location. Use More → Share without location when sending it.", style = T.small, color = p.accent, modifier = Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(14.dp))
            Text("Tags", style = T.head, color = p.sub)
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tags.forEach { t -> Chip("#$t", true, null) { Lib.delTag(item.id, t); tags = Lib.tags(item.id) } }
                Chip("Add tag", false, Icons.Rounded.Add) { addTag = true }
            }
        }
    }
    if (addTag) InputDialog("Add tag", "", "e.g. family, receipt, trip", "Add", { addTag = false }) { Lib.addTag(item.id, it); tags = Lib.tags(item.id) }
}
