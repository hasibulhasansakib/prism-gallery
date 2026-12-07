package me.sakib.prism

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

data class MediaItem(
    val id: Long, val name: String, val date: Long, val added: Long, val mime: String,
    val size: Long, val w: Int, val h: Int, val dur: Long, val bucketId: Long,
    val bucket: String, val path: String, val video: Boolean, val expires: Long = 0L,
) {
    val uri: Uri by lazy(LazyThreadSafetyMode.NONE) {
        ContentUris.withAppendedId(
            if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
    }
    private val ext: String get() = name.substringAfterLast('.', "").lowercase()
    val isScreenshot: Boolean get() = !video && (path.contains("screenshot", true) || name.startsWith("Screenshot", true))
    val isRaw: Boolean get() = ext in RAW_EXT
    val isGif: Boolean get() = mime == "image/gif"
    val isPano: Boolean get() = !video && w > 0 && h > 0 && (w.toFloat() / h > 2.4f || h.toFloat() / w > 2.4f) && !isScreenshot
    val isLarge: Boolean get() = size >= 50L * 1024 * 1024
    val isSelfie: Boolean get() = !video && (path.contains("selfie", true) || name.contains("selfie", true) || bucket.contains("selfie", true) || name.contains("_front", true))
    val isHdrOrMotion: Boolean get() = name.contains("MVIMG") || name.contains("MP_")
    companion object { val RAW_EXT = setOf("dng", "arw", "nef", "cr2", "cr3", "orf", "rw2", "raf", "pef", "srw") }
}

data class Meta(val lat: Double, val lon: Double, val make: String, val model: String, val hasGps: Boolean)

object Prefs {
    private lateinit var sp: android.content.SharedPreferences
    fun init(c: Context) {
        sp = c.getSharedPreferences("prism", Context.MODE_PRIVATE)
        theme = sp.getInt("theme", 0); accent = sp.getInt("accent", 0); cols = sp.getInt("cols", 4)
        lock = sp.getBoolean("lock", false); lockTimeout = sp.getInt("lockTimeout", 30)
        secure = sp.getBoolean("secure", false); stripShare = sp.getBoolean("stripShare", true)
        showFavBadge = sp.getBoolean("favBadge", true); square = sp.getBoolean("square", true)
        onboarded = sp.getBoolean("onboarded", false); vaultWarned = sp.getBoolean("vaultWarned", false)
        slideSecs = sp.getInt("slideSecs", 3); slideShuffle = sp.getBoolean("slideShuffle", false)
    }
    var theme by mutableStateOf(0)        // 0 system 1 light 2 dark 3 amoled
    var accent by mutableStateOf(0)
    var cols by mutableStateOf(4)
    var lock by mutableStateOf(false)
    var lockTimeout by mutableStateOf(30)
    var secure by mutableStateOf(false)
    var stripShare by mutableStateOf(true)
    var showFavBadge by mutableStateOf(true)
    var square by mutableStateOf(true)
    var onboarded by mutableStateOf(false)
    var vaultWarned by mutableStateOf(false)
    var slideSecs by mutableStateOf(3)
    var slideShuffle by mutableStateOf(false)
    fun save() = sp.edit().putInt("theme", theme).putInt("accent", accent).putInt("cols", cols).putBoolean("lock", lock)
        .putInt("lockTimeout", lockTimeout).putBoolean("secure", secure).putBoolean("stripShare", stripShare)
        .putBoolean("favBadge", showFavBadge).putBoolean("square", square).putBoolean("onboarded", onboarded)
        .putBoolean("vaultWarned", vaultWarned).putInt("slideSecs", slideSecs).putBoolean("slideShuffle", slideShuffle).apply()
}

class Db(c: Context) : SQLiteOpenHelper(c, "prism.db", null, 2) {
    override fun onCreate(d: SQLiteDatabase) {
        d.execSQL("CREATE TABLE fav(id INTEGER PRIMARY KEY)")
        d.execSQL("CREATE TABLE idx(id INTEGER PRIMARY KEY, mtime INTEGER, lat REAL, lon REAL, make TEXT, model TEXT, gps INTEGER)")
        d.execSQL("CREATE TABLE hash(id INTEGER PRIMARY KEY, size INTEGER, mtime INTEGER, sha TEXT, dh INTEGER, dc INTEGER)")
        d.execSQL("CREATE TABLE tag(id INTEGER, tag TEXT, PRIMARY KEY(id, tag))")
        d.execSQL("CREATE TABLE vault(vid TEXT PRIMARY KEY, name TEXT, mime TEXT, size INTEGER, date INTEGER, w INTEGER, h INTEGER, dur INTEGER, added INTEGER)")
        d.execSQL("CREATE TABLE place(k TEXT PRIMARY KEY, name TEXT)")
    }
    override fun onUpgrade(d: SQLiteDatabase, o: Int, n: Int) { if (o < 2) d.execSQL("ALTER TABLE hash ADD COLUMN dc INTEGER") }
}

class VaultRow(val vid: String, val name: String, val mime: String, val size: Long, val date: Long, val w: Int, val h: Int, val dur: Long, val added: Long) {
    val video get() = mime.startsWith("video")
}

object Lib {
    lateinit var app: Context
    lateinit var db: Db
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    var items by mutableStateOf<List<MediaItem>>(emptyList())
    var trash by mutableStateOf<List<MediaItem>>(emptyList())
    var favs by mutableStateOf<Set<Long>>(emptySet())
    var meta by mutableStateOf<Map<Long, Meta>>(emptyMap())
    var loading by mutableStateOf(true)
    var indexed by mutableStateOf(0)
    var indexTotal by mutableStateOf(0)
    var rev by mutableStateOf(0)

    fun init(c: Context) {
        app = c.applicationContext; db = Db(app)
        val cur = db.readableDatabase.rawQuery("SELECT id FROM fav", null)
        val s = HashSet<Long>(); while (cur.moveToNext()) s.add(cur.getLong(0)); cur.close(); favs = s
    }

    fun toggleFav(ids: Collection<Long>, on: Boolean) {
        val w = db.writableDatabase
        w.beginTransaction()
        try { for (i in ids) if (on) w.insertWithOnConflict("fav", null, ContentValues().apply { put("id", i) }, SQLiteDatabase.CONFLICT_IGNORE) else w.delete("fav", "id=?", arrayOf(i.toString())); w.setTransactionSuccessful() } finally { w.endTransaction() }
        favs = if (on) favs + ids else favs - ids.toSet()
    }

    fun tags(id: Long): List<String> {
        val r = ArrayList<String>(); val c = db.readableDatabase.rawQuery("SELECT tag FROM tag WHERE id=?", arrayOf(id.toString()))
        while (c.moveToNext()) r.add(c.getString(0)); c.close(); return r
    }
    fun addTag(id: Long, t: String) { db.writableDatabase.insertWithOnConflict("tag", null, ContentValues().apply { put("id", id); put("tag", t.trim().lowercase()) }, SQLiteDatabase.CONFLICT_IGNORE); rev++ }
    fun delTag(id: Long, t: String) { db.writableDatabase.delete("tag", "id=? AND tag=?", arrayOf(id.toString(), t)); rev++ }
    fun tagIds(t: String): Set<Long> {
        val s = HashSet<Long>(); val c = db.readableDatabase.rawQuery("SELECT id FROM tag WHERE tag LIKE ?", arrayOf("%${t.lowercase()}%"))
        while (c.moveToNext()) s.add(c.getLong(0)); c.close(); return s
    }
    fun placeName(k: String): String? {
        val c = db.readableDatabase.rawQuery("SELECT name FROM place WHERE k=?", arrayOf(k)); val r = if (c.moveToFirst()) c.getString(0) else null; c.close(); return r
    }
    fun setPlaceName(k: String, n: String) { db.writableDatabase.insertWithOnConflict("place", null, ContentValues().apply { put("k", k); put("name", n) }, SQLiteDatabase.CONFLICT_REPLACE); rev++ }

    private fun query(trashed: Boolean): List<MediaItem> {
        val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.DURATION,
            MediaStore.MediaColumns.BUCKET_ID, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.MediaColumns.DATE_EXPIRES)
        val args = Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,3)")
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (trashed) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
        }
        val out = ArrayList<MediaItem>(4096)
        val names = HashMap<String, String>()
        fun intern(s: String?): String { val v = s ?: ""; return names.getOrPut(v) { v } }
        app.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), cols, args, null)?.use { c ->
            while (c.moveToNext()) {
                val taken = c.getLong(2); val added = c.getLong(3) * 1000; val mod = c.getLong(4) * 1000
                val type = c.getInt(13)
                out.add(MediaItem(c.getLong(0), c.getString(1) ?: "", if (taken > 0) taken else if (mod > 0) mod else added, added,
                    intern(c.getString(5)), c.getLong(6), c.getInt(7), c.getInt(8), c.getLong(9), c.getLong(10),
                    intern(c.getString(11)), intern(c.getString(12)), type == 3, c.getLong(14) * 1000))
            }
        }
        out.sortByDescending { it.date }
        return out
    }

    suspend fun refresh() {
        withContext(Dispatchers.IO) {
            val a = query(false); val t = query(true)
            withContext(Dispatchers.Main) { items = a; trash = t; loading = false; rev++ }
            loadMeta(a)
        }
    }

    private suspend fun loadMeta(all: List<MediaItem>) {
        val known = HashMap<Long, Meta>(); val mt = HashMap<Long, Long>()
        db.readableDatabase.rawQuery("SELECT id,mtime,lat,lon,make,model,gps FROM idx", null).use { c ->
            while (c.moveToNext()) { known[c.getLong(0)] = Meta(c.getDouble(2), c.getDouble(3), c.getString(4) ?: "", c.getString(5) ?: "", c.getInt(6) == 1); mt[c.getLong(0)] = c.getLong(1) }
        }
        val todo = all.filter { !it.video && mt[it.id] != it.size }
        withContext(Dispatchers.Main) { meta = known; indexTotal = todo.size; indexed = 0 }
        if (todo.isEmpty()) return
        var n = 0
        val w = db.writableDatabase
        val batch = ArrayList<Pair<MediaItem, Meta>>()
        fun flush() {
            if (batch.isEmpty()) return
            w.beginTransaction()
            try {
                for ((it, m) in batch) w.insertWithOnConflict("idx", null, ContentValues().apply {
                    put("id", it.id); put("mtime", it.size); put("lat", m.lat); put("lon", m.lon); put("make", m.make); put("model", m.model); put("gps", if (m.hasGps) 1 else 0)
                }, SQLiteDatabase.CONFLICT_REPLACE)
                w.setTransactionSuccessful()
            } finally { w.endTransaction() }
            val nm = HashMap(meta); for ((it, m) in batch) nm[it.id] = m
            batch.clear()
            scope.launch(Dispatchers.Main) { meta = nm; indexed = n }
        }
        for (it in todo) {
            batch.add(it to readMeta(it)); n++
            if (batch.size >= 200) flush()
        }
        flush()
        withContext(Dispatchers.Main) { indexed = indexTotal; rev++ }
    }

    fun readMeta(it: MediaItem): Meta = try {
        val u = try { MediaStore.setRequireOriginal(it.uri) } catch (e: Exception) { it.uri }
        val s = try { app.contentResolver.openInputStream(u) } catch (e: SecurityException) { app.contentResolver.openInputStream(it.uri) }
        s?.use { st ->
            val ex = ExifInterface(st); val ll = ex.latLong
            Meta(ll?.get(0) ?: 0.0, ll?.get(1) ?: 0.0, ex.getAttribute(ExifInterface.TAG_MAKE) ?: "", ex.getAttribute(ExifInterface.TAG_MODEL) ?: "", ll != null)
        } ?: Meta(0.0, 0.0, "", "", false)
    } catch (e: Exception) { Meta(0.0, 0.0, "", "", false) }

    // ---- collections ----
    class Coll(val id: String, val title: String, val pred: (MediaItem) -> Boolean)
    val collections: List<Coll> by lazy {
        listOf(
            Coll("fav", "Favorites") { it.id in favs },
            Coll("video", "Videos") { it.video },
            Coll("shot", "Screenshots") { it.isScreenshot },
            Coll("selfie", "Selfies") { it.isSelfie },
            Coll("raw", "RAW") { it.isRaw },
            Coll("pano", "Panoramas") { it.isPano },
            Coll("gif", "GIFs") { it.isGif },
            Coll("large", "Large files") { it.isLarge },
            Coll("recent", "Last 30 days") { System.currentTimeMillis() - it.date < 30L * 86400000 },
            Coll("gps", "With location") { meta[it.id]?.hasGps == true },
        )
    }
    fun coll(id: String): Coll? = collections.firstOrNull { it.id == id }

    data class Album(val bucketId: Long, val name: String, val count: Int, val cover: MediaItem, val videos: Int, val bytes: Long)
    fun albums(list: List<MediaItem> = items): List<Album> {
        val m = LinkedHashMap<Long, MutableList<MediaItem>>()
        for (i in list) m.getOrPut(i.bucketId) { ArrayList() }.add(i)
        return m.map { (k, v) -> Album(k, v[0].bucket.ifBlank { "Unknown" }, v.size, v[0], v.count { it.video }, v.sumOf { it.size }) }
            .sortedWith(compareByDescending<Album> { it.name == "Camera" }.thenByDescending { it.count })
    }
}

