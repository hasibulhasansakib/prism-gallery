package me.sakib.prism

import android.content.ContentValues
import android.graphics.*
import android.provider.MediaStore
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.*
import androidx.compose.ui.graphics.Color as CColor

data class Mark(val kind: Int, val pts: List<Offset>, val color: Int, val width: Float, val text: String = "")
data class EP(
    val rot: Int = 0, val flipH: Boolean = false, val flipV: Boolean = false, val straighten: Float = 0f,
    val cl: Float = 0f, val ct: Float = 0f, val cr: Float = 1f, val cb: Float = 1f,
    val filter: Int = 0, val bri: Float = 0f, val con: Float = 0f, val sat: Float = 0f, val warm: Float = 0f, val tint: Float = 0f,
    val hi: Float = 0f, val sh: Float = 0f, val vig: Float = 0f, val sharp: Float = 0f, val marks: List<Mark> = emptyList(),
)

object Fx {
    val filters: List<Pair<String, FloatArray?>> = listOf(
        "Original" to null,
        "Vivid" to floatArrayOf(1.25f, 0f, 0f, 0f, -10f, 0f, 1.25f, 0f, 0f, -10f, 0f, 0f, 1.25f, 0f, -10f, 0f, 0f, 0f, 1f, 0f),
        "Warm" to floatArrayOf(1.1f, 0f, 0f, 0f, 12f, 0f, 1.02f, 0f, 0f, 4f, 0f, 0f, 0.88f, 0f, -8f, 0f, 0f, 0f, 1f, 0f),
        "Cool" to floatArrayOf(0.9f, 0f, 0f, 0f, -6f, 0f, 1.0f, 0f, 0f, 2f, 0f, 0f, 1.12f, 0f, 12f, 0f, 0f, 0f, 1f, 0f),
        "B&W" to floatArrayOf(0.33f, 0.59f, 0.11f, 0f, 0f, 0.33f, 0.59f, 0.11f, 0f, 0f, 0.33f, 0.59f, 0.11f, 0f, 0f, 0f, 0f, 0f, 1f, 0f),
        "Noir" to floatArrayOf(0.5f, 0.9f, 0.16f, 0f, -40f, 0.5f, 0.9f, 0.16f, 0f, -40f, 0.5f, 0.9f, 0.16f, 0f, -40f, 0f, 0f, 0f, 1f, 0f),
        "Fade" to floatArrayOf(0.85f, 0f, 0f, 0f, 30f, 0f, 0.85f, 0f, 0f, 30f, 0f, 0f, 0.85f, 0f, 34f, 0f, 0f, 0f, 1f, 0f),
        "Sepia" to floatArrayOf(0.39f, 0.77f, 0.19f, 0f, 0f, 0.35f, 0.69f, 0.17f, 0f, 0f, 0.27f, 0.53f, 0.13f, 0f, 0f, 0f, 0f, 0f, 1f, 0f),
        "Drama" to floatArrayOf(1.45f, 0f, 0f, 0f, -45f, 0f, 1.45f, 0f, 0f, -45f, 0f, 0f, 1.45f, 0f, -45f, 0f, 0f, 0f, 1f, 0f),
        "Vintage" to floatArrayOf(0.9f, 0.2f, 0.05f, 0f, 14f, 0.1f, 0.85f, 0.1f, 0f, 8f, 0.05f, 0.15f, 0.7f, 0f, 16f, 0f, 0f, 0f, 1f, 0f),
        "Pop" to floatArrayOf(1.2f, 0.1f, 0f, 0f, 0f, 0f, 1.15f, 0.1f, 0f, 0f, 0.1f, 0f, 1.3f, 0f, 0f, 0f, 0f, 0f, 1f, 0f),
        "Soft" to floatArrayOf(0.95f, 0.05f, 0.05f, 0f, 14f, 0.05f, 0.95f, 0.05f, 0f, 14f, 0.05f, 0.05f, 0.95f, 0f, 14f, 0f, 0f, 0f, 1f, 0f),
    )

