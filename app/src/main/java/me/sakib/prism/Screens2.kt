package me.sakib.prism

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Paint
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.*

// ---------- Clean-up hub ----------
@Composable
fun CleanupScreen() {
    val p = pal()
    val large = remember(Lib.items) { Lib.items.filter { it.isLarge } }
    val shots = remember(Lib.items) { Lib.items.filter { it.isScreenshot } }
    val oldShots = remember(shots) { shots.filter { System.currentTimeMillis() - it.date > 90L * 86400000 } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 30.dp)) {
        Header("Clean up", "Nothing is deleted without your OK — items go to Trash first", { Nav.pop() })
        if (Scan.running) Column(Modifier.padding(20.dp)) {
            Text(Scan.phase + "…", style = T.head, color = p.text)
            LinearProgressIndicator(progress = { if (Scan.total == 0) 0f else Scan.progress.toFloat() / Scan.total }, Modifier.fillMaxWidth().padding(top = 10.dp), color = p.accent, trackColor = p.surface2)
            Text("${Scan.progress} / ${Scan.total}", style = T.small, color = p.sub, modifier = Modifier.padding(top = 6.dp))
        } else Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { Chip(if (Scan.done) "Scan again" else "Scan for duplicates & similar", true, Icons.Rounded.Radar) { Scan.start() } }
        RowItem(Icons.Rounded.ContentCopy, "Exact duplicates", if (Scan.done) "${Scan.exact.size} groups · ${fmtSize(Scan.exact.sumOf { g -> g.drop(1).sumOf { it.size } })} can be freed" else "Run a scan first", Color(0xFFFF4D8D), { Nav.push(Route.Duplicates) })
        RowItem(Icons.Rounded.Collections, "Similar photos & bursts", if (Scan.done) "${Scan.similar.size} groups of near-identical shots" else "Run a scan first", Color(0xFFFF8A3D), { Nav.push(Route.Similar) })
        RowItem(Icons.Rounded.Storage, "Large files", "${large.size} files ≥ 50 MB · ${fmtSize(large.sumOf { it.size })}", Color(0xFF2E9BFF), { Nav.push(Route.Coll("large", "Large files", large.sortedByDescending { it.size })) })
        RowItem(Icons.Rounded.Screenshot, "Old screenshots", "${oldShots.size} older than 90 days · ${fmtSize(oldShots.sumOf { it.size })}", Color(0xFF14C8A5), { Nav.push(Route.Coll("static-shots", "Old screenshots", oldShots)) })
        RowItem(Icons.Rounded.PieChart, "Storage insight", "What takes the space: by type, album, year", p.accent, { Nav.push(Route.Storage) })
    }
}

@Composable
fun DuplicatesScreen(similar: Boolean) {
    val p = pal()
    val raw = if (similar) Scan.similar else Scan.exact
    val ids = remember(Lib.items) { Lib.items.asSequence().map { it.id }.toHashSet() }
    val groups = remember(raw, ids) { raw.map { g -> g.filter { it.id in ids } }.filter { it.size > 1 } }
    var ask by remember { mutableStateOf(false) }
    val extras = remember(groups) { groups.flatMap { it.drop(1) } }
    Column(Modifier.fillMaxSize()) {
        Header(if (similar) "Similar photos" else "Exact duplicates", "${groups.size} groups · ${extras.size} extras · ${fmtSize(extras.sumOf { it.size })}", { Nav.pop() }, {
            if (extras.isNotEmpty()) IconBtn(Icons.Rounded.AutoDelete, "Trash all extras", { ask = true }, p.danger)
        })
        if (!Scan.done) Empty(Icons.Rounded.Radar, "Scan needed", "Go back and tap “Scan for duplicates & similar”.")
        else if (groups.isEmpty()) Empty(Icons.Rounded.CheckCircle, "All clean", "No ${if (similar) "similar photos" else "duplicates"} found.")
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
            items(groups.size, key = { groups[it][0].id }) { gi ->
                val g = groups[gi]
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(20.dp)).background(p.surface).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${g.size} copies · ${Dt.dayLabel(g[0].date)}", style = T.head, color = p.text, modifier = Modifier.weight(1f))
                        Chip("Trash extras", false, Icons.Rounded.Delete) { Ops.trash(g.drop(1)) }
                    }
                    LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(g.size) { i ->
                            val it = g[i]
                            Column(Modifier.width(112.dp).clickable { Nav.open(g, i, null) }) {
                                Box { Thumb(it, 256, Modifier.size(112.dp).clip(RoundedCornerShape(14.dp)))
                                    if (i == 0) Text("BEST", style = T.tiny, color = p.onAccent, modifier = Modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(p.accent).padding(horizontal = 6.dp, vertical = 2.dp)) }
                                Text("${it.w}×${it.h}", style = T.tiny, color = p.sub, modifier = Modifier.padding(top = 4.dp)); Text(fmtSize(it.size), style = T.tiny, color = p.sub)
                            }
                        }
                    }
                }
            }
        }
    }
    if (ask) ConfirmDialog("Move extras to Trash?", "${extras.size} extra copies (${fmtSize(extras.sumOf { it.size })}) go to Trash. The best copy of each group is kept. You can restore for 30 days.", "Move to Trash", true, { ask = false }) { Ops.trash(extras) }
}

