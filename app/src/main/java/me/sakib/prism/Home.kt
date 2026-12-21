package me.sakib.prism

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

@Composable
fun Home() {
    val p = pal()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selecting by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = tab != 0 && Nav.stack.isEmpty()) { tab = 0 }
    Box(Modifier.fillMaxSize().background(p.bg)) {
        if (Lib.loading) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Loading your library…", style = T.body, color = p.sub) }
        else if (Lib.items.isEmpty()) Column { Header("Photos"); Empty(Icons.Rounded.PhotoLibrary, "No photos yet", "Take a picture or copy some photos to this phone and they appear here.") }
        else GridScreen("Photos", remember(Lib.items) { "${Lib.items.count { !it.video }} photos · ${Lib.items.count { it.video }} videos" }, Lib.items, null, bottomPad = 92.dp, onSelecting = { selecting = it }, headerExtra = {
            IconBtn(Icons.Rounded.Search, "Search", { Nav.push(Route.Search) })
            IconBtn(Icons.Rounded.Settings, "Settings", { Nav.push(Route.Settings) })
        })
        when (tab) {
            1 -> Box(Modifier.fillMaxSize().background(p.bg)) { AlbumsTab(bottomPad = 92.dp) }
            2 -> Box(Modifier.fillMaxSize().background(p.bg)) { SearchScreen(false) }
            3 -> Box(Modifier.fillMaxSize().background(p.bg)) { LibraryTab() }
        }
        if (!selecting && Nav.stack.isEmpty()) NavBar(tab, Modifier.align(Alignment.BottomCenter)) { tab = it }
    }
}

@Composable
fun NavBar(tab: Int, modifier: Modifier, onTab: (Int) -> Unit) {
    val p = pal()
    val tabs = listOf(Icons.Rounded.PhotoLibrary to "Photos", Icons.Rounded.PhotoAlbum to "Albums", Icons.Rounded.Search to "Search", Icons.Rounded.AutoAwesomeMosaic to "Library")
    Row(modifier.navigationBarsPadding().padding(bottom = 12.dp).clip(RoundedCornerShape(30.dp)).background(p.surface2.copy(alpha = 0.96f)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        tabs.forEachIndexed { i, (ic, l) ->
            val sel = i == tab
            Row(Modifier.clip(RoundedCornerShape(24.dp)).background(if (sel) p.accent else Color.Transparent).clickable { onTab(i) }.padding(horizontal = if (sel) 18.dp else 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Ic(ic, l, if (sel) p.onAccent else p.sub, 22.dp)
                if (sel) Text(l, style = T.small, color = p.onAccent)
            }
        }
    }
}

@Composable
fun PartialBanner(a: MainActivity) {
    val p = pal()
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        Row(Modifier.statusBarsPadding().padding(top = 70.dp, start = 12.dp, end = 12.dp).clip(RoundedCornerShape(16.dp)).background(p.surface2).clickable { a.requestPerms() }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic(Icons.Rounded.Warning, null, p.accent, 20.dp); Spacer(Modifier.width(10.dp))
            Text("Limited access: only photos you picked are shown. Tap to allow all.", style = T.small, color = p.text)
        }
    }
}

@Composable
fun Onboarding(a: MainActivity) {
    val p = pal()
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(28.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(36.dp))
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)).background(Brush.linearGradient(listOf(p.accent, p.accent.copy(alpha = 0.5f)))), Alignment.Center) { Ic(Icons.Rounded.Diamond, null, Color.White, 52.dp) }
        Spacer(Modifier.height(24.dp))
        Text("Prism", style = T.display.copy(fontSize = 40.sp), color = p.text)
        Text("Your photos. Your phone. Nobody else.", style = T.body, color = p.sub, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(32.dp))
        Promise(Icons.Rounded.WifiOff, "Zero network", "The app has no internet permission. It physically cannot upload anything.")
        Promise(Icons.Rounded.Block, "Zero ads, zero trackers", "No ads, no analytics, no accounts.")
        Promise(Icons.Rounded.Lock, "Private vault", "Encrypted with your phone's fingerprint / PIN.")
        Promise(Icons.Rounded.Photo, "What we ask for", "Photos & videos access to show them, and media location so photos can show where they were taken (read only, stays on device).")
        Spacer(Modifier.height(28.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.accent).clickable { a.requestPerms() }.padding(16.dp), Alignment.Center) { Text("Allow access to photos", style = T.head, color = p.onAccent) }
        if (!a.granted) Text("If you chose “Don’t allow”, open Android Settings → Apps → Prism → Permissions.", style = T.small, color = p.sub, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp).clickable {
            a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.packageName, null)))
        })
    }
}

