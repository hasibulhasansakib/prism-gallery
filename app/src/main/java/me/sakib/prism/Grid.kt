package me.sakib.prism

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

sealed class Row {
    class H(val label: String, val section: Int, val count: Int) : Row()
    class C(val item: MediaItem, val idx: Int) : Row()
}

class Layout(val rows: List<Row>, val sectionOfRow: IntArray, val sectionLabels: List<String>, val sectionFirstRow: IntArray, val idToRow: HashMap<Long, Int>)

fun buildLayout(list: List<MediaItem>, monthly: Boolean, grouped: Boolean): Layout {
    val rows = ArrayList<Row>(list.size + 64); val secOf = ArrayList<Int>(list.size + 64)
    val labels = ArrayList<String>(); val first = ArrayList<Int>(); val idToRow = HashMap<Long, Int>(list.size * 2)
    var lastKey = Int.MIN_VALUE; var sec = -1
    if (!grouped) { labels.add(""); first.add(0); sec = 0 }
    var i = 0
    val n = list.size
    while (i < n) {
        val it = list[i]
        if (grouped) {
            val k = if (monthly) Dt.monthKey(it.date) else Dt.dayKey(it.date)
            if (k != lastKey) {
                lastKey = k; sec++
                var j = i; while (j < n && (if (monthly) Dt.monthKey(list[j].date) else Dt.dayKey(list[j].date)) == k) j++
                labels.add(if (monthly) Dt.monthLabel(it.date) else Dt.dayLabel(it.date)); first.add(rows.size)
                rows.add(Row.H(labels.last(), sec, j - i)); secOf.add(sec)
            }
        }
        idToRow[it.id] = rows.size
        rows.add(Row.C(it, i)); secOf.add(sec); i++
    }
    return Layout(rows, secOf.toIntArray(), labels, first.toIntArray(), idToRow)
}