@Composable
fun StorageScreen() {
    val p = pal()
    val total = Lib.items.sumOf { it.size }.coerceAtLeast(1)
    val types = remember(Lib.items) { Analyze.byType() }
    val albums = remember(Lib.items) { Analyze.byAlbum() }
    val years = remember(Lib.items) { Analyze.byYear() }
    val top = remember(Lib.items) { Lib.items.sortedByDescending { it.size }.take(30) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
        Header("Storage insight", "${fmtSize(total)} in ${Lib.items.size} items", { Nav.pop() })
        Block("By type", types, total, listOf(p.accent, Color(0xFF2E9BFF), Color(0xFF14C8A5), Color(0xFFFF8A3D)))
        Block("By album", albums, total, listOf(p.accent))
        Block("By year", years, total, listOf(Color(0xFFFF4D8D)))
        SectionTitle("Biggest files")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(top.size) { i -> val it = top[i]
                Column(Modifier.width(110.dp).clickable { Nav.open(top, i, null) }) { Thumb(it, 256, Modifier.size(110.dp).clip(RoundedCornerShape(14.dp))); Text(fmtSize(it.size), style = T.small, color = p.text, modifier = Modifier.padding(top = 4.dp)) }
            }
        }
    }
}

@Composable
private fun Block(title: String, rows: List<Analyze.Stat>, total: Long, colors: List<Color>) {
    val p = pal()
    SectionTitle(title)
    Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp)).background(p.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEachIndexed { i, s ->
            Column {
                Row { Text(s.label, style = T.body, color = p.text, modifier = Modifier.weight(1f)); Text("${s.count} · ${fmtSize(s.bytes)}", style = T.small, color = p.sub) }
                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(p.surface2)) {
                    Box(Modifier.fillMaxWidth((s.bytes.toFloat() / total).coerceIn(0.01f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(colors[i % colors.size]))
                }
            }
        }
    }
}