@Composable
private fun Promise(icon: ImageVector, t: String, s: String) {
    val p = pal()
    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(p.accent.copy(alpha = 0.16f)), Alignment.Center) { Ic(icon, null, p.accent, 22.dp) }
        Column(Modifier.padding(start = 14.dp)) { Text(t, style = T.head.copy(fontSize = 16.sp), color = p.text); Text(s, style = T.body, color = p.sub) }
    }
}

@Composable
fun LockScreen(a: MainActivity) {
    val p = pal(); var msg by remember { mutableStateOf("") }
    fun go() {
        val auth = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val bp = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { a.locked = false }
            override fun onAuthenticationError(c: Int, m: CharSequence) { msg = m.toString() }
        })
        bp.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Prism").setAllowedAuthenticators(auth).build())
    }
    LaunchedEffect(Unit) { go() }
    Column(Modifier.fillMaxSize().background(p.bg).clickable(enabled = false) {}, Arrangement.Center, Alignment.CenterHorizontally) {
        Ic(Icons.Rounded.Lock, null, p.accent, 64.dp); Spacer(Modifier.height(16.dp))
        Text("Prism is locked", style = T.title, color = p.text)
        if (msg.isNotEmpty()) Text(msg, style = T.small, color = p.sub, modifier = Modifier.padding(8.dp))
        Spacer(Modifier.height(20.dp)); Chip("Unlock", true, Icons.Rounded.LockOpen) { go() }
    }
}

@Composable
fun CollScreen(r: Route.Coll) {
    val list = remember(r, Lib.items, Lib.favs) {
        r.list?.let { l -> val ids = Lib.items.asSequence().map { it.id }.toHashSet(); if (r.id.startsWith("static")) l else l.filter { it.id in ids } }
            ?: if (r.id == "bucket") Lib.items.filter { it.bucketId == r.bucketId } else Lib.coll(r.id)?.let { c -> Lib.items.filter(c.pred) } ?: emptyList()
    }
    if (list.isEmpty()) Column { Header(r.title, null, { Nav.pop() }); Empty(Icons.Rounded.PhotoLibrary, "Nothing here", "No items in ${r.title} yet.") }
    else GridScreen(r.title, "${nItems(list.size)} · ${fmtSize(list.sumOf { it.size })}", list, { Nav.pop() }, grouped = true, headerExtra = {
        IconBtn(Icons.Rounded.Slideshow, "Slideshow", { Nav.push(Route.Slideshow(list, 0)) })
    })
}

@Composable
fun TrashScreen() {
    val p = pal(); var ask by remember { mutableStateOf(false) }
    val list = Lib.trash
    Column {
        if (list.isEmpty()) { Header("Trash", null, { Nav.pop() }); Empty(Icons.Rounded.DeleteSweep, "Trash is empty", "Deleted photos stay here for 30 days so you can bring them back.") }
        else GridScreen("Trash", "${nItems(list.size)} · removed automatically after 30 days", list, { Nav.pop() }, trashMode = true, headerExtra = {
            IconBtn(Icons.Rounded.DeleteForever, "Empty trash", { ask = true }, p.danger)
        })
    }
    if (ask) ConfirmDialog("Empty trash?", "${list.size} items will be deleted permanently.", "Empty", true, { ask = false }) { Ops.deleteForever(list) }
}

