package me.sakib.prism

import android.app.KeyguardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.LruCache
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object Vault {
    private const val ALIAS = "prism_vault_key_v1"
    private const val CHUNK = 1 shl 20
    var unlockedUntil by mutableStateOf(0L)
    val dir: File get() = File(Lib.app.filesDir, "vault").also { it.mkdirs() }
    val playDir: File get() = File(Lib.app.cacheDir, "vplay").also { it.mkdirs() }

    fun deviceSecure(): Boolean = (Lib.app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure
    fun isUnlocked() = System.currentTimeMillis() < unlockedUntil
    fun lock() { unlockedUntil = 0; playDir.listFiles()?.forEach { it.delete() }; thumbCache.evictAll() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(300, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
        kg.init(b.build()); return kg.generateKey()
    }

    fun authenticate(title: String = "Unlock Vault", onOk: () -> Unit, onFail: (String) -> Unit = {}) {
        val a = Ops.host
        val bm = BiometricManager.from(a)
        val auth = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (bm.canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { onFail("Set a screen lock (PIN / pattern / fingerprint) in Android settings first."); return }
        val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { unlockedUntil = System.currentTimeMillis() + 4 * 60 * 1000L; onOk() }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { onFail(msg.toString()) }
        })
        p.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle("Prism private vault").setAllowedAuthenticators(auth).build())
    }

    fun encrypt(input: InputStream, out: File) {
        val k = key(); val buf = ByteArray(CHUNK); var idx = 0
        out.outputStream().buffered().use { o ->
            while (true) {
                var n = 0
                while (n < CHUNK) { val r = input.read(buf, n, CHUNK - n); if (r < 0) break; n += r }
                if (n == 0 && idx > 0) break
                val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, k)
                c.updateAAD(ByteBuffer.allocate(4).putInt(idx).array())
                val ct = c.doFinal(buf, 0, n)
                o.write(ByteBuffer.allocate(4).putInt(ct.size).array()); o.write(c.iv); o.write(ct)
                idx++
                if (n < CHUNK) break
            }
        }
    }

    fun decrypt(file: File, out: OutputStream) {
        val k = key()
        file.inputStream().buffered().use { i ->
            var idx = 0; val hdr = ByteArray(4); val iv = ByteArray(12)
            while (true) {
                val r = i.read(hdr); if (r < 4) break
                val len = ByteBuffer.wrap(hdr).int; i.readNBytes(iv, 0, 12)
                val ct = i.readNBytes(len)
                val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, iv))
                c.updateAAD(ByteBuffer.allocate(4).putInt(idx).array()); out.write(c.doFinal(ct)); idx++
            }
        }
    }
    fun decryptBytes(f: File): ByteArray { val b = ByteArrayOutputStream(); decrypt(f, b); return b.toByteArray() }

    fun rows(): List<VaultRow> {
        val r = ArrayList<VaultRow>()
        Lib.db.readableDatabase.rawQuery("SELECT vid,name,mime,size,date,w,h,dur,added FROM vault ORDER BY added DESC", null).use { c ->
            while (c.moveToNext()) r.add(VaultRow(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4), c.getInt(5), c.getInt(6), c.getLong(7), c.getLong(8)))
        }
        return r
    }

    /** encrypts the originals into the vault. Returns the items that were safely copied. */
    suspend fun import(items: List<MediaItem>): List<MediaItem> = withContext(Dispatchers.IO) {
        val done = ArrayList<MediaItem>()
        for (it in items) try {
            val vid = UUID.randomUUID().toString().replace("-", "")
            Lib.app.contentResolver.openInputStream(it.uri)!!.use { s -> encrypt(s, File(dir, "$vid.e")) }
            val tb = Thumbs.get(it, 384)
            if (tb != null) { val bo = ByteArrayOutputStream(); tb.compress(Bitmap.CompressFormat.JPEG, 85, bo); encrypt(bo.toByteArray().inputStream(), File(dir, "$vid.t")) }
            // verify the copy decrypts to the same size
            val chk = object : OutputStream() { var n = 0L; override fun write(b: Int) { n++ }; override fun write(b: ByteArray, o: Int, l: Int) { n += l } }
            decrypt(File(dir, "$vid.e"), chk)
            if (chk.n != it.size && it.size > 0 && chk.n != File(dir, "$vid.e").length()) { File(dir, "$vid.e").delete(); File(dir, "$vid.t").delete(); continue }
            Lib.db.writableDatabase.insert("vault", null, ContentValues().apply {
                put("vid", vid); put("name", it.name); put("mime", it.mime); put("size", it.size); put("date", it.date)
                put("w", it.w); put("h", it.h); put("dur", it.dur); put("added", System.currentTimeMillis())
            })
            done.add(it)
        } catch (e: Exception) { }
        done
    }

    fun deleteRow(r: VaultRow) { File(dir, "${r.vid}.e").delete(); File(dir, "${r.vid}.t").delete(); Lib.db.writableDatabase.delete("vault", "vid=?", arrayOf(r.vid)); Lib.rev++ }

    suspend fun export(r: VaultRow): Boolean = withContext(Dispatchers.IO) {
        try {
            val cr = Lib.app.contentResolver
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, r.name); put(MediaStore.MediaColumns.MIME_TYPE, r.mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, (if (r.video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Restored/")
                put(MediaStore.MediaColumns.DATE_TAKEN, r.date); put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val u = cr.insert(if (r.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return@withContext false
            cr.openOutputStream(u)!!.use { o -> decrypt(File(dir, "${r.vid}.e"), o) }
            cr.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            deleteRow(r); true
        } catch (e: Exception) { false }
    }

    val thumbCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(k: String, v: Bitmap) = v.allocationByteCount }
    fun thumb(r: VaultRow): Bitmap? = thumbCache.get(r.vid) ?: try {
        val b = decryptBytes(File(dir, "${r.vid}.t")); BitmapFactory.decodeByteArray(b, 0, b.size)?.also { thumbCache.put(r.vid, it) }
    } catch (e: Exception) { null }

    fun fullBitmap(r: VaultRow): Bitmap? = try {
        val b = decryptBytes(File(dir, "${r.vid}.e")); val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        val s = maxOf(1, maxOf(o.outWidth, o.outHeight) / 2600)
        BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s })
    } catch (e: Exception) { null }

    fun videoFile(r: VaultRow): File { val f = File(playDir, r.vid + "." + (r.name.substringAfterLast('.', "mp4"))); if (!f.exists()) f.outputStream().use { decrypt(File(dir, "${r.vid}.e"), it) }; return f }
}