// ----- date helpers -----
object Dt {
    private val cal = Calendar.getInstance()
    private val MON = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val MONL = arrayOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private val DOW = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    @Synchronized fun parts(ms: Long): IntArray { cal.timeInMillis = ms; return intArrayOf(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.DAY_OF_WEEK) - 1) }
    fun dayKey(ms: Long): Int { val p = parts(ms); return p[0] * 10000 + p[1] * 100 + p[2] }
    fun monthKey(ms: Long): Int { val p = parts(ms); return p[0] * 100 + p[1] }
    fun dayLabel(ms: Long): String {
        val now = System.currentTimeMillis(); val k = dayKey(ms)
        if (k == dayKey(now)) return "Today"
        if (k == dayKey(now - 86400000)) return "Yesterday"
        val p = parts(ms); val cy = parts(now)[0]
        return "${DOW[p[3]]}, ${MON[p[1]]} ${p[2]}" + if (p[0] != cy) ", ${p[0]}" else ""
    }
    fun monthLabel(ms: Long): String { val p = parts(ms); return "${MONL[p[1]]} ${p[0]}" }
    fun monthShort(ms: Long): String { val p = parts(ms); return "${MON[p[1]]} ${p[0]}" }
    fun full(ms: Long): String { val p = parts(ms); val c = Calendar.getInstance(); c.timeInMillis = ms
        return "${DOW[p[3]]}, ${MON[p[1]]} ${p[2]}, ${p[0]} · %02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) }
    fun monthName(i: Int) = MONL[i]
    fun monthIdx(s: String): Int { val t = s.lowercase(); for (i in 0..11) if (MONL[i].lowercase().startsWith(t) && t.length >= 3) return i; return -1 }
}

fun nItems(n: Int) = if (n == 1) "1 item" else "$n items"
fun fmtSize(b: Long): String = when {
    b >= 1L shl 30 -> "%.2f GB".format(b / 1073741824.0)
    b >= 1L shl 20 -> "%.1f MB".format(b / 1048576.0)
    b >= 1L shl 10 -> "%d KB".format(b shr 10)
    else -> "$b B"
}
fun fmtDur(ms: Long): String { val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val x = s % 60; return if (h > 0) "%d:%02d:%02d".format(h, m, x) else "%d:%02d".format(m, x) }