    fun colorMatrix(e: EP): ColorMatrix {
        val cm = ColorMatrix(); filters[e.filter].second?.let { cm.set(it) }
        if (e.sat != 0f) cm.postConcat(ColorMatrix().apply { setSaturation((1f + e.sat).coerceIn(0f, 2.2f)) })
        if (e.con != 0f || e.bri != 0f) { val s = 1f + e.con * 0.8f; val t = 128f * (1 - s) + e.bri * 120f
            cm.postConcat(ColorMatrix(floatArrayOf(s, 0f, 0f, 0f, t, 0f, s, 0f, 0f, t, 0f, 0f, s, 0f, t, 0f, 0f, 0f, 1f, 0f))) }
        if (e.warm != 0f || e.tint != 0f) cm.postConcat(ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, e.warm * 32f - e.tint * 8f, 0f, 1f, 0f, 0f, e.tint * 24f, 0f, 0f, 1f, 0f, -e.warm * 32f - e.tint * 8f, 0f, 0f, 0f, 1f, 0f)))
        return cm
    }

    /** full pipeline. src is never modified. */
    fun render(src: Bitmap, e: EP, maxSide: Int, withMarks: Boolean, forceFullCrop: Boolean = false): Bitmap {
        // 1. rotate / flip / straighten
        val m = Matrix(); m.postRotate(e.rot * 90f); if (e.flipH) m.postScale(-1f, 1f); if (e.flipV) m.postScale(1f, -1f)
        var b = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (abs(e.straighten) > 0.05f) {
            val a = Math.toRadians(abs(e.straighten).toDouble()); val w = b.width.toFloat(); val h = b.height.toFloat()
            val sc = (cos(a) + sin(a) * max(w / h, h / w)).toFloat()
            val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); val c = Canvas(out)
            c.rotate(e.straighten, w / 2, h / 2); c.scale(sc, sc, w / 2, h / 2); c.drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG)); b = out
        }
        // 2. crop
        if (!forceFullCrop && (e.cl > 0f || e.ct > 0f || e.cr < 1f || e.cb < 1f)) {
            val x = (e.cl * b.width).roundToInt().coerceIn(0, b.width - 2); val y = (e.ct * b.height).roundToInt().coerceIn(0, b.height - 2)
            val w = ((e.cr - e.cl) * b.width).roundToInt().coerceIn(2, b.width - x); val h = ((e.cb - e.ct) * b.height).roundToInt().coerceIn(2, b.height - y)
            b = Bitmap.createBitmap(b, x, y, w, h)
        }
        // 3. scale
        val big = max(b.width, b.height)
        if (big > maxSide) { val s = maxSide.toFloat() / big; b = Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true) }
        // 4. colour
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); val c = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG); paint.colorFilter = ColorMatrixColorFilter(colorMatrix(e)); c.drawBitmap(b, 0f, 0f, paint)
        // 5. tone (shadows/highlights) + sharpen
        if (e.sh != 0f || e.hi != 0f) toneCurve(out, e.sh, e.hi)
        if (e.sharp > 0f) sharpen(out, e.sharp)
        // 6. vignette
        if (e.vig > 0f) {
            val r = hypot(out.width / 2f, out.height / 2f)
            val p = Paint().apply { shader = RadialGradient(out.width / 2f, out.height / 2f, r, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb((e.vig * 200).toInt(), 0, 0, 0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP) }
            c.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), p)
        }
        if (withMarks && e.marks.isNotEmpty()) drawMarks(c, out.width.toFloat(), out.height.toFloat(), e.marks)
        return out
    }

    private fun toneCurve(b: Bitmap, sh: Float, hi: Float) {
        val lut = IntArray(256) { i -> val v = i / 255f; (( v + sh * 0.35f * (1 - v).pow(3) * 3f * v.coerceAtLeast(0.02f).pow(0.3f) * 0.6f + hi * 0.35f * v.pow(3)).coerceIn(0f, 1f) * 255f).roundToInt() }
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        for (i in px.indices) { val c = px[i]; px[i] = (c and 0xFF000000.toInt()) or (lut[c shr 16 and 255] shl 16) or (lut[c shr 8 and 255] shl 8) or lut[c and 255] }
        b.setPixels(px, 0, b.width, 0, 0, b.width, b.height)
    }
    private fun sharpen(b: Bitmap, amt: Float) {
        val w = b.width; val h = b.height; val src = IntArray(w * h); b.getPixels(src, 0, w, 0, 0, w, h); val dst = src.copyOf()
        val k = amt * 0.9f
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x; var r = 0; var g = 0; var bl = 0
            for (ch in 0..2) {
                val sh = 16 - 8 * ch
                val c = src[i] shr sh and 255
                val n = (src[i - 1] shr sh and 255) + (src[i + 1] shr sh and 255) + (src[i - w] shr sh and 255) + (src[i + w] shr sh and 255)
                val v = (c + k * (4 * c - n)).roundToInt().coerceIn(0, 255)
                when (ch) { 0 -> r = v; 1 -> g = v; else -> bl = v }
            }
            dst[i] = (src[i] and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or bl
        }
        b.setPixels(dst, 0, w, 0, 0, w, h)
    }

    fun drawMarks(c: Canvas, w: Float, h: Float, marks: List<Mark>) {
        val unit = min(w, h)
        for (m in marks) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; strokeWidth = m.width * unit; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            when (m.kind) {
                0, 1 -> { if (m.kind == 1) { p.alpha = 90; p.strokeWidth = m.width * unit * 3f; p.strokeCap = Paint.Cap.SQUARE }
                    val path = Path(); m.pts.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x * w, o.y * h) else path.lineTo(o.x * w, o.y * h) }
                    if (m.pts.size == 1) c.drawPoint(m.pts[0].x * w, m.pts[0].y * h, p) else c.drawPath(path, p) }
                2 -> if (m.pts.size >= 2) c.drawRect(min(m.pts[0].x, m.pts.last().x) * w, min(m.pts[0].y, m.pts.last().y) * h, max(m.pts[0].x, m.pts.last().x) * w, max(m.pts[0].y, m.pts.last().y) * h, p)
                3 -> if (m.pts.size >= 2) c.drawOval(RectF(min(m.pts[0].x, m.pts.last().x) * w, min(m.pts[0].y, m.pts.last().y) * h, max(m.pts[0].x, m.pts.last().x) * w, max(m.pts[0].y, m.pts.last().y) * h), p)
                4 -> if (m.pts.size >= 2) {
                    val a = m.pts[0]; val z = m.pts.last(); val x1 = a.x * w; val y1 = a.y * h; val x2 = z.x * w; val y2 = z.y * h
                    c.drawLine(x1, y1, x2, y2, p); val ang = atan2(y2 - y1, x2 - x1); val L = unit * 0.05f + m.width * unit * 2
                    for (d in listOf(0.5f, -0.5f)) c.drawLine(x2, y2, x2 - L * cos(ang - d), y2 - L * sin(ang - d), p)
                }
                5 -> { val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; textSize = m.width * unit * 6f; typeface = Typeface.DEFAULT_BOLD; setShadowLayer(4f, 0f, 2f, Color.argb(120, 0, 0, 0)) }
                    c.drawText(m.text, m.pts[0].x * w, m.pts[0].y * h, t) }
            }
        }
    }
}