@Composable
fun MediaGrid(
    list: List<MediaItem>, modifier: Modifier = Modifier, grouped: Boolean = true, trashMode: Boolean = false,
    topPad: androidx.compose.ui.unit.Dp = 0.dp, bottomPad: androidx.compose.ui.unit.Dp = 0.dp,
    selected: Set<Long>, onSelected: (Set<Long>) -> Unit, scrubber: Boolean = true,
) {
    val p = pal(); val density = LocalDensity.current; val haptic = LocalHapticFeedback.current
    val cols = Prefs.cols
    val monthly = cols >= 6
    val lay = remember(list, monthly, grouped) { buildLayout(list, monthly, grouped) }
    val state = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val selecting = selected.isNotEmpty()
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    val screenW = LocalConfiguration.current.screenWidthDp
    val gap = 2.dp
    val cellPx = with(density) { ((screenW.dp - gap * (cols - 1)) / cols).toPx() }.roundToInt()
    val currentSelected by rememberUpdatedState(selected)
    val vc = LocalViewConfiguration.current
    var auto by remember { mutableIntStateOf(0) }
    var lastDragIdx by remember { mutableIntStateOf(-1) }
    var anchor by remember { mutableIntStateOf(-1) }
    var base by remember { mutableStateOf(emptySet<Long>()) }
    var lastPos by remember { mutableStateOf(Offset.Zero) }
    var containerH by remember { mutableIntStateOf(0) }

    fun hit(pos: Offset): Row.C? {
        for (v in state.layoutInfo.visibleItemsInfo) {
            if (pos.x >= v.offset.x && pos.x < v.offset.x + v.size.width && pos.y >= v.offset.y && pos.y < v.offset.y + v.size.height) {
                val r = lay.rows.getOrNull(v.index); return r as? Row.C
            }
        }
        return null
    }
    fun rect(r: Row.C): Rect? {
        val ri = lay.idToRow[r.item.id] ?: return null
        val v = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == ri } ?: return null
        return Rect(rootPos.x + v.offset.x, rootPos.y + v.offset.y, rootPos.x + v.offset.x + v.size.width, rootPos.y + v.offset.y + v.size.height)
    }
    fun extend(pos: Offset) {
        val c = hit(pos) ?: return
        if (c.idx == lastDragIdx) return
        lastDragIdx = c.idx
        val lo = minOf(anchor, c.idx); val hi = maxOf(anchor, c.idx)
        val s = HashSet(base); for (k in lo..hi) s.add(list[k].id); onSelected(s)
    }

    LaunchedEffect(auto) {
        while (auto != 0) { state.scrollBy(auto * 28f); extend(lastPos); delay(16) }
    }

    Box(modifier.fillMaxSize().onGloballyPositioned { rootPos = it.positionInRoot(); containerH = it.size.height }
        // pinch to change density, observed in the Initial pass so the grid keeps normal scrolling
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var acc = 1f; var pinched = false
                do {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    if (ev.changes.size >= 2) {
                        acc *= ev.calculateZoom(); pinched = true
                        if (acc > 1.35f && Prefs.cols > 2) { Prefs.cols -= 1; Prefs.save(); acc = 1f }
                        else if (acc < 0.74f && Prefs.cols < 7) { Prefs.cols += 1; Prefs.save(); acc = 1f }
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
            }
        }
        // tap / long-press / drag-select
        .pointerInput(lay) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var timedOut = true
                val up = withTimeoutOrNull(vc.longPressTimeoutMillis) {
                    val u = waitForUpOrCancellation(); timedOut = false; u
                }
                if (up != null) {
                    val c = hit(up.position)
                    if (c != null) {
                        if (currentSelected.isNotEmpty()) {
                            onSelected(if (c.item.id in currentSelected) currentSelected - c.item.id else currentSelected + c.item.id)
                        } else Nav.open(list, c.idx, rect(c), trashMode)
                    }
                } else if (timedOut) {
                    val c = hit(down.position)
                    if (c != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        base = currentSelected; anchor = c.idx; lastDragIdx = c.idx
                        onSelected(base + c.item.id)
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            ch.consume()
                            if (!ch.pressed) break
                            lastPos = ch.position
                            extend(ch.position)
                            val h = containerH
                            auto = if (ch.position.y < 140f) -1 else if (ch.position.y > h - 220f) 1 else 0
                        }
                        auto = 0
                    }
                }
            }
        }
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols), state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topPad, bottom = bottomPad + 20.dp),
            horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            items(lay.rows.size, key = { i -> when (val r = lay.rows[i]) { is Row.H -> -1L - r.section; is Row.C -> r.item.id } },
                span = { i -> if (lay.rows[i] is Row.H) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                contentType = { i -> if (lay.rows[i] is Row.H) 0 else 1 }) { i ->
                when (val r = lay.rows[i]) {
                    is Row.H -> Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
                        Text(r.label, style = T.head.copy(fontSize = 16.sp), color = p.text, modifier = Modifier.weight(1f))
                        Text("${r.count}", style = T.small, color = p.sub)
                    }
                    is Row.C -> Cell(r.item, cellPx, selected = r.item.id in selected, selecting = selecting, square = Prefs.square)
                }
            }
        }
        if (scrubber && lay.rows.size > 60) Scrubber(state, lay, topPad, bottomPad)
    }
}

@Composable
private fun Cell(item: MediaItem, px: Int, selected: Boolean, selecting: Boolean, square: Boolean) {
    val p = pal()
    val sc by animateFloatAsState(if (selected) 0.86f else 1f, label = "sel")
    Box(Modifier.fillMaxWidth().aspectRatio(1f).background(p.surface2)) {
        Thumb(item, px, Modifier.fillMaxSize().graphicsLayerScale(sc))
        if (item.video) {
            Row(Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic(Icons.Rounded.PlayArrow, null, Color.White, 12.dp)
                Text(fmtDur(item.dur), style = T.tiny, color = Color.White)
            }
        } else if (item.isGif) Text("GIF", style = T.tiny, color = Color.White, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x99000000)).padding(horizontal = 4.dp, vertical = 1.dp))
        if (Prefs.showFavBadge && item.id in Lib.favs) Ic(Icons.Rounded.Favorite, null, p.fav, 14.dp, Modifier.align(Alignment.BottomStart).padding(5.dp))
        if (selecting) {
            Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp).clip(CircleShape).background(if (selected) p.accent else Color(0x66000000)), Alignment.Center) {
                if (selected) Ic(Icons.Rounded.Check, null, Color.White, 15.dp)
            }
        }
    }
}

