package me.sakib.prism

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

sealed interface Route {
    class Coll(val id: String, val title: String, val list: List<MediaItem>? = null, val bucketId: Long = -1) : Route
    class Viewer(val list: List<MediaItem>, val index: Int, val origin: Rect?, val trashMode: Boolean = false) : Route
    object Search : Route
    object Cleanup : Route
    object Trash : Route
    object Vault : Route
    object Map : Route
    object Memories : Route
    object Settings : Route
    object Duplicates : Route
    object Similar : Route
    object Storage : Route
    object Places : Route
    class Editor(val item: MediaItem) : Route
    class Slideshow(val list: List<MediaItem>, val start: Int) : Route
    class Prompt(val id: Int) : Route
}

object Nav {
    val stack = mutableStateListOf<Route>()
    fun push(r: Route) {
        try { val v = Ops.host.window.decorView; (Ops.host.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0); Ops.host.currentFocus?.clearFocus() } catch (e: Exception) { }
        stack.add(r)
    }
    fun pop() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    fun open(list: List<MediaItem>, i: Int, origin: Rect?, trashMode: Boolean = false) = push(Route.Viewer(list, i, origin, trashMode))
}

@Composable fun pal() = LocalPal.current

@Composable
fun Ic(icon: ImageVector, desc: String? = null, tint: Color = pal().text, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Icon(icon, desc, modifier.size(size), tint)
}

@Composable
fun IconBtn(icon: ImageVector, desc: String, onClick: () -> Unit, tint: Color = pal().text, bg: Color = Color.Transparent, size: Dp = 44.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(bg).clickable(onClick = onClick).semantics { contentDescription = desc }, Alignment.Center) {
        Ic(icon, null, tint, 22.dp)
    }
}

@Composable
fun Thumb(item: MediaItem, px: Int, modifier: Modifier = Modifier, crop: Boolean = true) {
    val bpx = Thumbs.bucketPx(px)
    var bmp by remember(item.id, bpx) { mutableStateOf(Thumbs.peek(item, bpx)) }
    LaunchedEffect(item.id, bpx) { if (bmp == null) bmp = Thumbs.get(item, bpx) }
    Box(modifier.background(pal().surface2)) {
        val b = bmp
        if (b != null) {
            val ib = remember(b) { b.asImageBitmap() }
            Image(ib, null, Modifier.fillMaxSize(), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val p = pal()
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) p.accent else p.surface2).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (icon != null) Ic(icon, null, if (selected) p.onAccent else p.sub, 16.dp)
        Text(text, style = T.small, color = if (selected) p.onAccent else p.text)
    }
}

@Composable
fun Header(title: String, sub: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = if (onBack != null) 4.dp else 20.dp, end = 8.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
        Column(Modifier.weight(1f).padding(start = if (onBack != null) 4.dp else 0.dp)) {
            Text(title, style = if (onBack != null) T.title else T.display.copy(fontSize = 30.sp), color = pal().text, maxLines = 1)
            if (sub != null) Text(sub, style = T.small, color = pal().sub, maxLines = 1)
        }
        actions()
    }
}

@Composable
fun ScreenBox(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(pal().bg), content = content)
}

@Composable
fun SectionTitle(t: String, modifier: Modifier = Modifier) {
    Text(t, style = T.head, color = pal().sub, modifier = modifier.padding(horizontal = 20.dp, vertical = 10.dp))
}

@Composable
fun RowItem(icon: ImageVector, title: String, sub: String? = null, tint: Color = pal().accent, onClick: () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    val p = pal()
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), Alignment.Center) { Ic(icon, null, tint, 22.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = T.head.copy(fontSize = 16.sp), color = p.text)
            if (sub != null) Text(sub, style = T.small, color = p.sub)
        }
        if (trailing != null) trailing() else Ic(Icons.Rounded.ChevronRight, null, p.sub, 20.dp)
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, ok: String, danger: Boolean = false, onDismiss: () -> Unit, onOk: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = pal().surface2,
        title = { Text(title, color = pal().text, style = T.title) }, text = { Text(text, color = pal().sub, style = T.body) },
        confirmButton = { TextButton(onClick = { onOk(); onDismiss() }) { Text(ok, color = if (danger) pal().danger else pal().accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = pal().sub) } })
}

@Composable
fun InputDialog(title: String, initial: String, hint: String = "", ok: String = "OK", onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    val p = pal()
    AlertDialog(onDismissRequest = onDismiss, containerColor = p.surface2,
        title = { Text(title, color = p.text, style = T.title) },
        text = {
            BasicTextField(v, { v = it }, singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 16.sp), cursorBrush = SolidColor(p.accent),
                modifier = Modifier.fillMaxWidth().border(1.dp, p.line, RoundedCornerShape(12.dp)).padding(14.dp),
                decorationBox = { inner -> if (v.isEmpty()) Text(hint, color = p.sub); inner() })
        },
        confirmButton = { TextButton(onClick = { if (v.isNotBlank()) { onOk(v.trim()); onDismiss() } }) { Text(ok, color = p.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = p.sub) } })
}

/** pick an existing album or create one */
@Composable
fun AlbumPicker(title: String, onDismiss: () -> Unit, onPick: (name: String, rel: String?) -> Unit) {
    val p = pal(); var creating by remember { mutableStateOf(false) }
    val albums = remember(Lib.items) { Lib.albums() }
    if (creating) { InputDialog("New album", "", "Album name", "Create", { creating = false }) { onPick(it, null); onDismiss() }; return }
    AlertDialog(onDismissRequest = onDismiss, containerColor = p.surface2, title = { Text(title, color = p.text, style = T.title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item { RowItem(Icons.Rounded.Add, "New album…", null, p.accent, { creating = true }) }
                items(albums, key = { it.bucketId }) { a ->
                    RowItem(Icons.Rounded.PhotoAlbum, a.name, "${a.count} items", p.sub, { onPick(a.name, a.cover.path); onDismiss() })
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = p.sub) } })
}

@Composable
fun Empty(icon: ImageVector, title: String, sub: String) {
    Column(Modifier.fillMaxSize().padding(40.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(pal().surface2), Alignment.Center) { Ic(icon, null, pal().sub, 40.dp) }
        Spacer(Modifier.height(18.dp))
        Text(title, style = T.title, color = pal().text)
        Spacer(Modifier.height(6.dp))
        Text(sub, style = T.body, color = pal().sub, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

fun <T> SnapshotStateList<T>.replace(l: List<T>) { clear(); addAll(l) }
val GradScrim = Brush.verticalGradient(listOf(Color(0xAA000000), Color.Transparent))
val GradScrimUp = Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))