@Composable
fun EditorScreen(item: MediaItem) {
    val p = pal(); val scope = rememberCoroutineScope()
    var src by remember { mutableStateOf<Bitmap?>(null) }
    var hist by remember { mutableStateOf(listOf(EP())) }
    var hi by remember { mutableIntStateOf(0) }
    var ep by remember { mutableStateOf(EP()) }
    var tab by remember { mutableIntStateOf(0) } // 0 crop 1 filters 2 adjust 3 markup
    var comparing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var askClose by remember { mutableStateOf(false) }
    var saveMenu by remember { mutableStateOf(false) }
    val dirty = hist.size > 1 || ep != hist[hi]
    fun push(e: EP) { hist = hist.take(hi + 1) + e; hi = hist.size - 1; ep = e }
    fun live(e: EP) { ep = e }
    LaunchedEffect(item.id) {
        src = withContext(Dispatchers.IO) {
            try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(Lib.app.contentResolver, item.uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val m = max(info.size.width, info.size.height); if (m > 1800) d.setTargetSize(info.size.width * 1800 / m, info.size.height * 1800 / m) } } catch (e: Throwable) { null }
        }
    }
    androidx.activity.compose.BackHandler { if (dirty) askClose = true else Nav.pop() }
    val s = src
    if (s == null) { Box(Modifier.fillMaxSize().background(p.bg), Alignment.Center) { Text("Opening editor…", color = p.sub) }; return }

    val renderKey = ep.copy(marks = emptyList())
    val preview by produceState<Bitmap?>(null, renderKey, tab == 0, comparing) {
        value = withContext(Dispatchers.Default) { Fx.render(s, if (comparing) EP() else renderKey, 1400, false, forceFullCrop = tab == 0 && !comparing) }
    }
    val filterThumbs = remember(s) { val sm = Bitmap.createScaledBitmap(s, 120, (120f * s.height / s.width).roundToInt().coerceAtLeast(1), true); Fx.filters.indices.map { i -> Fx.render(sm, EP(filter = i), 120, false).asImageBitmap() } }

    Column(Modifier.fillMaxSize().background(CColor(0xFF08090B)).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.Close, "Close", { if (dirty) askClose = true else Nav.pop() }, CColor.White)
            Spacer(Modifier.weight(1f))
            IconBtn(Icons.AutoMirrored.Rounded.Undo, "Undo", { if (hi > 0) { hi--; ep = hist[hi] } else ep = hist[0] }, if (hi > 0 || ep != hist[hi]) CColor.White else CColor(0x55FFFFFF))
            IconBtn(Icons.AutoMirrored.Rounded.Redo, "Redo", { if (hi < hist.size - 1) { hi++; ep = hist[hi] } }, if (hi < hist.size - 1) CColor.White else CColor(0x55FFFFFF))
            Box(Modifier.size(44.dp).clip(CircleShape).pointerInput(Unit) { detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false }) }, Alignment.Center) { Ic(Icons.Rounded.Compare, "Hold to compare with original", CColor.White, 22.dp) }
            Box {
                Row(Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50)).background(if (dirty) p.accent else CColor(0x33FFFFFF)).clickable(enabled = dirty && !saving) { saveMenu = true }.padding(horizontal = 18.dp, vertical = 10.dp)) { Text(if (saving) "Saving…" else "Save", style = T.head, color = CColor.White) }
                androidx.compose.material3.DropdownMenu(saveMenu, { saveMenu = false }, containerColor = p.surface2) {
                    androidx.compose.material3.DropdownMenuItem({ Text("Save as copy (recommended)", color = p.text) }, { saveMenu = false; saving = true; scope.launch { val ok = saveEdit(item, ep, false); saving = false; if (ok) Nav.pop() } })
                    androidx.compose.material3.DropdownMenuItem({ Text("Replace original", color = p.danger) }, { saveMenu = false; Ops.writeAccess(listOf(item)) { granted -> if (granted) { saving = true; scope.launch { val ok = saveEdit(item, ep, true); saving = false; if (ok) Nav.pop() } } } })
                }
            }
        }
        // preview area
        var box by remember { mutableStateOf(IntSize(1, 1)) }
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { box = it }, Alignment.Center) {
            val pv = preview
            if (pv != null) {
                val sc = min(box.width.toFloat() / pv.width, box.height.toFloat() / pv.height)
                val iw = pv.width * sc; val ih = pv.height * sc; val ox = (box.width - iw) / 2f; val oy = (box.height - ih) / 2f
                Image(remember(pv) { pv.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                if (tab == 0 && !comparing) CropOverlay(ep, pv.width, pv.height, ox, oy, iw, ih, { live(it) }, { push(ep) })
                if (tab == 3 && !comparing) MarkupLayer(ep, ox, oy, iw, ih, { e -> ep = e }, { e -> push(e) })
                else if (!comparing && ep.marks.isNotEmpty()) Canvas(Modifier.fillMaxSize()) { drawContext.canvas.nativeCanvas.apply { save(); translate(ox, oy); Fx.drawMarks(this, iw, ih, ep.marks); restore() } }
            }
        }
        // tool panel
        Column(Modifier.fillMaxWidth().background(CColor(0xFF111317)).padding(top = 8.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 118.dp)) {
                when (tab) {
                    0 -> CropPanel(ep, s, { live(it) }, { push(it) })
                    1 -> LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(Fx.filters.size) { i ->
                            Column(Modifier.clickable { push(ep.copy(filter = i)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                Image(filterThumbs[i], null, Modifier.size(74.dp, 74.dp).clip(RoundedCornerShape(14.dp)).then(if (ep.filter == i) Modifier.background(p.accent) else Modifier), contentScale = ContentScale.Crop)
                                Text(Fx.filters[i].first, style = T.small, color = if (ep.filter == i) p.accent else CColor(0xCCFFFFFF), modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    2 -> AdjustPanel(ep, { live(it) }, { push(ep) })
                    3 -> MarkupPanel()
                }
            }
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(Icons.Rounded.Crop to "Crop", Icons.Rounded.AutoFixHigh to "Filters", Icons.Rounded.Tune to "Adjust", Icons.Rounded.Draw to "Markup").forEachIndexed { i, (ic, l) ->
                    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable { tab = i }.padding(horizontal = 18.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Ic(ic, l, if (tab == i) p.accent else CColor(0xAAFFFFFF), 24.dp); Text(l, style = T.tiny, color = if (tab == i) p.accent else CColor(0xAAFFFFFF))
                    }
                }
            }
        }
    }
    if (askClose) ConfirmDialog("Discard edits?", "Your changes have not been saved.", "Discard", true, { askClose = false }) { Nav.pop() }
}

private var markTool by mutableIntStateOf(0)
private var markColor by mutableIntStateOf(0xFFFF4D4D.toInt())
private var markWidth by mutableFloatStateOf(0.008f)

@Composable
private fun MarkupPanel() {
    val p = pal()
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Pen", "Highlighter", "Rectangle", "Oval", "Arrow", "Text", "Eraser").forEachIndexed { i, n -> Chip(n, markTool == i) { markTool = i } }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(0xFFFF4D4D, 0xFFFFD23F, 0xFF3DDC97, 0xFF2E9BFF, 0xFF7C5CFF, 0xFFFFFFFF, 0xFF000000).forEach { c ->
                Box(Modifier.size(30.dp).clip(CircleShape).background(CColor(c)).clickable { markColor = c.toInt() }, Alignment.Center) { if (markColor == c.toInt()) Ic(Icons.Rounded.Check, null, if (c == 0xFFFFFFFFL) CColor.Black else CColor.White, 16.dp) }
            }
        }
        Slider(markWidth, { markWidth = it }, valueRange = 0.003f..0.03f, colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent))
    }
}

