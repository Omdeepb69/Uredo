package dev.uredo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.*
import java.util.zip.*

/** Getting work out of the app and back in, through files the person chooses. There is no account to keep it for them. */
object Keep {
    private fun mine(root: File) = root.walkTopDown().onEnter { it.name != "target" }.filter { it.isFile }
    fun zip(roots: List<Pair<String, File>>, to: OutputStream) = ZipOutputStream(BufferedOutputStream(to)).use { z ->
        roots.forEach { (name, root) -> mine(root).forEach { f -> z.putNextEntry(ZipEntry(if (root.isFile) name else "$name/${f.relativeTo(root).invariantSeparatorsPath}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry() } } }
    /** Unpacks a backup made by [zip] into [dir]. Entries that would land elsewhere, and anything that isn't a backup, are refused. */
    fun unzip(from: InputStream, dir: File): Int { var n = 0; val home = dir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(from)).use { z -> while (true) { val e = z.nextEntry ?: break; if (e.isDirectory) continue; val f = File(dir, e.name)
            if (!f.canonicalPath.startsWith(home) || !(e.name == "learner.json" || e.name.startsWith("bench/"))) throw IOException("This file isn't a backup from Uredo."); f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) }; n++ } }
        if (n == 0) throw IOException("This file isn't a backup from Uredo."); return n }
}

/** A tap that lets the person choose a place and writes a zip there. */
@Composable fun SaveTap(app: Uredo, name: String, file: () -> String, what: () -> List<Pair<String, File>>) { val go = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri -> if (uri != null) app.scope.launch { val r = withContext(Dispatchers.IO) { runCatching { app.ctx.contentResolver.openOutputStream(uri)!!.use { Keep.zip(what(), it) } } }; app.toast(if (r.isSuccess) "Saved." else "That didn't work: ${r.exceptionOrNull()?.message}") } }
    Tap(name) { app.learner.save(); app.bench.save(); runCatching { go.launch(file()) }.onFailure { app.toast("This device has no file chooser.") } } }

@Composable fun RestoreTap(app: Uredo) { var sure by remember { mutableStateOf(false) }
    val go = rememberLauncherForActivityResult(OpenDocument()) { uri -> if (uri != null) app.scope.launch { val tmp = File(app.ctx.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        val r = withContext(Dispatchers.IO) { runCatching { app.ctx.contentResolver.openInputStream(uri)!!.use { Keep.unzip(it, tmp) }; File(tmp, "bench").takeIf { it.isDirectory }?.copyRecursively(app.bench.dir, true); File(tmp, "learner.json").takeIf { it.exists() } } }
        r.onSuccess { l -> l?.let { app.learner.restore(it.readText()) }; app.bench.reload(); app.toast("Restored.") }.onFailure { app.toast(it.message ?: "That file could not be read.") }; tmp.deleteRecursively() } }
    if (!sure) Tap("Restore a copy") { sure = true } else { Prose("This replaces your progress, and any project with the same name as one in the copy.", label()); Row { Tap("Choose the file") { sure = false; runCatching { go.launch(arrayOf("application/zip", "application/octet-stream")) } }; Tap("Leave it", color = side.quiet) { sure = false } } } }

@Composable fun NoticesScreen(app: Uredo) { val text = remember { app.ctx.assets.open("notices.txt").bufferedReader().readText().split("\n\n") }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding(), contentPadding = PaddingValues(bottom = 40.dp)) { item { Row(verticalAlignment = Alignment.CenterVertically) { Arrow(true, true, "Back") { app.back() }; BasicText("Made of", style = head(24.sp)) } }
        items(text) { BasicText(it, Modifier.padding(22.dp, 6.dp), body(13.5.sp)) } } }
