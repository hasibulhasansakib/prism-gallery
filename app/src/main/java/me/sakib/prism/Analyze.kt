package me.sakib.prism

import android.graphics.Bitmap
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

object Analyze {
    class Place(val key: String, val lat: Double, val lon: Double, val items: List<MediaItem>) {
        val name: String get() = Lib.placeName(key) ?: "%.2f°%s, %.2f°%s".format(abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "W")
    }
    private var cacheKey = ""
    private var cache: List<Place> = emptyList()
    fun cellKey(lat: Double, lon: Double) = "${(lat * 4).roundToInt()}_${(lon * 4).roundToInt()}"

    fun places(): List<Place> {
        val k = "${Lib.items.size}_${Lib.meta.size}_${Lib.rev}"
        if (k == cacheKey) return cache
        val m = HashMap<String, MutableList<MediaItem>>(); val sums = HashMap<String, DoubleArray>()
        for (it in Lib.items) {
            val md = Lib.meta[it.id] ?: continue
            if (!md.hasGps || (md.lat == 0.0 && md.lon == 0.0)) continue
            val ck = cellKey(md.lat, md.lon)
            m.getOrPut(ck) { ArrayList() }.add(it)
            val s = sums.getOrPut(ck) { DoubleArray(2) }; s[0] += md.lat; s[1] += md.lon
        }
        cache = m.map { (ck, l) -> Place(ck, sums[ck]!![0] / l.size, sums[ck]!![1] / l.size, l) }.sortedByDescending { it.items.size }
        cacheKey = k
        return cache
    }
    fun placeMatches(t: String): Set<Long> {
        if (t.length < 3) return emptySet()
        val out = HashSet<Long>()
        for (p in places()) { val n = Lib.placeName(p.key) ?: continue; if (n.lowercase().contains(t)) p.items.forEach { out.add(it.id) } }
        return out
    }

    fun bestFirst(g: List<MediaItem>): List<MediaItem> =
        g.sortedWith(compareByDescending<MediaItem> { it.id in Lib.favs }.thenByDescending { it.w.toLong() * it.h }.thenByDescending { it.size }.thenByDescending { it.date })

    // ---- memories ----
    class Memory(val id: String, val title: String, val sub: String, val items: List<MediaItem>)
    fun memories(): List<Memory> {
        val out = ArrayList<Memory>(); val now = System.currentTimeMillis(); val cur = Dt.parts(now)
        val day = 86400000L
        // On this day (±3 days), earlier years
        val byYear = LinkedHashMap<Int, MutableList<MediaItem>>()
        for (it in Lib.items) {
            val p = Dt.parts(it.date); if (p[0] >= cur[0]) continue
            val d = abs(((now - it.date) % (365L * day + day / 4)).let { r -> minOf(r, 365L * day - r) })
            if (d <= 3 * day) byYear.getOrPut(p[0]) { ArrayList() }.add(it)
        }
        for ((y, l) in byYear.toSortedMap(compareByDescending { it })) if (l.size >= 3) out.add(Memory("otd$y", "${cur[0] - y} year${if (cur[0] - y > 1) "s" else ""} ago", "On this day · ${l.size} items", pick(l, 40)))
        // Trips: GPS clusters of consecutive days away from the home cell
        val pl = places()
        if (pl.isNotEmpty()) {
            val home = pl[0].key
            val gps = Lib.items.filter { Lib.meta[it.id]?.hasGps == true }.sortedBy { it.date }
            var run = ArrayList<MediaItem>()
            fun flush() {
                if (run.size >= 6) {
                    val m = Lib.meta[run[0].id]!!; val name = Lib.placeName(cellKey(m.lat, m.lon)) ?: "%.1f, %.1f".format(m.lat, m.lon)
                    out.add(Memory("trip${run[0].id}", "Trip · $name", "${Dt.monthShort(run.first().date)} · ${run.size} items", pick(run, 40)))
                }
                run = ArrayList()
            }
            for (it in gps) {
                val m = Lib.meta[it.id]!!; val away = cellKey(m.lat, m.lon) != home
                if (!away) { flush(); continue }
                if (run.isNotEmpty() && it.date - run.last().date > 2 * day) flush()
                run.add(it)
            }
            flush()
        }
        // Best of month
        val byMonth = Lib.items.groupBy { Dt.monthKey(it.date) }.filter { it.value.size >= 10 }.toSortedMap(compareByDescending { it })
        var n = 0
        for ((_, l) in byMonth) { if (n++ >= 8) break; out.add(Memory("mon${Dt.monthKey(l[0].date)}", "Best of ${Dt.monthLabel(l[0].date)}", "${l.size} items", pick(l, 40))) }
        // This week
        val wk = Lib.items.filter { now - it.date < 7 * day }
        if (wk.size >= 3) out.add(0, Memory("week", "This week", "${wk.size} items", wk))
        return out
    }
    private fun pick(l: List<MediaItem>, max: Int): List<MediaItem> {
        if (l.size <= max) return l.sortedBy { it.date }
        val favs = l.filter { it.id in Lib.favs }; val rest = l.filter { it.id !in Lib.favs }
        val step = rest.size.toFloat() / (max - favs.size).coerceAtLeast(1)
        val s = ArrayList(favs); var i = 0f; while (s.size < max && i < rest.size) { s.add(rest[i.toInt()]); i += step }
        return s.sortedBy { it.date }
    }