@Composable
private fun MarkupLayer(ep: EP, ox: Float, oy: Float, iw: Float, ih: Float, live: (EP) -> Unit, commit: (EP) -> Unit) {
    var cur by remember { mutableStateOf<Mark?>(null) }
    var textAt by remember { mutableStateOf<Offset?>(null) }
    val base by rememberUpdatedState(ep)
    fun norm(o: Offset) = Offset(((o.x - ox) / iw).coerceIn(0f, 1f), ((o.y - oy) / ih).coerceIn(0f, 1f))
    Canvas(Modifier.fillMaxSize().pointerInput(markTool, markColor, markWidth, iw) {
        if (markTool == 5) detectTapGestures { textAt = norm(it) }
        else detectDragGestures(
            onDragStart = { o ->
                if (markTool == 6) { val n = norm(o); val e = base; val hit = e.marks.lastOrNull { m -> m.pts.any { (it - n).getDistance() < 0.05f } }; if (hit != null) commit(e.copy(marks = e.marks - hit)) }
                else cur = Mark(markTool, listOf(norm(o)), markColor, markWidth)
            },
            onDrag = { c, _ ->
                c.consume(); val m = cur
                if (markTool == 6) { val n = norm(c.position); val e = base; val hit = e.marks.lastOrNull { mm -> mm.pts.any { (it - n).getDistance() < 0.05f } }; if (hit != null) commit(e.copy(marks = e.marks - hit)) }
                else if (m != null) cur = if (m.kind <= 1) m.copy(pts = m.pts + norm(c.position)) else m.copy(pts = listOf(m.pts[0], norm(c.position)))
            },
            onDragEnd = { cur?.let { m -> commit(base.copy(marks = base.marks + m)) }; cur = null },
            onDragCancel = { cur = null })
    }) {
        drawContext.canvas.nativeCanvas.apply { save(); translate(ox, oy); Fx.drawMarks(this, iw, ih, base.marks + listOfNotNull(cur)); restore() }
    }
    textAt?.let { at -> InputDialog("Add text", "", "Type here", "Add", { textAt = null }) { commit(base.copy(marks = base.marks + Mark(5, listOf(at), markColor, markWidth, it))) } }
}