// ---------- Places & Map ----------
@Composable
fun PlacesScreen() {
    val p = pal(); var rename by remember { mutableStateOf<Analyze.Place?>(null) }
    val pl = remember(Lib.items, Lib.meta.size, Lib.rev) { Analyze.places() }
    Column(Modifier.fillMaxSize()) {
        Header("Places", "${pl.size} locations from photo GPS", { Nav.pop() }, { IconBtn(Icons.Rounded.Map, "Map", { Nav.push(Route.Map) }) })
        if (pl.isEmpty()) Empty(Icons.Rounded.LocationOff, "No locations yet", "Photos with GPS data appear here. Indexing runs in the background after first launch.")
        else LazyColumn(contentPadding = PaddingValues(bottom = 30.dp)) {
            items(pl, key = { it.key }) { pp ->
                Row(Modifier.fillMaxWidth().clickable { Nav.push(Route.Coll("static-place", pp.name, pp.items)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumb(pp.items[0], 256, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Text(pp.name, style = T.head.copy(fontSize = 16.sp), color = p.text); Text("${pp.items.size} items", style = T.small, color = p.sub) }
                    IconBtn(Icons.Rounded.Edit, "Rename place", { rename = pp }, p.sub)
                }
            }
        }
    }
    rename?.let { pp -> InputDialog("Name this place", Lib.placeName(pp.key) ?: "", "e.g. Home, Cox's Bazar", "Save", { rename = null }) { Lib.setPlaceName(pp.key, it) } }
}

private val LANDS: List<List<Pair<Double, Double>>> = listOf(
    // lat, lon polygons (very rough continents, only for orientation)
    listOf(72.0 to -165.0, 70.0 to -140.0, 69.0 to -110.0, 73.0 to -95.0, 68.0 to -80.0, 60.0 to -65.0, 52.0 to -56.0, 45.0 to -60.0, 41.0 to -70.0, 35.0 to -76.0, 28.0 to -81.0, 25.0 to -80.0, 30.0 to -88.0, 26.0 to -97.0, 20.0 to -97.0, 15.0 to -92.0, 9.0 to -80.0, 15.0 to -105.0, 23.0 to -110.0, 32.0 to -117.0, 40.0 to -124.0, 48.0 to -125.0, 58.0 to -137.0, 60.0 to -148.0, 55.0 to -160.0, 62.0 to -165.0),
    listOf(12.0 to -72.0, 10.0 to -62.0, 5.0 to -52.0, -5.0 to -35.0, -13.0 to -39.0, -23.0 to -42.0, -34.0 to -53.0, -41.0 to -62.0, -52.0 to -69.0, -54.0 to -72.0, -46.0 to -75.0, -30.0 to -71.0, -15.0 to -76.0, -5.0 to -81.0, 4.0 to -78.0, 9.0 to -77.0),
    listOf(36.0 to -9.0, 43.0 to -9.0, 48.0 to -5.0, 51.0 to 2.0, 55.0 to 8.0, 58.0 to 6.0, 63.0 to 8.0, 71.0 to 25.0, 70.0 to 40.0, 73.0 to 80.0, 76.0 to 105.0, 72.0 to 130.0, 70.0 to 160.0, 66.0 to 180.0, 60.0 to 163.0, 52.0 to 156.0, 55.0 to 137.0, 45.0 to 135.0, 40.0 to 122.0, 30.0 to 122.0, 22.0 to 114.0, 10.0 to 107.0, 10.0 to 99.0, 1.0 to 103.0, 16.0 to 95.0, 22.0 to 91.0, 15.0 to 80.0, 8.0 to 77.0, 21.0 to 72.0, 25.0 to 62.0, 22.0 to 59.0, 12.0 to 45.0, 28.0 to 34.0, 36.0 to 36.0, 40.0 to 27.0, 38.0 to 22.0, 44.0 to 14.0, 41.0 to 3.0),
    listOf(35.0 to -6.0, 37.0 to 10.0, 31.0 to 32.0, 20.0 to 38.0, 12.0 to 44.0, 11.0 to 51.0, -2.0 to 42.0, -15.0 to 40.0, -26.0 to 33.0, -34.0 to 20.0, -22.0 to 14.0, -5.0 to 12.0, 4.0 to 9.0, 5.0 to -8.0, 15.0 to -17.0, 28.0 to -13.0),
    listOf(-11.0 to 131.0, -12.0 to 142.0, -19.0 to 147.0, -28.0 to 154.0, -38.0 to 148.0, -35.0 to 137.0, -34.0 to 115.0, -22.0 to 114.0, -14.0 to 126.0),
    listOf(60.0 to -73.0, 70.0 to -55.0, 83.0 to -35.0, 80.0 to -18.0, 70.0 to -22.0, 62.0 to -42.0),
    listOf(-70.0 to -180.0, -66.0 to -120.0, -72.0 to -60.0, -68.0 to 0.0, -66.0 to 70.0, -68.0 to 140.0, -72.0 to 180.0, -90.0 to 180.0, -90.0 to -180.0),
)

@Composable
fun MapScreen() {
    val p = pal()
    val pts = remember(Lib.items, Lib.meta.size) { Lib.items.mapNotNull { it -> Lib.meta[it.id]?.takeIf { m -> m.hasGps && !(m.lat == 0.0 && m.lon == 0.0) }?.let { m -> Triple(it, m.lat, m.lon) } } }
    var vsz by remember { mutableStateOf(IntSize(1, 1)) }
    var zoom by remember { mutableFloatStateOf(1f) }     // world widths per view width
    var cx by remember { mutableFloatStateOf(0.5f) }
    var cy by remember { mutableFloatStateOf(0.45f) }
    var fitted by remember { mutableStateOf(false) }
    fun wx(lon: Double) = ((lon + 180) / 360).toFloat()
    fun wy(lat: Double) = ((90 - lat) / 180).toFloat()
    fun fit() {
        if (pts.isEmpty()) return
        val minX = pts.minOf { wx(it.third) }; val maxX = pts.maxOf { wx(it.third) }; val minY = pts.minOf { wy(it.second) }; val maxY = pts.maxOf { wy(it.second) }
        cx = (minX + maxX) / 2; cy = (minY + maxY) / 2
        val spanX = (maxX - minX).coerceAtLeast(0.002f) * 1.4f; val spanY = (maxY - minY).coerceAtLeast(0.002f) * 1.4f
        val aspect = vsz.height.toFloat() / vsz.width
        zoom = (1f / max(spanX, spanY / (aspect * 2f))).coerceIn(1f, 600f) // world is 2:1 (360x180)
    }
    LaunchedEffect(pts.size, vsz) { if (!fitted && pts.isNotEmpty() && vsz.width > 10) { fit(); fitted = true } }
    var sel by remember { mutableStateOf<List<MediaItem>?>(null) }
    var clusters by remember { mutableStateOf<List<Triple<Offset, List<MediaItem>, Float>>>(emptyList()) }
    Column(Modifier.fillMaxSize()) {
        Header("Map", "${pts.size} photos with location · offline, no map data downloaded", { Nav.pop() }, { IconBtn(Icons.Rounded.FitScreen, "Fit all", { fit() }) })
        Box(Modifier.weight(1f).fillMaxWidth().background(if (p.dark) Color(0xFF0E1A2B) else Color(0xFFD9E8F5)).onSizeChanged { vsz = it }
            .pointerInput(Unit) { detectTransformGestures { c, pan, z, _ ->
                val w = vsz.width.toFloat(); val ppw = w * zoom
                val nz = (zoom * z).coerceIn(1f, 2000f)
                cx -= pan.x / ppw; cy -= pan.y / (ppw / 2f)
                // keep the touched point stable while zooming
                val k = nz / zoom; val fx = (c.x - w / 2) / ppw; val fy = (c.y - vsz.height / 2) / (ppw / 2f)
                cx += fx * (1 - 1 / k); cy += fy * (1 - 1 / k)
                zoom = nz; cx = cx.coerceIn(0f, 1f); cy = cy.coerceIn(0f, 1f)
            } }
            .pointerInput(clusters) { detectTapGestures(onTap = { o ->
                val hit = clusters.minByOrNull { (it.first - o).getDistance() }
                if (hit != null && (hit.first - o).getDistance() < hit.third + 24f) sel = hit.second
            }, onDoubleTap = { zoom = (zoom * 2f).coerceAtMost(2000f) }) }) {
            val land = if (p.dark) Color(0xFF1C2B3F) else Color(0xFFF1F0E8); val grid = if (p.dark) Color(0x22FFFFFF) else Color(0x22000000)
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width; val h = size.height; val ppw = w * zoom
                fun sx(wxv: Float) = w / 2 + (wxv - cx) * ppw
                fun sy(wyv: Float) = h / 2 + (wyv - cy) * (ppw / 2f)
                // land
                for (poly in LANDS) { val path = Path(); poly.forEachIndexed { i, (la, lo) -> val x = sx(wx(lo)); val y = sy(wy(la)); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close(); drawPath(path, land, style = Fill) }
                // graticule
                val step = when { zoom < 3 -> 30.0; zoom < 8 -> 10.0; zoom < 30 -> 5.0; zoom < 120 -> 1.0; zoom < 600 -> 0.25; else -> 0.05 }
                val paint = Paint().apply { color = if (p.dark) 0x66FFFFFF else 0x66000000; textSize = 26f; isAntiAlias = true }
                var lon = -180.0; while (lon <= 180.0) { val x = sx(wx(lon)); if (x in 0f..w) { drawLine(grid, Offset(x, 0f), Offset(x, h)); drawContext.canvas.nativeCanvas.drawText("%.2f°".format(lon).trimEnd('0').trimEnd('.') + "°".let { "" }, x + 4, h - 8, paint) }; lon += step }
                var lat = -90.0; while (lat <= 90.0) { val y = sy(wy(lat)); if (y in 0f..h) { drawLine(grid, Offset(0f, y), Offset(w, y)); drawContext.canvas.nativeCanvas.drawText("%.2f°".format(lat).trimEnd('0').trimEnd('.'), 6f, y - 4, paint) }; lat += step }
                // clusters in screen space
                val cell = 90f; val m = HashMap<Long, MutableList<Triple<MediaItem, Float, Float>>>()
                for ((it, la, lo) in pts) { val x = sx(wx(lo)); val y = sy(wy(la)); if (x < -cell || x > w + cell || y < -cell || y > h + cell) continue
                    m.getOrPut(((x / cell).toInt().toLong() shl 20) xor (y / cell).toInt().toLong()) { ArrayList() }.add(Triple(it, x, y)) }
                val cl = ArrayList<Triple<Offset, List<MediaItem>, Float>>()
                val tp = Paint().apply { color = android.graphics.Color.WHITE; textSize = 30f; textAlign = Paint.Align.CENTER; isFakeBoldText = true; isAntiAlias = true }
                for ((_, l) in m) {
                    val ax = l.map { it.second }.average().toFloat(); val ay = l.map { it.third }.average().toFloat()
                    val r = (18f + sqrt(l.size.toFloat()) * 5f).coerceAtMost(64f)
                    drawCircle(p.accent.copy(alpha = 0.28f), r + 10f, Offset(ax, ay)); drawCircle(p.accent, r, Offset(ax, ay)); drawCircle(Color.White, r, Offset(ax, ay), style = Stroke(3f))
                    drawContext.canvas.nativeCanvas.drawText(if (l.size > 999) "${l.size / 1000}k" else "${l.size}", ax, ay + 10f, tp)
                    cl.add(Triple(Offset(ax, ay), l.map { it.first }, r))
                }
                if (cl.size != clusters.size || cl.sumOf { it.second.size } != clusters.sumOf { it.second.size }) clusters = cl else clusters = cl
            }
        }
    }
    sel?.let { l ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { sel = null }, containerColor = p.surface2, title = { Text("${l.size} photos here", color = p.text, style = T.title) },
            text = { Text("Open them as a collection?", color = p.sub) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { Nav.push(Route.Coll("static-map", "Map selection", l)); sel = null }) { Text("Open", color = p.accent) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { sel = null }) { Text("Close", color = p.sub) } })
    }
}