@Composable
fun AlbumsTab(bottomPad: androidx.compose.ui.unit.Dp) {
    val p = pal()
    val albums = remember(Lib.items) { Lib.albums() }
    val steps = Lib.meta.size / 500
    val colls = remember(Lib.items, Lib.favs, steps) { Lib.collections.map { c -> c to Lib.items.filter(c.pred) }.filter { it.second.isNotEmpty() } }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = bottomPad + 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(2) }) { Header("Albums", "${albums.size} folders on this phone") }
        item(span = { GridItemSpan(2) }) {
            Column {
                Text("Smart collections", style = T.head, color = p.sub, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(colls, key = { it.first.id }) { (c, l) ->
                        Box(Modifier.size(118.dp).clip(RoundedCornerShape(18.dp)).clickable { Nav.push(Route.Coll(c.id, c.title, l)) }) {
                            Thumb(l[0], 256, Modifier.fillMaxSize())
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
                            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) { Text(c.title, style = T.head, color = Color.White, maxLines = 1); Text("${l.size}", style = T.small, color = Color(0xCCFFFFFF)) }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text("Device folders", style = T.head, color = p.sub, modifier = Modifier.padding(start = 6.dp))
            }
        }
        items(albums, key = { it.bucketId }) { a ->
            Column(Modifier.clickable { Nav.push(Route.Coll("bucket", a.name, null, a.bucketId)) }) {
                Thumb(a.cover, 384, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)))
                Text(a.name, style = T.head, color = p.text, maxLines = 1, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                Text("${a.count} · ${fmtSize(a.bytes)}", style = T.small, color = p.sub, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
}

@Composable
fun LibraryTab() {
    val p = pal()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 110.dp)) {
        Header("Library", "Tools for a tidy, private gallery")
        val bytes = Lib.items.sumOf { it.size }
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(p.surface2).padding(18.dp)) {
            Stat("${Lib.items.count { !it.video }}", "photos", Modifier.weight(1f)); Stat("${Lib.items.count { it.video }}", "videos", Modifier.weight(1f)); Stat(fmtSize(bytes), "used", Modifier.weight(1f)); Stat("${Lib.favs.size}", "favorites", Modifier.weight(1f))
        }
        if (Lib.indexTotal > 0 && Lib.indexed < Lib.indexTotal) Text("Reading locations & camera info… ${Lib.indexed}/${Lib.indexTotal}", style = T.small, color = p.sub, modifier = Modifier.padding(20.dp, 10.dp))
        SectionTitle("Rediscover")
        RowItem(Icons.Rounded.AutoAwesome, "Memories & highlights", "On this day, trips, best of each month", p.accent, { Nav.push(Route.Memories) })
        RowItem(Icons.Rounded.Map, "Map", "Where your photos were taken (works offline)", Color(0xFF2E9BFF), { Nav.push(Route.Map) })
        RowItem(Icons.Rounded.Place, "Places", "Name and browse locations", Color(0xFF14C8A5), { Nav.push(Route.Places) })
        SectionTitle("Private")
        RowItem(Icons.Rounded.Lock, "Vault", "Encrypted, fingerprint / PIN protected", Color(0xFFFF8A3D), { Nav.push(Route.Vault) })
        SectionTitle("Clean up")
        RowItem(Icons.Rounded.CleaningServices, "Clean up", "Duplicates, similar shots, large files, storage", Color(0xFFFF4D8D), { Nav.push(Route.Cleanup) })
        RowItem(Icons.Rounded.Delete, "Trash", "${nItems(Lib.trash.size)} · restore within 30 days", p.sub, { Nav.push(Route.Trash) })
        SectionTitle("App")
        RowItem(Icons.Rounded.Settings, "Settings", "Theme, lock, privacy, permissions", p.sub, { Nav.push(Route.Settings) })
    }
}

@Composable private fun Stat(v: String, l: String, m: Modifier) { Column(m, horizontalAlignment = Alignment.CenterHorizontally) { Text(v, style = T.title, color = pal().text); Text(l, style = T.small, color = pal().sub) } }