@Composable
fun VaultHide(sel: List<MediaItem>, onDismiss: () -> Unit, done: () -> Unit) {
    var stage by remember { mutableStateOf(if (!Vault.deviceSecure()) "nolock" else if (!Prefs.vaultWarned) "warn" else "go") }
    when (stage) {
        "nolock" -> ConfirmDialog("Screen lock needed", "The vault uses your phone's fingerprint / PIN. Set a screen lock in Android Settings first.", "OK", false, onDismiss) {}
        "warn" -> ConfirmDialog("Before you hide files", "Hidden files are encrypted and stored only inside Prism. If you uninstall Prism or clear its data they are gone for good. Use \"Restore\" in the Vault to get them back to the gallery.", "I understand", false, { if (!Prefs.vaultWarned) onDismiss() }) { Prefs.vaultWarned = true; Prefs.save() }
        else -> {}
    }
    if (stage == "warn" && Prefs.vaultWarned) stage = "go"
    if (stage == "go") {
        var busy by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (busy) return@LaunchedEffect; busy = true
            Vault.authenticate("Hide ${sel.size} item(s)", onOk = {
                Lib.scope.launch {
                    val copied = Vault.import(sel)
                    withContext(Dispatchers.Main) {
                        if (copied.isEmpty()) { Ops.toast("Could not encrypt files"); onDismiss(); return@withContext }
                        Ops.deleteForever(copied) { ok ->
                            if (ok) { Ops.toast("${copied.size} hidden in Vault"); done() }
                            else { // user refused removal: undo the vault copies so nothing is duplicated
                                Lib.scope.launch(Dispatchers.IO) { Vault.rows().filter { r -> copied.any { c -> c.name == r.name && c.size == r.size } }.forEach { Vault.deleteRow(it) } }
                                Ops.toast("Cancelled — nothing hidden")
                            }
                            onDismiss()
                        }
                    }
                }
            }, onFail = { Ops.toast(it); onDismiss() })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VaultScreen() {
    val p = pal(); val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf(emptyList<VaultRow>()) }
    var unlocked by remember { mutableStateOf(Vault.isUnlocked()) }
    var err by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(-1) }
    var sel by remember { mutableStateOf(emptySet<String>()) }
    var confirmDel by remember { mutableStateOf(false) }
    val rev = Lib.rev
    LaunchedEffect(unlocked, rev) { if (unlocked) rows = withContext(Dispatchers.IO) { Vault.rows() } }
    DisposableEffect(Unit) {
        // debug builds (emulator testing) skip FLAG_SECURE so screenshots work; release builds always block screenshots here
        if (!Ops.debuggable) Ops.host.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (!Prefs.secure) Ops.host.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE); Vault.lock() }
    }
    LaunchedEffect(Unit) { if (!unlocked && Vault.deviceSecure()) Vault.authenticate(onOk = { unlocked = true }, onFail = { err = it }) }
    BackHandler { if (open >= 0) open = -1 else if (sel.isNotEmpty()) sel = emptySet() else Nav.pop() }
    ScreenBox {
        if (!unlocked) {
            Column { Header("Vault", null, { Nav.pop() }) ; Spacer(Modifier.weight(1f))
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Ic(Icons.Rounded.Lock, null, p.accent, 64.dp); Spacer(Modifier.height(16.dp))
                    Text(if (!Vault.deviceSecure()) "Set a screen lock in Android Settings to use the Vault." else "Vault is locked", style = T.title, color = p.text)
                    if (err != null) Text(err!!, style = T.body, color = p.sub, modifier = Modifier.padding(top = 8.dp))
                    Spacer(Modifier.height(20.dp))
                    if (Vault.deviceSecure()) Chip("Unlock", true, Icons.Rounded.LockOpen) { Vault.authenticate(onOk = { unlocked = true; err = null }, onFail = { err = it }) }
                }
                Spacer(Modifier.weight(1.4f)) }
        } else {
            Column(Modifier.fillMaxSize()) {
                if (sel.isEmpty()) Header("Vault", "${rows.size} private items · encrypted", { Nav.pop() }, { IconBtn(Icons.Rounded.Lock, "Lock now", { Vault.lock(); unlocked = false }) })
                else Row(Modifier.fillMaxWidth().statusBarsPadding().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(Icons.Rounded.Close, "Clear", { sel = emptySet() })
                    Text("${sel.size} selected", style = T.title, color = p.text, modifier = Modifier.weight(1f))
                    IconBtn(Icons.Rounded.Unarchive, "Restore to gallery", { val l = rows.filter { it.vid in sel }; scope.launch { var n = 0; for (r in l) if (Vault.export(r)) n++; Lib.refresh(); Ops.toast("$n restored to gallery"); sel = emptySet() } })
                    IconBtn(Icons.Rounded.DeleteForever, "Delete", { confirmDel = true }, p.danger)
                }
                if (rows.isEmpty()) Empty(Icons.Rounded.Lock, "Vault is empty", "Select photos in the gallery, tap More → Hide in Vault.")
                else LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(rows.size, key = { rows[it].vid }) { i ->
                        val r = rows[i]
                        var bmp by remember(r.vid) { mutableStateOf<Bitmap?>(null) }
                        LaunchedEffect(r.vid) { bmp = withContext(Dispatchers.IO) { Vault.thumb(r) } }
                        Box(Modifier.aspectRatio(1f).background(p.surface2).combinedClickable(onClick = { if (sel.isNotEmpty()) sel = if (r.vid in sel) sel - r.vid else sel + r.vid else open = i }, onLongClick = { sel = sel + r.vid })) {
                            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                            if (r.video) Ic(Icons.Rounded.PlayCircle, null, Color.White, 28.dp, Modifier.align(Alignment.Center))
                            if (r.vid in sel) Box(Modifier.fillMaxSize().background(p.accent.copy(alpha = 0.45f)), Alignment.Center) { Ic(Icons.Rounded.CheckCircle, null, Color.White, 32.dp) }
                        }
                    }
                }
            }
            if (open >= 0 && open < rows.size) VaultViewer(rows, open) { open = -1 }
            if (confirmDel) ConfirmDialog("Delete forever?", "${sel.size} item(s) will be erased from the Vault. This cannot be undone.", "Delete", true, { confirmDel = false }) {
                rows.filter { it.vid in sel }.forEach { Vault.deleteRow(it) }; sel = emptySet()
            }
        }
    }
}

@Composable
private fun VaultViewer(rows: List<VaultRow>, start: Int, onClose: () -> Unit) {
    val pager = rememberPagerState(start) { rows.size }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { rows[it].vid }) { i ->
            val r = rows[i]
            if (r.video) {
                if (pager.currentPage == i) {
                    var f by remember { mutableStateOf<File?>(null) }
                    LaunchedEffect(r.vid) { f = withContext(Dispatchers.IO) { Vault.videoFile(r) } }
                    f?.let { VideoPlayer(Uri.fromFile(it), true, Modifier.fillMaxSize()) }
                }
            } else {
                var bmp by remember(r.vid) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(r.vid) { bmp = withContext(Dispatchers.IO) { Vault.fullBitmap(r) } }
                bmp?.let { Zoomable(Modifier.fillMaxSize()) { s, ox, oy -> Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { scaleX = s; scaleY = s; translationX = ox; translationY = oy }, contentScale = ContentScale.Fit) } }
            }
        }
        Row(Modifier.statusBarsPadding().padding(8.dp)) { IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Close", onClose, Color.White, Color(0x66000000)) }
    }
}