    // ---- storage ----
    class Stat(val label: String, val count: Int, val bytes: Long)
    fun byType(): List<Stat> {
        val it = Lib.items
        return listOf(
            Stat("Photos", it.count { x -> !x.video && !x.isScreenshot && !x.isRaw }, it.filter { x -> !x.video && !x.isScreenshot && !x.isRaw }.sumOf { x -> x.size }),
            Stat("Videos", it.count { x -> x.video }, it.filter { x -> x.video }.sumOf { x -> x.size }),
            Stat("Screenshots", it.count { x -> x.isScreenshot }, it.filter { x -> x.isScreenshot }.sumOf { x -> x.size }),
            Stat("RAW", it.count { x -> x.isRaw }, it.filter { x -> x.isRaw }.sumOf { x -> x.size }),
        ).filter { it.count > 0 }
    }
    fun byAlbum(): List<Stat> = Lib.albums().sortedByDescending { it.bytes }.take(10).map { Stat(it.name, it.count, it.bytes) }
    fun byYear(): List<Stat> = Lib.items.groupBy { Dt.parts(it.date)[0] }.map { (y, l) -> Stat("$y", l.size, l.sumOf { it.size }) }.sortedByDescending { it.label }
}

object Scan {
    var running by mutableStateOf(false)
    var phase by mutableStateOf("")
    var progress by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var done by mutableStateOf(false)
    var exact by mutableStateOf<List<List<MediaItem>>>(emptyList())
    var similar by mutableStateOf<List<List<MediaItem>>>(emptyList())

    fun start() {
        if (running) return
        running = true; done = false; progress = 0
        Lib.scope.launch(Dispatchers.IO) {
            val all = Lib.items
            // ---- exact duplicates: same size + dimensions, confirmed by SHA-256 ----
            phase = "Finding exact duplicates"
            val cand = all.filter { it.size > 0 }.groupBy { Triple(it.size, it.w, it.h) }.values.filter { it.size > 1 }
            total = cand.sumOf { it.size }; progress = 0
            val known = HashMap<Long, String>()
            Lib.db.readableDatabase.rawQuery("SELECT id,size,sha FROM hash WHERE sha IS NOT NULL", null).use { c -> while (c.moveToNext()) known[c.getLong(0)] = c.getLong(1).toString() + ":" + c.getString(2) }
            val exactGroups = ArrayList<List<MediaItem>>()
            for (g in cand) {
                val bySha = HashMap<String, MutableList<MediaItem>>()
                for (it in g) {
                    val kk = known[it.id]; val sha = if (kk != null && kk.startsWith("${it.size}:")) kk.substringAfter(':') else sha256(it).also { s ->
                        if (s != null) Lib.db.writableDatabase.execSQL("INSERT OR REPLACE INTO hash(id,size,mtime,sha,dh) VALUES(?,?,0,?,(SELECT dh FROM hash WHERE id=?))", arrayOf(it.id, it.size, s, it.id)) }
                    progress++
                    if (sha != null) bySha.getOrPut(sha) { ArrayList() }.add(it)
                }
                bySha.values.filter { it.size > 1 }.forEach { exactGroups.add(Analyze.bestFirst(it)) }
            }
            withContext(Dispatchers.Main) { exact = exactGroups.sortedByDescending { g -> g.sumOf { it.size } } }
            val exactDrop = exactGroups.flatMap { it.drop(1) }.map { it.id }.toHashSet()

            // ---- similar photos: dHash + banding + hamming ----
            phase = "Finding similar photos"
            val photos = all.filter { !it.video && it.id !in exactDrop && !it.isRaw }
            total = photos.size; progress = 0
            val hashes = HashMap<Long, Long>(); val cols = HashMap<Long, Long>()
            Lib.db.readableDatabase.rawQuery("SELECT id,dh,dc FROM hash WHERE dh IS NOT NULL AND dc IS NOT NULL", null).use { c -> while (c.moveToNext()) { hashes[c.getLong(0)] = c.getLong(1); cols[c.getLong(0)] = c.getLong(2) } }
            val pending = ArrayList<Triple<Long, Long, Long>>()
            val flat = HashSet<Long>()
            val todo = photos.filter { it.id !in hashes }
            progress = photos.size - todo.size
            for (chunk in todo.chunked(48)) {
                val res = coroutineScope { chunk.map { it -> async(Dispatchers.IO) { it to dhash(it) } }.awaitAll() }
                for ((it, h) in res) if (h == null) flat.add(it.id) else { hashes[it.id] = h.first; cols[it.id] = h.second; pending.add(Triple(it.id, h.first, h.second)) }
                progress += chunk.size
                if (pending.size >= 300) { saveHashes(pending); pending.clear() }
            }
            saveHashes(pending)
            val ids = photos.filter { hashes.containsKey(it.id) }
            // greedy clustering around a seed (no chaining): joins a cluster only if close to its first photo
            val bandMap = HashMap<Long, MutableList<Int>>()
            val clusterOf = IntArray(ids.size) { -1 }
            val clusters = ArrayList<MutableList<MediaItem>>()
            for (i in ids.indices) {
                val h = hashes[ids[i].id]!!; var found = -1
                outer@ for (b in 0 until 4) {
                    val list = bandMap[((h ushr (b * 16)) and 0xFFFF) or (b.toLong() shl 20)] ?: continue
                    for (s in list) {
                        val o = ids[s]
                        if (java.lang.Long.bitCount(h xor hashes[o.id]!!) <= 4 && colorClose(cols[ids[i].id]!!, cols[o.id]!!) && ratioClose(ids[i], o)) { found = clusterOf[s]; break@outer }
                    }
                }
                if (found >= 0) { clusterOf[i] = found; clusters[found].add(ids[i]) }
                else {
                    clusterOf[i] = clusters.size; clusters.add(arrayListOf(ids[i]))
                    for (b in 0 until 4) { val l = bandMap.getOrPut(((h ushr (b * 16)) and 0xFFFF) or (b.toLong() shl 20)) { ArrayList() }; if (l.size < 80) l.add(i) }
                }
            }
            val sim = clusters.filter { it.size > 1 }.map { Analyze.bestFirst(it) }.sortedByDescending { it.size }
            withContext(Dispatchers.Main) { similar = sim; running = false; done = true }
        }
    }