@Composable
fun SettingsScreen() {
    val p = pal(); val ctx = LocalContext.current; val act = Ops.host
    val perms = remember { ctx.packageManager.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions?.toList() ?: emptyList() }
    var lockFail by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
        Header("Settings", null, { Nav.pop() })
        SectionTitle("Appearance")
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("System", "Light", "Dark", "AMOLED").forEachIndexed { i, n -> Chip(n, Prefs.theme == i) { Prefs.theme = i; Prefs.save() } }
        }
        Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ACCENTS.forEachIndexed { i, c -> Box(Modifier.size(34.dp).clip(CircleShape).background(c).clickable { Prefs.accent = i; Prefs.save() }, Alignment.Center) { if (Prefs.accent == i) Ic(Icons.Rounded.Check, null, Color.White, 18.dp) } }
        }
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Photos per row", style = T.body, color = p.text, modifier = Modifier.weight(1f))
            (2..7).forEach { n -> Chip("$n", Prefs.cols == n) { Prefs.cols = n; Prefs.save() } }
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow("Show favorite hearts on thumbnails", Prefs.showFavBadge) { Prefs.showFavBadge = it; Prefs.save() }
        SectionTitle("Privacy & security")
        SwitchRow("App lock (fingerprint / PIN)", Prefs.lock) { on ->
            if (on && !act.canLock()) lockFail = true else { Prefs.lock = on; Prefs.save() }
        }
        if (lockFail) Text("Set a screen lock or fingerprint in Android Settings first.", style = T.small, color = p.danger, modifier = Modifier.padding(horizontal = 20.dp))
        if (Prefs.lock) Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Lock after", style = T.body, color = p.text, modifier = Modifier.weight(1f))
            listOf(0 to "Instant", 30 to "30 s", 120 to "2 min", 600 to "10 min").forEach { (s, l) -> Chip(l, Prefs.lockTimeout == s) { Prefs.lockTimeout = s; Prefs.save() } }
        }
        SwitchRow("Block screenshots & hide in recent apps", Prefs.secure) { Prefs.secure = it; Prefs.save()
            if (it) act.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) else act.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
        SwitchRow("Remove location when sharing", Prefs.stripShare) { Prefs.stripShare = it; Prefs.save() }
        SectionTitle("Slideshow")
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Seconds per photo", style = T.body, color = p.text, modifier = Modifier.weight(1f))
            listOf(2, 3, 5, 8).forEach { s -> Chip("$s", Prefs.slideSecs == s) { Prefs.slideSecs = s; Prefs.save() } }
        }
        SwitchRow("Shuffle", Prefs.slideShuffle) { Prefs.slideShuffle = it; Prefs.save() }
        SectionTitle("Permissions this app has")
        Column(Modifier.padding(horizontal = 20.dp)) {
            val netPerm = perms.any { it.contains("INTERNET") }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (netPerm) p.danger.copy(alpha = 0.15f) else p.ok.copy(alpha = 0.15f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic(if (netPerm) Icons.Rounded.Warning else Icons.Rounded.VerifiedUser, null, if (netPerm) p.danger else p.ok, 24.dp); Spacer(Modifier.width(12.dp))
                Text(if (netPerm) "This build requests network access!" else "No internet / network permission. This app cannot send data anywhere.", style = T.head, color = p.text)
            }
            Spacer(Modifier.height(10.dp))
            perms.forEach { Text("• " + it.substringAfterLast('.') + "  —  " + permWhy(it), style = T.small, color = p.sub, modifier = Modifier.padding(vertical = 2.dp)) }
        }
        SectionTitle("About")
        Text("Prism 1.0.0 · no ads · no analytics · no accounts · no backups to any cloud.", style = T.body, color = p.sub, modifier = Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(10.dp))
        Chip("Open Android app permissions", false, Icons.Rounded.OpenInNew) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) }
    }
}

private fun permWhy(p: String) = when {
    p.endsWith("READ_MEDIA_IMAGES") -> "show your photos"
    p.endsWith("READ_MEDIA_VIDEO") -> "show your videos"
    p.endsWith("READ_MEDIA_VISUAL_USER_SELECTED") -> "limited (picked) access on Android 14+"
    p.endsWith("ACCESS_MEDIA_LOCATION") -> "read GPS in photos (never sent anywhere)"
    p.endsWith("USE_BIOMETRIC") -> "fingerprint for vault & app lock"
    else -> "system"
}

@Composable
private fun SwitchRow(label: String, v: Boolean, on: (Boolean) -> Unit) {
    val p = pal()
    Row(Modifier.fillMaxWidth().clickable { on(!v) }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = T.body, color = p.text, modifier = Modifier.weight(1f))
        Switch(v, on, colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = Color.White))
    }
}
