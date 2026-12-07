package me.sakib.prism

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    var granted by mutableStateOf(false)
    var partial by mutableStateOf(false)
    var locked by mutableStateOf(false)
    private var stoppedAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val refreshRun = Runnable { Lib.scope.launch { Lib.refresh() } }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) { handler.removeCallbacks(refreshRun); handler.postDelayed(refreshRun, 1200) }
    }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { checkPerms(true) }
    private var pendingViewUri: Uri? = null

    fun requestPerms() {
        permLauncher.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION))
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
    fun checkPerms(load: Boolean = false) {
        val full = has(Manifest.permission.READ_MEDIA_IMAGES) && has(Manifest.permission.READ_MEDIA_VIDEO)
        val part = !full && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        val was = granted
        granted = full || part; partial = part
        if (granted && (!was || load)) Lib.scope.launch { Lib.refresh(); openPending() }
    }

    private fun openPending() {
        val u = pendingViewUri ?: return; pendingViewUri = null
        val id = try { ContentUris.parseId(u) } catch (e: Exception) { return }
        val it = Lib.items.firstOrNull { x -> x.id == id } ?: return
        runOnUiThread { Nav.stack.clear(); Nav.push(Route.Viewer(listOf(it), 0, null)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Prefs.init(this); Lib.init(this)
        Ops.host = this
        Ops.sender = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { Ops.onResult(it.resultCode == RESULT_OK) }
        contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        if (Prefs.lock && canLock()) locked = true
        if (Prefs.secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (intent?.action == Intent.ACTION_VIEW) pendingViewUri = intent.data
        checkPerms(true)
        setContent { PrismTheme { Root(this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) { pendingViewUri = intent.data; if (granted) Lib.scope.launch { Lib.refresh(); openPending() } }
    }

    fun canLock() = BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    override fun onPause() {
        super.onPause()
        if (Prefs.lock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) // hides content in the recent-apps preview
    }
    override fun onResume() {
        super.onResume()
        if (!Prefs.secure && Nav.stack.none { it is Route.Vault }) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        checkPerms(false)
    }
    override fun onStop() { super.onStop(); stoppedAt = System.currentTimeMillis(); Ops.wipeShareCache() }
    override fun onStart() {
        super.onStart()
        if (Prefs.lock && stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > Prefs.lockTimeout * 1000L && canLock()) { locked = true; Vault.lock() }
    }
    override fun onDestroy() { contentResolver.unregisterContentObserver(observer); super.onDestroy() }
}

@Composable
fun Root(a: MainActivity) {
    val p = pal()
    Box(Modifier.fillMaxSize().background(p.bg)) {
        if (!a.granted) Onboarding(a)
        else {
            Home()
            for (r in Nav.stack.toList()) key(r) {
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { shown = true }
                if (r is Route.Viewer) ViewerScreen(r)
                else AnimatedVisibility(shown, enter = fadeIn() + slideInHorizontally { it / 5 }) {
                    Box(Modifier.fillMaxSize().background(p.bg)) { RouteContent(r) }
                }
            }
            BackHandler(enabled = Nav.stack.isNotEmpty()) { Nav.pop() }
            if (a.partial) PartialBanner(a)
        }
        if (a.locked) LockScreen(a)
    }
}

@Composable
fun RouteContent(r: Route) {
    when (r) {
        is Route.Coll -> CollScreen(r)
        is Route.Trash -> TrashScreen()
        is Route.Settings -> SettingsScreen()
        is Route.Search -> SearchScreen(true)
        is Route.Vault -> VaultScreen()
        is Route.Cleanup -> CleanupScreen()
        is Route.Duplicates -> DuplicatesScreen(false)
        is Route.Similar -> DuplicatesScreen(true)
        is Route.Storage -> StorageScreen()
        is Route.Map -> MapScreen()
        is Route.Places -> PlacesScreen()
        is Route.Memories -> MemoriesScreen()
        is Route.Editor -> EditorScreen(r.item)
        is Route.Slideshow -> SlideshowScreen(r)
        else -> {}
    }
}
