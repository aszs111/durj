package com.aszs111.durj

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aszs111.durj.ai.AiQuery
import com.aszs111.durj.cloud.Cloud
import com.aszs111.durj.cloud.CloudFile
import com.aszs111.durj.cloud.Src
import com.aszs111.durj.recover.Lost
import com.aszs111.durj.recover.Recover
import com.aszs111.durj.ai.AiSearch
import com.aszs111.durj.ai.Gemini
import com.aszs111.durj.ai.ImageIndex
import com.aszs111.durj.data.DupMode
import com.aszs111.durj.data.Dups
import com.aszs111.durj.data.FileItem
import com.aszs111.durj.data.Storage
import com.aszs111.durj.data.Trash
import com.aszs111.durj.health.AppCache
import com.aszs111.durj.health.Advice
import com.aszs111.durj.health.Health
import com.aszs111.durj.health.JunkGroup
import com.aszs111.durj.media.Gallery
import com.aszs111.durj.security.ApkScan
import com.aszs111.durj.security.AppRisk
import com.aszs111.durj.security.CodeScan
import com.aszs111.durj.security.DeviceScan
import com.aszs111.durj.security.Finding
import com.aszs111.durj.transfer.Net
import com.aszs111.durj.transfer.WifiServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.random.Random

/** A place to jump to: local folder (src = null) or a cloud folder; target = file path (or "id:<driveId>"). */
data class Loc(val src: Src?, val folder: String, val target: String)