private val ratios = listOf("Free" to 0f, "Original" to -1f, "1:1" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f, "16:9" to 16f / 9f, "9:16" to 9f / 16f, "3:2" to 1.5f)
private var cropRatio by mutableFloatStateOf(0f)

@Composable
private fun CropPanel(ep: EP, src: Bitmap, live: (EP) -> Unit, commit: (EP) -> Unit) {
    val p = pal()
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.AutoMirrored.Rounded.RotateLeft, "Rotate left", { commit(ep.copy(rot = (ep.rot + 3) % 4, cl = 0f, ct = 0f, cr = 1f, cb = 1f)) }, CColor.White)
            IconBtn(Icons.AutoMirrored.Rounded.RotateRight, "Rotate right", { commit(ep.copy(rot = (ep.rot + 1) % 4, cl = 0f, ct = 0f, cr = 1f, cb = 1f)) }, CColor.White)
            IconBtn(Icons.Rounded.Flip, "Flip horizontal", { commit(ep.copy(flipH = !ep.flipH)) }, if (ep.flipH) p.accent else CColor.White)
            IconBtn(Icons.Rounded.SwapVert, "Flip vertical", { commit(ep.copy(flipV = !ep.flipV)) }, if (ep.flipV) p.accent else CColor.White)
            Spacer(Modifier.width(6.dp))
            ratios.forEach { (n, r) -> Chip(n, cropRatio == r) { cropRatio = r
                val rot90 = ep.rot % 2 == 1; val iw = if (rot90) src.height else src.width; val ih = if (rot90) src.width else src.height
                val ar = if (r < 0) iw.toFloat() / ih else r
                if (r == 0f) commit(ep.copy(cl = 0f, ct = 0f, cr = 1f, cb = 1f)) else {
                    val imgAr = iw.toFloat() / ih; var w = 1f; var h = imgAr / ar
                    if (h > 1f) { h = 1f; w = ar / imgAr }
                    commit(ep.copy(cl = (1 - w) / 2, cr = (1 + w) / 2, ct = (1 - h) / 2, cb = (1 + h) / 2)) } } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Straighten", style = T.small, color = CColor(0xCCFFFFFF), modifier = Modifier.width(80.dp))
            Slider(ep.straighten, { live(ep.copy(straighten = it)) }, Modifier.weight(1f), valueRange = -20f..20f, onValueChangeFinished = { commit(ep) }, colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent))
            Text("%.1f°".format(ep.straighten), style = T.small, color = CColor.White, modifier = Modifier.width(48.dp))
        }
    }
}