// ---------- Memories ----------
@Composable
fun MemoriesScreen() {
    val p = pal()
    val mem = remember(Lib.items, Lib.meta.size) { Analyze.memories() }
    Column(Modifier.fillMaxSize()) {
        Header("Memories", "Auto-made on your phone from dates and places", { Nav.pop() })
        if (mem.isEmpty()) Empty(Icons.Rounded.AutoAwesome, "No memories yet", "As your library grows, highlights appear here.")
        else LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 30.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(mem, key = { it.id }) { m ->
                Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(24.dp)).clickable { Nav.push(Route.Coll("static-mem", m.title, m.items)) }) {
                    Thumb(m.items[m.items.size / 2], 512, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
                    Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) { Text(m.title, style = T.title, color = Color.White); Text(m.sub, style = T.small, color = Color(0xCCFFFFFF)) }
                    Box(Modifier.align(Alignment.TopEnd).padding(10.dp)) { IconBtn(Icons.Rounded.PlayArrow, "Play", { Nav.push(Route.Slideshow(m.items, 0)) }, Color.White, Color(0x66000000)) }
                }
            }
        }
    }
}

// ---------- Slideshow ----------
@Composable
fun SlideshowScreen(r: Route.Slideshow) {
    val p = pal(); val view = LocalView.current
    val list = remember(r) { if (Prefs.slideShuffle) r.list.shuffled() else r.list }
    var i by remember { mutableIntStateOf(r.start.coerceIn(0, (list.size - 1).coerceAtLeast(0))) }
    var playing by remember { mutableStateOf(true) }
    var ui by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
    LaunchedEffect(i, playing) { if (playing && list.size > 1) { delay(Prefs.slideSecs * 1000L); i = (i + 1) % list.size } }
    LaunchedEffect(ui, playing) { if (ui && playing) { delay(2500); ui = false } }
    if (list.isEmpty()) { LaunchedEffect(Unit) { Nav.pop() }; return }
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures(onTap = { ui = !ui }) }) {
        Crossfade(i, animationSpec = androidx.compose.animation.core.tween(700), label = "slide") { idx ->
            val it = list[idx]
            var bmp by remember(it.id) { mutableStateOf<Bitmap?>(Thumbs.peek(it, 512)) }
            LaunchedEffect(it.id) {
                bmp = withContext(Dispatchers.IO) {
                    try { if (it.video) Thumbs.get(it, 512) else ImageDecoder.decodeBitmap(ImageDecoder.createSource(Lib.app.contentResolver, it.uri)) { d, info, _ ->
                        val m = max(info.size.width, info.size.height); if (m > 2048) d.setTargetSize(info.size.width * 2048 / m, info.size.height * 2048 / m) } } catch (e: Throwable) { null }
                } ?: bmp
            }
            bmp?.let { b -> Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        if (ui) Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(GradScrim).statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Close", { Nav.pop() }, Color.White)
                Text("${i + 1} / ${list.size}", style = T.head, color = Color.White, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().background(GradScrimUp).navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.Rounded.SkipPrevious, "Previous", { i = (i - 1 + list.size) % list.size }, Color.White)
                IconBtn(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", { playing = !playing }, Color.White, Color(0x55FFFFFF), 56.dp)
                IconBtn(Icons.Rounded.SkipNext, "Next", { i = (i + 1) % list.size }, Color.White)
            }
        }
    }
}