enum class SortBy(val label: String) { NAME("الاسم"), SIZE("الحجم"), TYPE("النوع"), DATE("التاريخ") }

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    var files by mutableStateOf<List<FileItem>>(emptyList()); private set
    var scanning by mutableStateOf(false); private set
    var scanCount by mutableStateOf(0); private set
    var message by mutableStateOf<String?>(null)
    /** When set with a message, the snackbar shows «اذهب إلى موقعه». */
    var msgLoc by mutableStateOf<Loc?>(null)
    var goTo by mutableStateOf<Loc?>(null)
    var folder by mutableStateOf<String?>(null)
    var cloudFolder by mutableStateOf<String?>(null)
    var highlight by mutableStateOf<String?>(null)

    /** File shown in Durj's own viewer (null = none). */
    var viewing by mutableStateOf<FileItem?>(null)
    private val VIEWABLE = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "mp4", "mkv", "mov", "3gp", "m4v", "webm",
        "mp3", "m4a", "wav", "aac", "ogg", "opus", "flac", "amr", "pdf", "txt", "md", "csv", "json", "xml", "html", "htm", "kt", "java", "js", "py", "log", "srt")
    fun inApp() = ctx.getSharedPreferences("view", android.content.Context.MODE_PRIVATE).getBoolean("inapp", true)
    fun setInApp(on: Boolean) = ctx.getSharedPreferences("view", android.content.Context.MODE_PRIVATE).edit().putBoolean("inapp", on).apply()
    /** Tap on a file: Durj's viewer for common types, otherwise the system (which offers «Always»). */
    var viewList by mutableStateOf<List<FileItem>>(emptyList()); private set
    var viewIndex by mutableStateOf(0); private set
    /** كتاب محلي ضُغط عليه: يُسأل المستخدم أيقرؤه في «مقروءات» أم يفتحه عاديًّا. */
    var localBookAsk by mutableStateOf<Pair<FileItem, List<FileItem>>?>(null)
    fun view(f: FileItem, list: List<FileItem> = listOf(f)) {
        if (localBookAsk == null && f.ext.lowercase() in com.aszs111.durj.transfer.Share.BOOK) { localBookAsk = f to list; return }
        viewNow(f, list)
    }
    fun viewNow(f: FileItem, list: List<FileItem> = listOf(f)) {
        if (inApp() && f.ext in VIEWABLE) {
            val l = list.filter { it.ext in VIEWABLE }.ifEmpty { listOf(f) }
            viewList = l; viewIndex = l.indexOfFirst { it.id == f.id }.coerceAtLeast(0); viewing = f
        } else com.aszs111.durj.transfer.Share.open(ctx, f.file)
    }

    fun say(m: String, loc: Loc? = null) { msgLoc = loc; message = m }

    fun go(l: Loc) {
        aiResult = null; aiExplain = ""; cat = "الكل"; query = ""; selected = emptySet(); highlight = l.target
        source = l.src
        if (l.src == null) { browse = true; folder = l.folder } else { cloudSrc = l.src; cloudFolder = l.folder.ifBlank { null } }
        goTo = l
    }

    // files view
    var selected by mutableStateOf<Set<Long>>(emptySet())
    var sortBy by mutableStateOf(SortBy.DATE)
    var desc by mutableStateOf(true)
    var cat by mutableStateOf("الكل")
    var query by mutableStateOf("")
    var aiResult by mutableStateOf<List<FileItem>?>(null); private set
    var aiExplain by mutableStateOf(""); private set
    var aiBusy by mutableStateOf(false); private set
    var aiError by mutableStateOf<String?>(null); private set

    val byId: Map<Long, FileItem> get() = _byId
    private var _byId: Map<Long, FileItem> = emptyMap()

    fun visible(): List<FileItem> {
        val ai = aiResult
        if (ai != null) return ai
        val q = query.trim().lowercase()
        val dir = folder
        // a search looks everywhere, in file names and folder names (like Google Drive)
        val base = if (q.isNotEmpty()) files.filter { (cat == "الكل" || it.cat == cat) && it.path.substringAfter("/emulated/0").lowercase().contains(q) }
        else files.filter { (dir == null || it.path.substringBeforeLast('/') == dir && (showHidden || !it.name.startsWith("."))) && (cat == "الكل" || it.cat == cat) }
        val c: Comparator<FileItem> = when (sortBy) {
            SortBy.NAME -> compareBy { it.name.lowercase() }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.TYPE -> compareBy<FileItem> { it.ext }.thenBy { it.name.lowercase() }
            SortBy.DATE -> compareBy { it.date }
        }
        return if (desc) base.sortedWith(c.reversed()) else base.sortedWith(c)
    }

    private var index: HashMap<String, com.aszs111.durj.data.FileIndex.Dir>? = null
    private val idByPath = HashMap<String, Long>()
    private var nextId = 1L
    private fun idFor(p: String) = idByPath.getOrPut(p) { nextId++ }
    /** true while the saved list is shown and the phone is being checked for changes in the background */
    var refreshing by mutableStateOf(false); private set

    private suspend fun show(list: List<FileItem>) {
        files = list; _byId = list.associateBy { it.id }
        dirStats = withContext(Dispatchers.Default) { buildDirStats(list) }
        if (selected.isNotEmpty()) selected = selected.filter { it in _byId }.toSet()
    }

    /**
     * Shows the saved index at once, then re-reads only the folders that changed since last time.
     * full = true reads everything again (also done automatically once a week).
     */
    fun scan(full: Boolean = false) {
        if (scanning) return
        scanning = true
        viewModelScope.launch {
            val prefs = ctx.getSharedPreferences("index", android.content.Context.MODE_PRIVATE)
            if (index == null) {
                index = withContext(Dispatchers.IO) { com.aszs111.durj.data.FileIndex.load(ctx) }
                index?.let { show(withContext(Dispatchers.Default) { com.aszs111.durj.data.FileIndex.items(it, ::idFor) }) }
            }
            refreshing = files.isNotEmpty()
            val weekly = System.currentTimeMillis() - prefs.getLong("fullAt", 0L) > 7 * 86_400_000L
            val doFull = full || weekly || index == null
            val (m, _) = withContext(Dispatchers.IO) { com.aszs111.durj.data.FileIndex.refresh(ctx, if (doFull) null else index) { n -> scanCount = n } }
            index = m
            show(withContext(Dispatchers.Default) { com.aszs111.durj.data.FileIndex.items(m, ::idFor) })
            groups = null; scanning = false; refreshing = false
            withContext(Dispatchers.IO) { com.aszs111.durj.data.FileIndex.save(ctx, m) }
            if (doFull) prefs.edit().putLong("fullAt", System.currentTimeMillis()).apply()
        }
    }

    /** Folder browsing: true = folders view, false = flat list of all files. */
    var browse by mutableStateOf(true)
    var showHidden by mutableStateOf(false)
    /** folder path → (number of files inside, recursively; total size) */
    var dirStats by mutableStateOf<Map<String, Pair<Int, Long>>>(emptyMap()); private set

    private fun buildDirStats(list: List<FileItem>): Map<String, Pair<Int, Long>> {
        val cnt = HashMap<String, Int>(); val size = HashMap<String, Long>()
        for (f in list) {
            var d = f.path.substringBeforeLast('/', "")
            var depth = 0
            while (d.length > 1 && depth++ < 40) {
                cnt[d] = (cnt[d] ?: 0) + 1; size[d] = (size[d] ?: 0L) + f.size
                d = d.substringBeforeLast('/', "")
            }
        }
        return cnt.mapValues { (k, v) -> v to (size[k] ?: 0L) }
    }

    /** Folders on the phone whose name contains the search words. */
    fun matchFolders(q: String): List<java.io.File> {
        val w = q.trim().lowercase(); if (w.isEmpty()) return emptyList()
        return dirStats.keys.filter { it.substringAfterLast('/').lowercase().contains(w) && (showHidden || !it.contains("/.")) }
            .sortedBy { it.length }.take(300).map { java.io.File(it) }
    }

    /** Sub-folders of the current folder, read from the disk. */
    fun subFolders(dir: String): List<java.io.File> =
        (java.io.File(dir).listFiles() ?: emptyArray()).filter { it.isDirectory && (showHidden || !it.name.startsWith(".")) }
            .sortedWith(when (sortBy) {
                SortBy.SIZE -> compareByDescending<java.io.File> { dirStats[it.absolutePath]?.second ?: 0L }
                SortBy.DATE -> compareByDescending { it.lastModified() }
                else -> compareBy { it.name.lowercase() }
            })

    fun selectedFiles() = selected.mapNotNull { _byId[it] }

    private fun afterChange(msg: String) {
        message = msg; selected = emptySet(); scan()
    }

    fun trashSelected() = viewModelScope.launch {
        val n = withContext(Dispatchers.IO) { Trash.put(ctx, selectedFiles().map { it.file }) }
        afterChange("نُقل $n ملف إلى سلة المحذوفات")
    }

    fun deleteSelectedForever() = viewModelScope.launch {
        val fs = selectedFiles()
        val n = withContext(Dispatchers.IO) { fs.count { it.file.delete() }.also { Storage.rescan(ctx, fs.map { f -> f.path }) } }
        afterChange("حُذف $n ملف نهائيًا")
    }

    fun moveSelected(dir: String, copy: Boolean) = viewModelScope.launch {
        val fs = selectedFiles()
        val n = withContext(Dispatchers.IO) {
            val d = File(dir).apply { mkdirs() }
            fs.count { f ->
                val t = Storage.uniqueTarget(d, f.name)
                if (copy) try { f.file.copyTo(t); true } catch (e: Exception) { false } else Storage.move(f.file, t)
            }.also { Storage.rescan(ctx, fs.map { it.path } + dir) }
        }
        afterChange(if (copy) "نُسخ $n ملف" else "نُقل $n ملف")
    }

    fun rename(f: FileItem, newName: String) = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) { val t = File(f.file.parentFile, newName.trim()); !t.exists() && f.file.renameTo(t) }
        afterChange(if (ok) "تمت إعادة التسمية" else "تعذرت إعادة التسمية (الاسم مستعمل؟)")
    }

    // ---------- AI search ----------
    var labelProgress by mutableStateOf<Pair<Int, Int>?>(null); private set
    fun labelCount() = ImageIndex.indexed(ctx)

    fun buildLabels() = viewModelScope.launch {
        labelProgress = 0 to 1
        withContext(Dispatchers.IO) { ImageIndex.build(ctx, files) { a, b -> labelProgress = a to b } }
        labelProgress = null; message = "اكتملت فهرسة الصور (${ImageIndex.indexed(ctx)})"
    }

    fun aiSearch(text: String, useGemini: Boolean) = viewModelScope.launch {
        if (text.isBlank()) { aiResult = null; aiExplain = ""; return@launch }
        aiBusy = true; aiError = null
        try {
            val labels = withContext(Dispatchers.IO) { ImageIndex.load(ctx) }
            val pool = if (source != null) cloudFiles().map { it.item } else files
            val viaGemini = if (useGemini) withContext(Dispatchers.IO) { runCatching { Gemini.parseQuery(ctx, text, System.currentTimeMillis()) } } else null
            if (viaGemini?.isSuccess == true) {
                val q: AiQuery = viaGemini.getOrThrow()
                aiResult = AiSearch.sort(AiSearch.apply(pool, q, labels), q.sort)
                aiExplain = "Gemini: " + q.explain
            } else {
                // Gemini busy or unreachable: answer on the device instead of failing
                viaGemini?.exceptionOrNull()?.let { aiError = "تعذّر Gemini الآن، فبحثتُ على الجهاز. (${it.message?.lineSequence()?.firstOrNull() ?: ""})" }
                val (r, ex) = AiSearch.offline(pool, text, labels)
                aiResult = AiSearch.sort(r, AiSearch.parseOffline(text).sort)
                aiExplain = "على الجهاز: $ex"
            }
            if (aiResult?.isEmpty() == true) aiExplain = aiExplain + " — لا توجد نتائج"
        } catch (e: Exception) { aiError = e.message ?: "خطأ غير معروف" } finally { aiBusy = false }
    }
    fun clearAi() { aiResult = null; aiExplain = "" }

    // ---------- duplicates ----------
    var dupMode by mutableStateOf(DupMode.HASH)
    var threshold by mutableStateOf(6)
    var groups by mutableStateOf<List<List<FileItem>>?>(null); private set
    var dupProgress by mutableStateOf<Float?>(null); private set
    private val dCache = HashMap<String, Long>()

    fun findDups() = viewModelScope.launch {
        dupProgress = 0f
        groups = withContext(Dispatchers.IO) {
            when (dupMode) {
                DupMode.NAME -> Dups.byName(files)
                DupMode.HASH -> Dups.byContent(files) { dupProgress = it }
                DupMode.IMAGE -> Dups.similarImages(files, threshold, dCache) { dupProgress = it }
            }.sortedByDescending { g -> g.drop(1).sumOf { it.size } }
        }
        dupProgress = null
    }

    fun autoSelect(keep: String) {
        val g = groups ?: return
        val key: (FileItem) -> Long = when (keep) {
            "old" -> { f -> f.date }; "new" -> { f -> -f.date }
            "short" -> { f -> f.path.length.toLong() }; else -> { f -> -f.size }
        }
        selected = g.flatMap { grp -> val k = grp.minBy(key); grp.filter { it !== k }.map { it.id } }.toSet()
    }

    fun dupWaste() = groups?.sumOf { g -> g.drop(1).sumOf { it.size } } ?: 0L

    // ---------- health ----------
    var junk by mutableStateOf<List<JunkGroup>>(emptyList()); private set
    var advice by mutableStateOf<List<Advice>>(emptyList()); private set
    var caches by mutableStateOf<List<AppCache>>(emptyList()); private set
    var healthBusy by mutableStateOf(false); private set

    fun checkHealth() = viewModelScope.launch {
        healthBusy = true
        withContext(Dispatchers.IO) {
            junk = Health.junk(files, ctx)
            advice = Health.advice(ctx, junk.sumOf { it.size }, dupWaste())
            caches = Health.appCaches(ctx)
        }
        healthBusy = false
    }

    fun cleanJunk(groupsToClean: List<JunkGroup>) = viewModelScope.launch {
        val n = withContext(Dispatchers.IO) {
            var c = 0
            groupsToClean.forEach { g -> g.files.forEach { if (it.isDirectory) { if (it.delete()) c++ } else if (it.delete()) c++ } }
            ctx.cacheDir.deleteRecursively(); c
        }
        message = "نُظف $n عنصر"; scan(); checkHealth()
    }

    // ---------- security ----------
    var risks by mutableStateOf<List<AppRisk>?>(null); private set
    var sysFindings by mutableStateOf<List<Finding>>(emptyList()); private set
    var secProgress by mutableStateOf<Float?>(null); private set
    var codeFindings by mutableStateOf<List<Finding>?>(null); private set
    var codeCount by mutableStateOf(0); private set
    var apkFindings by mutableStateOf<List<Finding>?>(null); private set

    fun scanDevice() = viewModelScope.launch {
        secProgress = 0f
        withContext(Dispatchers.IO) {
            sysFindings = DeviceScan.system(ctx)
            risks = DeviceScan.apps(ctx) { secProgress = it }
        }
        secProgress = null
    }

    fun scanCode(tree: Uri) = viewModelScope.launch {
        secProgress = null; codeFindings = null; codeCount = 0
        val (n, f) = withContext(Dispatchers.IO) { CodeScan.scanTree(ctx, tree) { codeCount = it } }
        codeCount = n; codeFindings = f
    }

    fun scanApk(path: String) = viewModelScope.launch { apkFindings = withContext(Dispatchers.IO) { ApkScan.file(ctx, path) } }
    fun scanInstalled(pkg: String) = viewModelScope.launch { apkFindings = withContext(Dispatchers.IO) { ApkScan.installed(ctx, pkg) } }
    fun clearApk() { apkFindings = null }

    // ---------- trash ----------
    var trash by mutableStateOf<List<Trash.Entry>>(emptyList()); private set
    fun loadTrash() = viewModelScope.launch { trash = withContext(Dispatchers.IO) { Trash.list(ctx) } }
    fun restore(e: List<Trash.Entry>) = viewModelScope.launch {
        val n = withContext(Dispatchers.IO) { Trash.restore(ctx, e) }
        val first = e.firstOrNull()
        say("استُعيد $n ملف", first?.let { Loc(null, it.original.substringBeforeLast('/'), it.original) }); loadTrash(); scan()
    }
    fun purge(e: List<Trash.Entry>) = viewModelScope.launch { val n = withContext(Dispatchers.IO) { Trash.purge(ctx, e) }; message = "حُذف $n ملف نهائيًا"; loadTrash() }

    // ---------- Wi-Fi server ----------
    private var server: WifiServer? = null
    var serverOn by mutableStateOf(false); private set
    var serverCode by mutableStateOf(""); private set
    var urls by mutableStateOf<List<String>>(emptyList()); private set

    fun toggleServer() {
        if (server != null) { server?.stop(); server = null; serverOn = false; return }
        val code = (1000 + Random.nextInt(9000)).toString()
        val s = WifiServer(ctx, 8080, code)
        try { s.start(fi.iki.elonen.NanoHTTPD.SOCKET_READ_TIMEOUT, false) } catch (e: Exception) { message = "تعذر تشغيل الخادم: ${e.message}"; return }
        server = s; serverCode = code; serverOn = true
        urls = Net.addresses().map { "http://$it:8080" }
    }

    // ---------- gallery ----------
    var galleryProgress by mutableStateOf<Pair<Int, Int>?>(null); private set
    var galleryVersion by mutableStateOf(0); private set
    fun buildGallery() = viewModelScope.launch {
        galleryProgress = 0 to 1
        withContext(Dispatchers.IO) { Gallery.build(ctx, files) { a, b -> galleryProgress = a to b } }
        galleryProgress = null; galleryVersion++
    }
    fun tagSelected(name: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) { Gallery.tag(ctx, selectedFiles().map { it.path }, name.trim(), true) }
        message = "وُسمت ${selected.size} صورة باسم «${name.trim()}»"; selected = emptySet(); galleryVersion++
    }

    // ---------- cloud (Dropbox / Google Drive) ----------
    var cloudSrc by mutableStateOf(Src.DROPBOX)
    /** null = the phone; otherwise the cloud shown in the Files tab. */
    var source by mutableStateOf<Src?>(null)
    var cloud by mutableStateOf<Map<Src, List<CloudFile>>>(emptyMap()); private set
    var cloudLoading by mutableStateOf<Int?>(null); private set
    var cloudSel by mutableStateOf<Set<Long>>(emptySet())
    var cloudDups by mutableStateOf<List<List<CloudFile>>?>(null); private set
    var transfer by mutableStateOf<String?>(null); private set
    var cloudVersion by mutableStateOf(0); private set

    fun cloudChanged() { cloudVersion++ }
    fun cloudFiles(): List<CloudFile> = cloud[cloudSrc] ?: emptyList()

    /** Folder view for clouds (like the phone): true = browse folders, false = flat list. */
    var cloudBrowse by mutableStateOf(true)
    /** folder (lower-case path, "" = root) → its sub-folders (display paths); folder stats (files, size). */
    class CloudTree(val dirs: Map<String, List<String>>, val stats: Map<String, Pair<Int, Long>>)
    private val treeCache = HashMap<Src, Pair<List<CloudFile>, CloudTree>>()

    fun cloudMatchFolders(q: String): List<String> {
        val w = q.trim().lowercase(); if (w.isEmpty()) return emptyList()
        return cloudTree().dirs.values.flatten().filter { it.substringAfterLast('/').lowercase().contains(w) }.distinct().sortedBy { it.length }.take(300)
    }

    fun cloudTree(): CloudTree {
        val list = cloudFiles()
        treeCache[cloudSrc]?.let { (l, t) -> if (l === list) return t }
        val dirs = HashMap<String, MutableSet<String>>(); val cnt = HashMap<String, Int>(); val size = HashMap<String, Long>()
        for (f in list) {
            var cur = f.item.path.substringBeforeLast('/', "")
            var depth = 0
            while (cur.isNotEmpty() && depth++ < 50) {
                val k = cur.lowercase()
                cnt[k] = (cnt[k] ?: 0) + 1; size[k] = (size[k] ?: 0L) + f.item.size
                val parent = cur.substringBeforeLast('/', "")
                dirs.getOrPut(parent.lowercase()) { HashSet() }.add(cur)
                cur = parent
            }
        }
        val t = CloudTree(dirs.mapValues { (_, v) -> v.distinctBy { it.lowercase() }.sortedBy { it.substringAfterLast('/').lowercase() } },
            cnt.mapValues { (k, v) -> v to (size[k] ?: 0L) })
        treeCache[cloudSrc] = list to t
        return t
    }
    private fun cloudById() = cloudFiles().associateBy { it.item.id }

    /** true while a saved cloud list is shown and only the changes are being fetched */
    var cloudRefreshing by mutableStateOf(false); private set

    fun loadCloud(s: Src = cloudSrc, full: Boolean = false) = viewModelScope.launch {
        if (cloud[s] == null && !full) withContext(Dispatchers.IO) { com.aszs111.durj.cloud.CloudSync.cached(ctx, s) }?.let { cloud = cloud + (s to it) }
        cloudRefreshing = cloud[s] != null && !full
        cloudLoading = 0
        try {
            val l = withContext(Dispatchers.IO) { com.aszs111.durj.cloud.CloudSync.sync(ctx, s, full) { cloudLoading = it } }
            cloud = cloud + (s to l); cloudDups = null
            if (cloudSel.isNotEmpty()) { val ids = l.map { it.item.id }.toHashSet(); cloudSel = cloudSel.filter { it in ids }.toSet() }
        } catch (e: Exception) { message = "تعذر تحديث ملفات ${s.label}: ${e.message}" }
        cloudLoading = null; cloudRefreshing = false
    }

    fun cloudVisible(): List<CloudFile> {
        val q = query.trim().lowercase()
        val dir = (cloudFolder ?: if (cloudBrowse) "" else null)?.lowercase()
        val base = if (q.isNotEmpty()) cloudFiles().filter { (cat == "الكل" || it.item.cat == cat) && it.item.path.lowercase().contains(q) }
        else cloudFiles().filter { (dir == null || it.item.path.substringBeforeLast('/').lowercase() == dir) && (cat == "الكل" || it.item.cat == cat) }
        val c: Comparator<CloudFile> = when (sortBy) {
            SortBy.NAME -> compareBy { it.item.name.lowercase() }
            SortBy.SIZE -> compareBy { it.item.size }
            SortBy.TYPE -> compareBy<CloudFile> { it.item.ext }.thenBy { it.item.name.lowercase() }
            SortBy.DATE -> compareBy { it.item.date }
        }
        return if (desc) base.sortedWith(c.reversed()) else base.sortedWith(c)
    }

    fun findCloudDups(byName: Boolean) {
        cloudDups = Cloud.dupGroups(cloudFiles(), byName).sortedByDescending { g -> g.drop(1).sumOf { it.item.size } }
        cloudSel = emptySet()
    }
    fun clearCloudDups() { cloudDups = null }

    fun cloudAutoSelect(keepOldest: Boolean) {
        cloudSel = (cloudDups ?: return).flatMap { g ->
            val k = if (keepOldest) g.minBy { it.item.date } else g.minBy { it.item.path.length }
            g.filter { it !== k }.map { it.item.id }
        }.toSet()
    }

    fun deleteCloudSelected() = viewModelScope.launch {
        val m = cloudById(); val fs = cloudSel.mapNotNull { m[it] }
        var ok = 0
        withContext(Dispatchers.IO) { fs.forEachIndexed { i, f -> transfer = "حذف ${i + 1} من ${fs.size}"; try { Cloud.delete(ctx, f); ok++ } catch (_: Exception) {} } }
        transfer = null
        val gone = fs.map { it.item.id }.toSet()
        cloud = cloud + (cloudSrc to cloudFiles().filter { it.item.id !in gone })
        cloudDups = cloudDups?.map { g -> g.filter { it.item.id !in gone } }?.filter { it.size > 1 }
        cloudSel = emptySet(); message = "نُقل $ok ملف إلى سلة ${cloudSrc.label} (يمكن استعادتها من هناك)"
    }

    fun downloadCloudSelected() = viewModelScope.launch {
        val m = cloudById(); val fs = cloudSel.mapNotNull { m[it] }
        val dir = File(android.os.Environment.getExternalStorageDirectory(), "Download/" + cloudSrc.label)
        var ok = 0
        withContext(Dispatchers.IO) {
            fs.forEachIndexed { i, f ->
                transfer = "تنزيل ${i + 1} من ${fs.size}: ${f.item.name}"
                try { val t = Storage.uniqueTarget(dir, f.item.name); Cloud.download(ctx, f, t); ok++ } catch (_: Exception) {}
            }
            Storage.rescan(ctx, listOf(dir.absolutePath))
        }
        transfer = null; cloudSel = emptySet(); message = "نُزّل $ok ملف إلى التنزيلات/${cloudSrc.label}"
    }

    /** Opens a cloud file: downloads it to the cache first. */
    fun openCloud(f: CloudFile) = viewModelScope.launch {
        if (f.src == Src.DRIVE && (f.isGoogleNative || f.item.size == 0L) && f.link != null) {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(f.link)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            return@launch
        }
        transfer = "فتح ${f.item.name}…"
        try {
            val t = File(ctx.cacheDir, "cloud/" + f.item.name)
            withContext(Dispatchers.IO) { if (!(t.exists() && t.length() == f.item.size)) Cloud.download(ctx, f, t) }
            com.aszs111.durj.transfer.Share.open(ctx, t)
        } catch (e: Exception) { message = "تعذر الفتح: ${e.message}" }
        transfer = null
    }

    /** يرسل ملفًا محليًّا إلى «مقروءات». */
    fun readInMaqruat(files: List<File>) {
        if (!com.aszs111.durj.transfer.Share.toMaqruat(ctx, files)) message = "«مقروءات» غير مثبّت: فُتح موقعه، فثبّته من قائمة المتصفح («إضافة إلى الشاشة الرئيسية») ثم أعد المحاولة"
    }

    /** ينزّل كتب السحابة المحددة إلى الذاكرة المؤقتة ثم يرسلها إلى «مقروءات». */
    var bookAsk by mutableStateOf<CloudFile?>(null)
    fun readCloudInMaqruat(only: List<CloudFile>? = null) = viewModelScope.launch {
        val m = cloudById(); val fs = (only ?: cloudSel.mapNotNull { m[it] }).filter { it.item.ext.lowercase() in com.aszs111.durj.transfer.Share.BOOK }
        if (fs.isEmpty()) { message = "اختر كتابًا: PDF أو EPUB أو Word أو نصًّا"; return@launch }
        try {
            val out = withContext(Dispatchers.IO) { fs.mapIndexed { i, f ->
                transfer = "تجهيز ${i + 1} من ${fs.size}: ${f.item.name}"
                val t = File(ctx.cacheDir, "cloud/" + f.item.name); t.parentFile?.mkdirs()
                if (!(t.exists() && t.length() == f.item.size)) Cloud.download(ctx, f, t); t } }
            transfer = null; cloudSel = emptySet(); readInMaqruat(out)
        } catch (e: Exception) { transfer = null; message = "تعذر التجهيز: ${e.message}" }
    }

    fun uploadSelected(s: Src, folder: String) = viewModelScope.launch {
        val fs = selectedFiles()
        var ok = 0
        withContext(Dispatchers.IO) {
            fs.forEachIndexed { i, f ->
                try {
                    Cloud.upload(ctx, s, f.file, folder) { b -> transfer = "رفع ${i + 1} من ${fs.size} إلى ${s.label}: ${f.name} — ${(b * 100 / f.size.coerceAtLeast(1))}٪" }
                    ok++
                } catch (e: Exception) { message = "تعذر رفع ${f.name}: ${e.message}" }
            }
        }
        transfer = null; selected = emptySet(); message = "رُفع $ok ملف إلى ${s.label}/${folder.trim('/')}"
        if (cloud.containsKey(s)) loadCloud(s)
    }

    /** Shows (in the Files tab) phone files that already have a copy in the current cloud. */
    fun showBackedUp() {
        val l = Cloud.backedUp(files, cloudFiles())
        aiResult = l.sortedByDescending { it.size }
        aiExplain = "ملفات على الجوال لها نسخة في ${cloudSrc.label} (بالاسم والحجم): ${l.size} — ${com.aszs111.durj.data.Fmt.size(l.sumOf { it.size })}"
    }

    // ---------- recover deleted files ----------
    var lost by mutableStateOf<Map<String, List<Lost>>>(emptyMap()); private set
    var lostBusy by mutableStateOf<String?>(null); private set

    fun loadLost(kind: String) = viewModelScope.launch {
        lostBusy = "جارٍ البحث…"
        try {
            val l = withContext(Dispatchers.IO) {
                when (kind) {
                    "system" -> Recover.systemTrash(ctx)
                    "hidden" -> Recover.hidden(files)
                    "dropbox" -> Recover.dropboxDeleted(ctx) { lostBusy = "جارٍ البحث في Dropbox… $it" }
                    else -> Recover.driveTrash(ctx)
                }
            }
            lost = lost + (kind to l)
        } catch (e: Exception) { message = "تعذر البحث: ${e.message}" }
        lostBusy = null
        if (kind == "dropbox") verifyDropbox()
    }

    // Dropbox lists every file ever deleted; check each one and keep only those it still keeps.
    private var verifyJob: kotlinx.coroutines.Job? = null
    var verifyInfo by mutableStateOf<String?>(null); private set

    fun verifyDropbox() {
        verifyJob?.cancel()
        verifyJob = viewModelScope.launch {
            val todo = (lost["dropbox"] ?: return@launch).filter { !Recover.isChecked(ctx, it.ref) }
            if (todo.isEmpty()) { verifyInfo = null; return@launch }
            val sem = kotlinx.coroutines.sync.Semaphore(4)
            var done = 0
            try {
                todo.chunked(40).forEach { chunk ->
                    val res = kotlinx.coroutines.coroutineScope {
                        chunk.map { l ->
                            async(Dispatchers.IO) { sem.acquire(); try { l.ref to runCatching { Recover.dropboxCheck(ctx, l.ref) }.getOrNull() } finally { sem.release() } }
                        }.map { it.await() }
                    }.toMap()
                    done += chunk.size
                    val cur = lost["dropbox"] ?: emptyList()
                    lost = lost + ("dropbox" to cur.mapNotNull { l ->
                        if (!res.containsKey(l.ref)) l
                        else res[l.ref]?.let { r -> l.copy(item = l.item.copy(size = r.size, date = r.deleted), note = "قابل للاسترجاع") }
                    })
                    val ok = (lost["dropbox"] ?: emptyList()).count { it.note.isNotEmpty() }
                    verifyInfo = "فحص قابلية الاسترجاع: $done من ${todo.size} — الصالح حتى الآن: $ok"
                    withContext(Dispatchers.IO) { Recover.saveRevs(ctx) }
                }
            } finally {
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { Recover.saveRevs(ctx) }
            }
            val left = lost["dropbox"] ?: emptyList()
            lost = lost + ("dropbox" to left.filter { it.note.isNotEmpty() })
            verifyInfo = null
            message = "اكتمل الفحص: ${left.count { it.note.isNotEmpty() }} ملف قابل للاسترجاع في Dropbox"
        }
    }

    fun restoreLost(kind: String, items: List<Lost>) = viewModelScope.launch {
        lostBusy = "جارٍ الاسترجاع…"
        val n = withContext(Dispatchers.IO) {
            when (kind) {
                "hidden" -> Recover.restoreHidden(ctx, items)
                "dropbox" -> Recover.restoreDropbox(ctx, items)
                else -> Recover.restoreDrive(ctx, items)
            }
        }
        lostBusy = null
        val first = items.firstOrNull()
        val loc = first?.let {
            when (kind) {
                "hidden" -> Loc(null, File(android.os.Environment.getExternalStorageDirectory(), "Download/مسترجع").absolutePath, it.item.name)
                "dropbox" -> Loc(Src.DROPBOX, it.item.path.substringBeforeLast('/'), it.item.path)
                else -> Loc(Src.DRIVE, "", "id:" + it.ref)
            }
        }
        say(when (kind) {
            "hidden" -> "نُسخ $n ملف إلى التنزيلات/مسترجع"
            "dropbox" -> "استُرجع $n ملف إلى مكانه في Dropbox"
            else -> "استُرجع $n ملف إلى مكانه في Google Drive"
        }, if (n > 0) loc else null)
        if (kind != "hidden") { loadLost(kind); loadCloud(if (kind == "dropbox") Src.DROPBOX else Src.DRIVE) } else scan()
    }

    fun afterSystemRestore(items: List<Lost>) {
        loadLost("system"); scan()
        val l = items.firstOrNull()
        val orig = l?.let { File(File(it.item.path).parent ?: "", it.item.name).absolutePath }
        say("استُرجعت الملفات إلى أماكنها", orig?.let { Loc(null, it.substringBeforeLast('/'), it) })
    }

    override fun onCleared() { server?.stop(); super.onCleared() }
}