@Composable
private fun CropOverlay(ep: EP, pw: Int, ph: Int, ox: Float, oy: Float, iw: Float, ih: Float, live: (EP) -> Unit, commit: () -> Unit) {
    val base by rememberUpdatedState(ep)
    var mode by remember { mutableIntStateOf(-1) }
    val acc = pal().accent
    Canvas(Modifier.fillMaxSize().pointerInput(iw, ih) {
        detectDragGestures(onDragStart = { o ->
            val e = base; val l = ox + e.cl * iw; val t = oy + e.ct * ih; val r = ox + e.cr * iw; val b = oy + e.cb * ih; val th = 70f
            val nl = abs(o.x - l) < th; val nr = abs(o.x - r) < th; val nt = abs(o.y - t) < th; val nb = abs(o.y - b) < th
            mode = when {
                nl && nt -> 0; nr && nt -> 1; nl && nb -> 2; nr && nb -> 3
                nl && o.y in t..b -> 4; nr && o.y in t..b -> 5; nt && o.x in l..r -> 6; nb && o.x in l..r -> 7
                o.x in l..r && o.y in t..b -> 8; else -> -1 }
        }, onDragEnd = { mode = -1; commit() }, onDragCancel = { mode = -1; commit() }) { c, d ->
            c.consume(); val e = base; val dx = d.x / iw; val dy = d.y / ih; val mn = 0.08f
            var l = e.cl; var t = e.ct; var r = e.cr; var b = e.cb
            when (mode) {
                0 -> { l += dx; t += dy }; 1 -> { r += dx; t += dy }; 2 -> { l += dx; b += dy }; 3 -> { r += dx; b += dy }
                4 -> l += dx; 5 -> r += dx; 6 -> t += dy; 7 -> b += dy
                8 -> { val w = r - l; val h = b - t; l = (l + dx).coerceIn(0f, 1f - w); t = (t + dy).coerceIn(0f, 1f - h); r = l + w; b = t + h }
                else -> return@detectDragGestures
            }
            if (mode != 8) {
                l = l.coerceIn(0f, r - mn); t = t.coerceIn(0f, b - mn); r = r.coerceIn(l + mn, 1f); b = b.coerceIn(t + mn, 1f)
                if (cropRatio != 0f) {
                    val ar = if (cropRatio < 0) pw.toFloat() / ph else cropRatio; val imgAr = pw.toFloat() / ph
                    val h = (r - l) * imgAr / ar
                    if (mode == 0 || mode == 1 || mode == 6) t = (b - h).coerceAtLeast(0f) else b = (t + h).coerceAtMost(1f)
                }
            }
            live(e.copy(cl = l, ct = t, cr = r, cb = b))
        }
    }) {
        val l = ox + ep.cl * iw; val t = oy + ep.ct * ih; val r = ox + ep.cr * iw; val b = oy + ep.cb * ih
        val dim = CColor(0x99000000)
        drawRect(dim, Offset(ox, oy), androidx.compose.ui.geometry.Size(iw, t - oy)); drawRect(dim, Offset(ox, b), androidx.compose.ui.geometry.Size(iw, oy + ih - b))
        drawRect(dim, Offset(ox, t), androidx.compose.ui.geometry.Size(l - ox, b - t)); drawRect(dim, Offset(r, t), androidx.compose.ui.geometry.Size(ox + iw - r, b - t))
        drawRect(CColor.White, Offset(l, t), androidx.compose.ui.geometry.Size(r - l, b - t), style = Stroke(3f))
        for (i in 1..2) { drawLine(CColor(0x66FFFFFF), Offset(l + (r - l) * i / 3, t), Offset(l + (r - l) * i / 3, b)); drawLine(CColor(0x66FFFFFF), Offset(l, t + (b - t) * i / 3), Offset(r, t + (b - t) * i / 3)) }
        for ((x, y) in listOf(l to t, r to t, l to b, r to b)) drawCircle(acc, 12f, Offset(x, y))
    }
}

