package com.aszs111.durj

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import com.aszs111.durj.health.Health
import com.aszs111.durj.media.Gallery
import com.aszs111.durj.ui.DupsScreen
import com.aszs111.durj.ui.DurjTheme
import com.aszs111.durj.ui.FilesScreen
import com.aszs111.durj.ui.GalleryScreen
import com.aszs111.durj.ui.ToolsScreen
import com.aszs111.durj.ui.TransferScreen
import com.aszs111.durj.watch.WatchPrefs

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var startTab by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        startTab = intent?.getStringExtra("tab")
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        Health.schedule(this)
        Gallery.rulesEnsureDefault(this); Gallery.schedule(this)
        setContent { DurjTheme { App(vm, startTab) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startTab = intent.getStringExtra("tab")
    }
}

fun hasStorage(ctx: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

@Composable
fun App(vm: MainViewModel, startTab: String?) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var granted by remember { mutableStateOf(hasStorage(ctx)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { granted = hasStorage(ctx); if (granted && vm.files.isNotEmpty()) vm.scan() } }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (!granted) { PermissionScreen(); return }
    LaunchedEffect(Unit) { if (vm.files.isEmpty()) vm.scan(); WatchPrefs.start(ctx) }

    var tab by remember { mutableStateOf(0) }
    var tool by remember { mutableStateOf<String?>(null) }
    var rule by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(startTab) {
        when {
            startTab == null -> {}
            startTab.startsWith("memories") -> { rule = startTab.substringAfter(':', "").toLongOrNull(); tab = 2 }
            startTab == "health" -> { tool = "health"; tab = 4 }
            startTab == "security" -> { tool = "security"; tab = 4 }
        }
    }
    LaunchedEffect(vm.goTo) { if (vm.goTo != null) tab = 0 }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.message) {
        val m = vm.message ?: return@LaunchedEffect
        val loc = vm.msgLoc
        vm.message = null; vm.msgLoc = null
        val r = snack.showSnackbar(m, actionLabel = if (loc != null) "اذهب إلى موقعه" else null, withDismissAction = loc != null,
            duration = if (loc != null) androidx.compose.material3.SnackbarDuration.Long else androidx.compose.material3.SnackbarDuration.Short)
        if (r == androidx.compose.material3.SnackbarResult.ActionPerformed && loc != null) { vm.go(loc); tab = 0 }
    }

    vm.localBookAsk?.let { (b, l) ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { vm.localBookAsk = null },
            title = { androidx.compose.material3.Text(b.name) },
            text = { androidx.compose.material3.Text("كتاب. ماذا تريد؟") },
            confirmButton = { androidx.compose.material3.Button({ vm.localBookAsk = null; vm.readInMaqruat(listOf(b.file)) }) { androidx.compose.material3.Text("اقرأ في مقروءات") } },
            dismissButton = { androidx.compose.material3.TextButton({ vm.localBookAsk = null; vm.viewNow(b, l) }) { androidx.compose.material3.Text("افتح عاديًّا") } })
    }
    if (vm.viewing != null) com.aszs111.durj.ui.SwipeViewer(vm.viewList, vm.viewIndex,
        onClose = { vm.viewing = null },
        onLocate = { f -> vm.viewing = null; vm.go(Loc(null, f.path.substringBeforeLast('/'), f.path)) },
        onExternal = { f -> com.aszs111.durj.transfer.Share.openWith(ctx, f.file) })
    val tabs = listOf("الملفات" to Icons.Default.Folder, "المكررات" to Icons.Default.ContentCopy, "الصور" to Icons.Default.PhotoLibrary,
        "النقل" to Icons.Default.SwapHoriz, "الأدوات" to Icons.Default.Build)
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, (l, ic) ->
                    NavigationBarItem(tab == i, { tab = i; vm.selected = emptySet(); if (i == 4) tool = null }, icon = { Icon(ic, l) }, label = { Text(l) })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Text("دُرج", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp))
            when (tab) {
                0 -> FilesScreen(vm)
                1 -> DupsScreen(vm)
                2 -> GalleryScreen(vm, rule)
                3 -> TransferScreen(vm)
                else -> ToolsScreen(vm, tool)
            }
        }
    }
}

@Composable
private fun PermissionScreen() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize().padding(28.dp)) {
        Spacer(Modifier.height(80.dp))
        Text("مرحبًا بك في دُرج", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("ليعرض دُرج ملفاتك ويفرزها ويكشف المكررات، يحتاج إذن «الوصول إلى كل الملفات». الملفات لا تغادر جوالك إلا إذا شاركتها أنت.",
            style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(20.dp))
        Button({
            if (Build.VERSION.SDK_INT >= 30) {
                try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
                catch (e: Exception) { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            } else (ctx as? ComponentActivity)?.requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 2)
        }) { Text("منح الإذن") }
    }
}