private fun Modifier.graphicsLayerScale(s: Float): Modifier = this.then(Modifier.graphicsLayer { scaleX = s; scaleY = s })

@Composable
private fun Scrubber(state: LazyGridState, lay: Layout, topPad: androidx.compose.ui.unit.Dp, bottomPad: androidx.compose.ui.unit.Dp) {
    val p = pal(); val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var frac by remember { mutableFloatStateOf(0f) }
    var hh by remember { mutableIntStateOf(1) }
    val handle = with(LocalDensity.current) { 52.dp.toPx() }
    val total = lay.rows.size
    val scrollFrac by remember { derivedStateOf { if (total <= 1) 0f else state.firstVisibleItemIndex.toFloat() / total } }
    val shown = if (dragging) frac else scrollFrac
    val idx = (shown * total).toInt().coerceIn(0, total - 1)
    val label = lay.sectionLabels.getOrNull(lay.sectionOfRow[idx]) ?: ""
    var recently by remember { mutableStateOf(false) }
    LaunchedEffect(state.isScrollInProgress, dragging) { if (state.isScrollInProgress || dragging) recently = true else { delay(1200); recently = false } }
    Box(Modifier.fillMaxSize().padding(top = topPad, bottom = bottomPad).onGloballyPositioned { hh = it.size.height }) {
        AnimatedVisibility(visible = recently || dragging, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopEnd)) {
            Box(Modifier.offset { IntOffset(0, (shown * (hh - handle)).roundToInt().coerceAtLeast(0)) }.width(44.dp).height(52.dp)) {
                if (dragging && label.isNotEmpty()) {
                    Text(label, style = T.head, color = p.onAccent, maxLines = 1, softWrap = false,
                        modifier = Modifier.align(Alignment.CenterEnd).offset(x = (-30).dp).clip(RoundedCornerShape(50)).background(p.accent).padding(horizontal = 14.dp, vertical = 8.dp))
                }
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).width(if (dragging) 8.dp else 5.dp).height(40.dp).clip(RoundedCornerShape(50)).background(if (dragging) p.accent else Color(0x88808080)))
            }
        }
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(36.dp).pointerInput(total, hh) {
            detectVerticalDragGestures(
                onDragStart = { o -> dragging = true; frac = ((o.y - handle / 2) / (hh - handle)).coerceIn(0f, 1f); scope.launch { state.scrollToItem((frac * total).toInt().coerceIn(0, total - 1)) } },
                onDragEnd = { dragging = false }, onDragCancel = { dragging = false },
                onVerticalDrag = { ch, _ -> ch.consume(); frac = ((ch.position.y - handle / 2) / (hh - handle)).coerceIn(0f, 1f); scope.launch { state.scrollToItem((frac * total).toInt().coerceIn(0, total - 1)) } })
        })
    }
}

/** A full grid screen: header, grid, selection bar. */
@Composable
fun GridScreen(
    title: String, sub: String?, list: List<MediaItem>, onBack: (() -> Unit)?, trashMode: Boolean = false,
    bottomPad: androidx.compose.ui.unit.Dp = 0.dp, headerExtra: @Composable RowScope.() -> Unit = {}, grouped: Boolean = true,
    onSelecting: (Boolean) -> Unit = {},
) {
    val p = pal()
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    LaunchedEffect(selected.isNotEmpty()) { onSelecting(selected.isNotEmpty()) }
    DisposableEffect(Unit) { onDispose { onSelecting(false) } }
    // drop selections that vanished (deleted)
    LaunchedEffect(list) { if (selected.isNotEmpty()) { val ids = list.asSequence().map { it.id }.toHashSet(); val n = selected.filter { it in ids }.toSet(); if (n.size != selected.size) selected = n } }
    val selecting = selected.isNotEmpty()
    androidx.activity.compose.BackHandler(enabled = selecting) { selected = emptySet() }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selecting) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Icons.Rounded.Close, "Clear selection", { selected = emptySet() })
                    Text("${selected.size} selected", style = T.title, color = p.text, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    IconBtn(Icons.Rounded.SelectAll, "Select all", { selected = list.map { it.id }.toSet() })
                }
            } else if (title.isNotEmpty()) Header(title, sub, onBack, headerExtra)
            MediaGrid(list, Modifier.weight(1f), grouped = grouped, trashMode = trashMode, bottomPad = bottomPad + if (selecting) 84.dp else 0.dp, selected = selected, onSelected = { selected = it })
        }
        AnimatedVisibility(selecting, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            SelectionBar(list.filter { it.id in selected }, trashMode) { selected = emptySet() }
        }
    }
}