private val adjNames = listOf("Brightness", "Contrast", "Saturation", "Warmth", "Tint", "Highlights", "Shadows", "Vignette", "Sharpen")
private var adjSel by mutableIntStateOf(0)

private fun adjGet(e: EP, i: Int) = when (i) { 0 -> e.bri; 1 -> e.con; 2 -> e.sat; 3 -> e.warm; 4 -> e.tint; 5 -> e.hi; 6 -> e.sh; 7 -> e.vig; else -> e.sharp }
private fun adjSet(e: EP, i: Int, v: Float) = when (i) { 0 -> e.copy(bri = v); 1 -> e.copy(con = v); 2 -> e.copy(sat = v); 3 -> e.copy(warm = v); 4 -> e.copy(tint = v); 5 -> e.copy(hi = v); 6 -> e.copy(sh = v); 7 -> e.copy(vig = v); else -> e.copy(sharp = v) }

@Composable
private fun AdjustPanel(ep: EP, live: (EP) -> Unit, commit: () -> Unit) {
    val p = pal()
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            adjNames.forEachIndexed { i, n -> Chip(n + if (adjGet(ep, i) != 0f) " •" else "", adjSel == i) { adjSel = i } }
        }
        val range = if (adjSel >= 7) 0f..1f else -1f..1f
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(adjGet(ep, adjSel), { live(adjSet(ep, adjSel, it)) }, Modifier.weight(1f), valueRange = range, onValueChangeFinished = commit, colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent))
            Text("${(adjGet(ep, adjSel) * 100).roundToInt()}", style = T.small, color = CColor.White, modifier = Modifier.width(40.dp))
            IconBtn(Icons.Rounded.RestartAlt, "Reset", { live(adjSet(ep, adjSel, 0f)); commit() }, CColor(0xCCFFFFFF), size = 36.dp)
        }
    }
}

