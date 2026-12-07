package me.sakib.prism

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

object Searcher {
    class Query(val preds: List<(MediaItem) -> Boolean>, val description: List<String>)

    private val monthNames = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun parse(q: String): Query {
        val preds = ArrayList<(MediaItem) -> Boolean>(); val desc = ArrayList<String>()
        val toks = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val now = System.currentTimeMillis(); val day = 86400000L
        var i = 0
        var yearTok: Int? = null; var monTok: Int? = null
        while (i < toks.size) {
            val t = toks[i]; i++
            val nxt = toks.getOrNull(i)
            when {
                t == "video" || t == "videos" -> { preds.add { it.video }; desc.add("videos") }
                t == "photo" || t == "photos" || t == "image" || t == "images" || t == "pictures" -> { preds.add { !it.video }; desc.add("photos") }
                t == "screenshot" || t == "screenshots" -> { preds.add { it.isScreenshot }; desc.add("screenshots") }
                t == "raw" -> { preds.add { it.isRaw }; desc.add("RAW") }
                t == "gif" || t == "gifs" -> { preds.add { it.isGif }; desc.add("GIFs") }
                t == "selfie" || t == "selfies" -> { preds.add { it.isSelfie }; desc.add("selfies") }
                t == "panorama" || t == "panoramas" -> { preds.add { it.isPano }; desc.add("panoramas") }
                t == "fav" || t == "favs" || t == "favorite" || t == "favorites" || t == "favourite" || t == "favourites" -> { preds.add { it.id in Lib.favs }; desc.add("favorites") }
                t == "location" || t == "gps" || t == "geotagged" -> { preds.add { Lib.meta[it.id]?.hasGps == true }; desc.add("with location") }
                t == "today" -> { val k = Dt.dayKey(now); preds.add { Dt.dayKey(it.date) == k }; desc.add("today") }
                t == "yesterday" -> { val k = Dt.dayKey(now - day); preds.add { Dt.dayKey(it.date) == k }; desc.add("yesterday") }
                (t == "last" || t == "this" || t == "past") && nxt in listOf("week", "month", "year", "7", "30") -> {
                    i++
                    val span = when (nxt) { "week", "7" -> 7L * day; "month", "30" -> 30L * day; else -> 365L * day }
                    if (t == "this" && nxt == "year") { val y = Dt.parts(now)[0]; preds.add { Dt.parts(it.date)[0] == y }; desc.add("this year") }
                    else { preds.add { now - it.date <= span }; desc.add("$t $nxt") }
                }
                t == "week" -> { preds.add { now - it.date <= 7 * day }; desc.add("last 7 days") }
                t.length == 4 && t.toIntOrNull() in 1990..2100 -> { yearTok = t.toInt() }
                t.length >= 3 && monthNames.any { t.startsWith(it) } && Dt.monthIdx(t) >= 0 -> { monTok = Dt.monthIdx(t) }
                t.startsWith(">") || t.startsWith("<") -> {
                    val m = Regex("([<>])\\s*(\\d+(?:\\.\\d+)?)\\s*(kb|mb|gb)?").matchEntire(t)
                    if (m != null) {
                        val mult = when (m.groupValues[3]) { "kb" -> 1024.0; "gb" -> 1073741824.0; else -> 1048576.0 }
                        val lim = (m.groupValues[2].toDouble() * mult).toLong(); val gt = m.groupValues[1] == ">"
                        preds.add { if (gt) it.size > lim else it.size < lim }; desc.add(t)
                    }
                }
                t == "large" || t == "big" -> { preds.add { it.size >= 20L * 1048576 }; desc.add("large (≥ 20 MB)") }
                t.startsWith("#") && t.length > 1 -> { val ids = Lib.tagIds(t.substring(1)); preds.add { it.id in ids }; desc.add(t) }
                t.startsWith("ext:") -> { val e = t.substring(4); preds.add { it.name.endsWith(".$e", true) }; desc.add(t) }
                else -> {
                    val ids = Lib.tagIds(t)
                    val placeIds = Analyze.placeMatches(t)
                    preds.add { it.name.lowercase().contains(t) || it.bucket.lowercase().contains(t) || it.mime.contains(t) || it.id in ids || it.id in placeIds ||
                        (Lib.meta[it.id]?.let { m -> m.make.lowercase().contains(t) || m.model.lowercase().contains(t) } == true) }
                    desc.add("“$t”")
                }
            }
        }
        val y = yearTok; val mo = monTok
        if (y != null || mo != null) {
            preds.add { val p = Dt.parts(it.date); (y == null || p[0] == y) && (mo == null || p[1] == mo) }
            desc.add(listOfNotNull(mo?.let { Dt.monthName(it) }, y?.toString()).joinToString(" "))
        }
        return Query(preds, desc)
    }

    fun run(q: String): List<MediaItem> {
        val query = parse(q); if (query.preds.isEmpty()) return emptyList()
        return Lib.items.filter { it -> query.preds.all { p -> p(it) } }
    }
}

@Composable
fun SearchScreen(overlay: Boolean) {
    val p = pal()
    var q by remember { mutableStateOf("") }
    val res = remember(q, Lib.items, Lib.favs, Lib.rev) { if (q.isBlank()) emptyList() else Searcher.run(q) }
    val fr = remember { FocusRequester() }
    var selecting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (overlay) IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { Nav.pop() })
                Row(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(p.surface2).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(Icons.Rounded.Search, null, p.sub, 20.dp); Spacer(Modifier.width(10.dp))
                    BasicTextField(q, { q = it }, Modifier.weight(1f).focusRequester(fr), singleLine = true, textStyle = TextStyle(color = p.text, fontSize = 16.sp),
                        cursorBrush = SolidColor(p.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(),
                        decorationBox = { inner -> if (q.isEmpty()) Text("Try “videos 2024”, “jan beach”, “>10mb”, “#family”", style = T.body, color = p.sub, maxLines = 1); inner() })
                    if (q.isNotEmpty()) IconBtn(Icons.Rounded.Close, "Clear", { q = "" }, p.sub, size = 28.dp)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("photos", "videos", "favorites", "screenshots", "selfies", "raw", "gifs", "location", "last week", "last month", "this year", ">10mb").forEach { s ->
                    Chip(s, q.split(" ").contains(s) || q.contains(s)) { q = if (q.contains(s)) q.replace(s, "").replace("  ", " ").trim() else (q.trim() + " " + s).trim() }
                }
            }
        }
        if (q.isBlank()) Empty(Icons.Rounded.ManageSearch, "Search everything on-device", "Combine words: type, year, month, size, folder, file name, place, #tags.\nNothing leaves your phone.")
        else if (res.isEmpty()) Empty(Icons.Rounded.SearchOff, "No matches", "Try fewer words.")
        else GridScreen("", "${res.size} results", res, null, bottomPad = if (overlay) 0.dp else 92.dp, onSelecting = { selecting = it }, headerExtra = {}, grouped = true)
    }
}