    private fun ratioClose(a: MediaItem, b: MediaItem): Boolean {
        if (a.w == 0 || b.w == 0 || a.h == 0 || b.h == 0) return true
        return abs(a.w.toFloat() / a.h - b.w.toFloat() / b.h) < 0.06f
    }
    private fun saveHashes(l: List<Triple<Long, Long, Long>>) {
        if (l.isEmpty()) return
        val w = Lib.db.writableDatabase; w.beginTransaction()
        try { for ((id, h, c) in l) w.execSQL("INSERT OR REPLACE INTO hash(id,size,mtime,sha,dh,dc) VALUES(?,0,0,(SELECT sha FROM hash WHERE id=?),?,?)", arrayOf(id, id, h, c)); w.setTransactionSuccessful() } finally { w.endTransaction() }
    }
    private fun colorClose(a: Long, b: Long): Boolean {
        for (k in 0 until 7) { val x = (a ushr (k * 8)) and 255; val y = (b ushr (k * 8)) and 255; if (abs(x - y) > (if (k < 3) 9 else 14)) return false }
        return true
    }
    private fun sha256(it: MediaItem): String? = try {
        val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(128 * 1024)
        Lib.app.contentResolver.openInputStream(it.uri)!!.use { s -> while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        md.digest().joinToString("") { b -> "%02x".format(b) }
    } catch (e: Exception) { null }

    /** 64-bit difference hash + coarse colour signature from a tiny thumbnail; null for near-uniform images (they would match everything) */
    private fun dhash(it: MediaItem): Pair<Long, Long>? = try {
        val t = Lib.app.contentResolver.loadThumbnail(it.uri, Size(96, 96), null)
        val s = Bitmap.createScaledBitmap(t.copy(Bitmap.Config.ARGB_8888, false), 9, 8, true)
        val g = IntArray(72); var mn = 255; var mx = 0; var sr = 0L; var sg = 0L; var sb = 0L; val q = LongArray(4); val qn = IntArray(4)
        for (y in 0 until 8) for (x in 0 until 9) {
            val c = s.getPixel(x, y); val r = c shr 16 and 255; val gg = c shr 8 and 255; val bb = c and 255
            val v = (r * 299 + gg * 587 + bb * 114) / 1000; g[y * 9 + x] = v; mn = minOf(mn, v); mx = maxOf(mx, v); sr += r; sg += gg; sb += bb
            val qi = (if (y < 4) 0 else 2) + (if (x < 4) 0 else 1); q[qi] += v.toLong(); qn[qi]++
        }
        if (mx - mn < 12) null else {
            var h = 0L; var bit = 0
            for (y in 0 until 8) for (x in 0 until 8) { if (g[y * 9 + x] < g[y * 9 + x + 1]) h = h or (1L shl bit); bit++ }
            var col = (sr / 72) or ((sg / 72) shl 8) or ((sb / 72) shl 16)
            for (i in 0 until 4) col = col or ((q[i] / qn[i].coerceAtLeast(1)) shl (24 + i * 8))
            h to col
        }
    } catch (e: Exception) { null }
}