private suspend fun saveEdit(item: MediaItem, e: EP, replace: Boolean): Boolean = withContext(Dispatchers.IO) {
    try {
        val full = ImageDecoder.decodeBitmap(ImageDecoder.createSource(Lib.app.contentResolver, item.uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val m = max(info.size.width, info.size.height); if (m > 4096) d.setTargetSize(info.size.width * 4096 / m, info.size.height * 4096 / m) }
        val out = Fx.render(full, e, 4096, true)
        val cr = Lib.app.contentResolver
        if (replace) {
            cr.openOutputStream(item.uri, "wt")!!.use { o -> out.compress(if (item.mime == "image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, o) }
        } else {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.name.substringBeforeLast('.') + "_edit.jpg"); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Prism/"); put(MediaStore.MediaColumns.DATE_TAKEN, item.date); put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val u = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)!!
            cr.openOutputStream(u)!!.use { o -> out.compress(Bitmap.CompressFormat.JPEG, 95, o) }
            cr.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        Lib.refresh(); Thumbs.clear()
        withContext(Dispatchers.Main) { Ops.toast(if (replace) "Original replaced" else "Saved as a new copy in Pictures/Prism") }
        true
    } catch (ex: Throwable) { withContext(Dispatchers.Main) { Ops.toast("Could not save: ${ex.message}") }; false }
}
