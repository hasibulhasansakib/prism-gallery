package me.sakib.prism

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object Ops {
    lateinit var host: MainActivity
    lateinit var sender: ActivityResultLauncher<IntentSenderRequest>
    private var pending: ((Boolean) -> Unit)? = null

    val debuggable: Boolean get() = (Lib.app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    fun toast(s: String) = Toast.makeText(Lib.app, s, Toast.LENGTH_SHORT).show()
    private fun go(pi: PendingIntent, cb: (Boolean) -> Unit) { pending = cb; sender.launch(IntentSenderRequest.Builder(pi.intentSender).build()) }
    fun onResult(ok: Boolean) { val p = pending; pending = null; p?.invoke(ok) }
    private fun after() { Lib.scope.launch { Lib.refresh() } }

    fun trash(list: List<MediaItem>, on: Boolean = true, cb: (Boolean) -> Unit = {}) {
        if (list.isEmpty()) return
        go(MediaStore.createTrashRequest(Lib.app.contentResolver, list.map { it.uri }, on)) { ok -> if (ok) { after(); toast(if (on) "${list.size} moved to Trash" else "${list.size} restored") }; cb(ok) }
    }
    fun deleteForever(list: List<MediaItem>, cb: (Boolean) -> Unit = {}) {
        if (list.isEmpty()) return
        go(MediaStore.createDeleteRequest(Lib.app.contentResolver, list.map { it.uri })) { ok -> if (ok) { after(); toast("Deleted permanently") }; cb(ok) }
    }
    fun writeAccess(list: List<MediaItem>, cb: (Boolean) -> Unit) {
        go(MediaStore.createWriteRequest(Lib.app.contentResolver, list.map { it.uri }), cb)
    }

    fun rename(list: List<MediaItem>, base: String, cb: (Boolean) -> Unit = {}) {
        writeAccess(list) { ok ->
            if (!ok) { cb(false); return@writeAccess }
            Lib.scope.launch(Dispatchers.IO) {
                var n = 0
                list.forEachIndexed { i, it ->
                    val ext = it.name.substringAfterLast('.', "")
                    val nn = if (list.size == 1) (if (base.contains('.')) base else "$base.$ext") else "%s_%03d.%s".format(base, i + 1, ext)
                    try { Lib.app.contentResolver.update(it.uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, nn) }, null, null); n++ } catch (e: Exception) { }
                }
                Lib.refresh(); withContext(Dispatchers.Main) { toast("Renamed $n"); cb(true) }
            }
        }
    }

    private fun destPath(it: MediaItem, albumRel: String?, name: String): String {
        val roots = if (it.video) listOf("DCIM", "Movies") else listOf("DCIM", "Pictures")
        if (albumRel != null && roots.any { r -> albumRel.startsWith("$r/") }) return albumRel
        val base = if (it.video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        return "$base/$name/"
    }

    fun move(list: List<MediaItem>, albumName: String, albumRel: String?, cb: (Boolean) -> Unit = {}) {
        writeAccess(list) { ok ->
            if (!ok) { cb(false); return@writeAccess }
            Lib.scope.launch(Dispatchers.IO) {
                var n = 0
                for (it in list) try {
                    Lib.app.contentResolver.update(it.uri, ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, destPath(it, albumRel, albumName)) }, null, null); n++
                } catch (e: Exception) { }
                Lib.refresh(); withContext(Dispatchers.Main) { toast("Moved $n to $albumName"); cb(true) }
            }
        }
    }

    fun copy(list: List<MediaItem>, albumName: String, albumRel: String?, cb: () -> Unit = {}) {
        Lib.scope.launch(Dispatchers.IO) {
            var n = 0
            val cr = Lib.app.contentResolver
            for (it in list) try {
                val cv = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, it.name.substringBeforeLast('.') + "_copy." + it.name.substringAfterLast('.', "jpg"))
                    put(MediaStore.MediaColumns.MIME_TYPE, it.mime); put(MediaStore.MediaColumns.RELATIVE_PATH, destPath(it, albumRel, albumName))
                    put(MediaStore.MediaColumns.IS_PENDING, 1); put(MediaStore.MediaColumns.DATE_TAKEN, it.date)
                }
                val u = cr.insert(if (it.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: continue
                cr.openInputStream(it.uri)!!.use { i -> cr.openOutputStream(u)!!.use { o -> i.copyTo(o, 256 * 1024) } }
                cr.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null); n++
            } catch (e: Exception) { }
            Lib.refresh(); withContext(Dispatchers.Main) { toast("Copied $n to $albumName"); cb() }
        }
    }

    // ---- sharing ----
    private val GPS = listOf(ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD, ExifInterface.TAG_GPS_SPEED, ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_DEST_LATITUDE, ExifInterface.TAG_GPS_DEST_LONGITUDE, ExifInterface.TAG_GPS_VERSION_ID, ExifInterface.TAG_GPS_MAP_DATUM)

    fun cleanDir(): File = File(Lib.app.cacheDir, "share").also { it.mkdirs() }
    fun wipeShareCache() { cleanDir().listFiles()?.forEach { it.delete() } }

    /** returns a copy of the image without GPS data (JPEG/PNG/WebP in place, others re-encoded) */
    fun stripCopy(it: MediaItem): File? {
        return try {
            val f = File(cleanDir(), "${it.id}_${System.nanoTime() % 100000}_" + it.name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            Lib.app.contentResolver.openInputStream(it.uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
            val ok = it.mime in setOf("image/jpeg", "image/png", "image/webp")
            if (ok) {
                val ex = ExifInterface(f.absolutePath); for (t in GPS) ex.setAttribute(t, null); ex.saveAttributes(); f
            } else {
                val hasGps = Lib.meta[it.id]?.hasGps == true
                if (!hasGps) f else {
                    val bmp = BitmapFactory.decodeFile(f.absolutePath) ?: return f
                    val g = File(f.parentFile, f.nameWithoutExtension + ".jpg"); g.outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.JPEG, 95, o) }; f.delete(); g
                }
            }
        } catch (e: Exception) { null }
    }

    fun share(list: List<MediaItem>, strip: Boolean = Prefs.stripShare) {
        if (list.isEmpty()) return
        Lib.scope.launch(Dispatchers.IO) {
            wipeShareCache()
            val uris = ArrayList<Uri>(); var stripped = 0
            for (it in list) {
                if (strip && !it.video) {
                    val f = stripCopy(it)
                    if (f != null) { uris.add(FileProvider.getUriForFile(Lib.app, "me.sakib.prism.share", f)); stripped++; continue }
                }
                uris.add(it.uri)
            }
            withContext(Dispatchers.Main) {
                val mime = if (list.all { !it.video }) "image/*" else if (list.all { it.video }) "video/*" else "*/*"
                val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
                else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                i.type = mime; i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                host.startActivity(Intent.createChooser(i, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                if (strip && stripped > 0) toast("Location removed from shared copy")
            }
        }
    }

    fun openWith(it: MediaItem) {
        host.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(it.uri, it.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with"))
    }
    fun wallpaper(it: MediaItem) {
        host.startActivity(Intent.createChooser(Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(it.uri, it.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Set as"))
    }

    /** permanently remove GPS tags from the stored original (asks Android for write consent) */
    fun removeLocation(list: List<MediaItem>, cb: (Boolean) -> Unit = {}) {
        val imgs = list.filter { !it.video && it.mime in setOf("image/jpeg", "image/png", "image/webp") }
        if (imgs.isEmpty()) { toast("Only JPEG / PNG / WebP supported"); return }
        writeAccess(imgs) { ok ->
            if (!ok) { cb(false); return@writeAccess }
            Lib.scope.launch(Dispatchers.IO) {
                var n = 0
                for (it in imgs) try {
                    Lib.app.contentResolver.openFileDescriptor(it.uri, "rw")!!.use { p ->
                        val ex = ExifInterface(p.fileDescriptor); for (t in GPS) ex.setAttribute(t, null); ex.saveAttributes(); n++
                    }
                    Lib.db.writableDatabase.delete("idx", "id=?", arrayOf(it.id.toString()))
                } catch (e: Exception) { }
                Lib.refresh(); withContext(Dispatchers.Main) { toast("Location removed from $n"); cb(true) }
            }
        }
    }
}