@Composable
fun SelectionBar(sel: List<MediaItem>, trashMode: Boolean, done: () -> Unit) {
    val p = pal(); var more by remember { mutableStateOf(false) }
    var dlg by remember { mutableStateOf<String?>(null) }
    val allFav = sel.isNotEmpty() && sel.all { it.id in Lib.favs }
    Row(Modifier.navigationBarsPadding().padding(12.dp).clip(RoundedCornerShape(28.dp)).background(p.surface2).padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (trashMode) {
            Action(Icons.Rounded.RestoreFromTrash, "Restore") { Ops.trash(sel, false) { if (it) done() } }
            Action(Icons.Rounded.DeleteForever, "Delete") { dlg = "forever" }
        } else {
            Action(Icons.Rounded.Share, "Share") { Ops.share(sel) }
            Action(if (allFav) Icons.Rounded.HeartBroken else Icons.Rounded.Favorite, if (allFav) "Unfavorite" else "Favorite") { Lib.toggleFav(sel.map { it.id }, !allFav); done() }
            Action(Icons.Rounded.Delete, "Trash") { Ops.trash(sel) { if (it) done() } }
            Box {
                Action(Icons.Rounded.MoreHoriz, "More") { more = true }
                DropdownMenu(more, { more = false }, containerColor = p.surface2) {
                    DropdownMenuItem({ Text("Move to album", color = p.text) }, { more = false; dlg = "move" })
                    DropdownMenuItem({ Text("Copy to album", color = p.text) }, { more = false; dlg = "copy" })
                    DropdownMenuItem({ Text("Rename", color = p.text) }, { more = false; dlg = "rename" })
                    DropdownMenuItem({ Text("Hide in Vault", color = p.text) }, { more = false; dlg = "vault" })
                    DropdownMenuItem({ Text("Remove location", color = p.text) }, { more = false; Ops.removeLocation(sel) { done() } })
                    DropdownMenuItem({ Text("Slideshow", color = p.text) }, { more = false; Nav.push(Route.Slideshow(sel, 0)) })
                    DropdownMenuItem({ Text("Share with location", color = p.text) }, { more = false; Ops.share(sel, false) })
                }
            }
        }
    }
    when (dlg) {
        "move" -> AlbumPicker("Move ${sel.size} to…", { dlg = null }) { n, r -> Ops.move(sel, n, r) { done() } }
        "copy" -> AlbumPicker("Copy ${sel.size} to…", { dlg = null }) { n, r -> Ops.copy(sel, n, r) { done() } }
        "rename" -> InputDialog(if (sel.size == 1) "Rename" else "Rename ${sel.size} files (name_001…)", if (sel.size == 1) sel[0].name.substringBeforeLast('.') else "photo", "Name", "Rename", { dlg = null }) { Ops.rename(sel, it) { done() } }
        "forever" -> ConfirmDialog("Delete permanently?", "${sel.size} item(s) will be deleted for good. This cannot be undone.", "Delete", true, { dlg = null }) { Ops.deleteForever(sel) { if (it) done() } }
        "vault" -> VaultHide(sel, { dlg = null }, done)
    }
}

@Composable
private fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ic(icon, label, pal().text, 22.dp)
        Text(label, style = T.tiny, color = pal().sub)
    }
}

