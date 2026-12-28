package dev.uredo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File

/** A running program or command, with its output as it arrives and a way to type back. */
class Session { var text by mutableStateOf(""); var running by mutableStateOf(false); private var p: Process? = null; private var typed = false
    suspend fun run(proc: () -> Process, tail: (Int) -> String): Int = withContext(Dispatchers.IO) { running = true
        try { val q = proc(); p = q; val sb = StringBuilder(); val done = CompletableDeferred<Unit>(); val pump = launch { while (!done.isCompleted) { delay(50); flush(sb) }; flush(sb) }
            val r = q.inputStream.reader(); val b = CharArray(4096); try { while (true) { val n = r.read(b); if (n < 0) break; synchronized(sb) { sb.append(b, 0, n); if (sb.length > 60_000) sb.delete(0, sb.length - 60_000) } } } catch (_: java.io.IOException) {}
            val x = q.waitFor(); done.complete(Unit); pump.join(); withContext(Dispatchers.Main) { text += tail(x) }; x } catch (e: Exception) { withContext(NonCancellable + Dispatchers.Main) { text += "\n${e.message}\n" }; -1 } finally { running = false; p = null } }
    private suspend fun flush(sb: StringBuilder) { val s = synchronized(sb) { val s = sb.toString(); sb.setLength(0); s }; if (s.isNotEmpty()) withContext(Dispatchers.Main) { text = (text + s).takeLast(80_000) } }
    fun send(s: String) { text += "$s\n"; val q = p ?: return; Thread { runCatching { q.outputStream.write("$s\n".toByteArray()); q.outputStream.flush() } }.start() }
    fun eof() { p?.let { q -> Thread { runCatching { q.outputStream.close() } }.start() } }
    fun stop() { p?.destroyForcibly() } }

/** The crates that ship with the app, and how a manifest asks for them. */
val SHELF = mapOf("anyhow" to "\"1\"", "thiserror" to "\"2\"", "serde" to "{ version = \"1\", features = [\"derive\"] }", "serde_json" to "\"1\"", "itertools" to "\"0.14\"", "rand" to "\"0.9\"", "regex" to "\"1\"", "rayon" to "\"1\"", "tokio" to "{ version = \"1\", features = [\"full\"] }", "clap" to "{ version = \"4\", features = [\"derive\"] }")
/** Adds whichever shelf crates [src] mentions to a manifest that doesn't have them yet. */
fun withShelf(manifest: String, src: String): String { val need = SHELF.filter { (n, _) -> Regex("(?m)(?<![\\w:])$n::").containsMatchIn(src) && !Regex("(?m)^$n\\b").containsMatchIn(manifest) }; if (need.isEmpty()) return manifest
    val add = need.entries.joinToString("") { "${it.key} = ${it.value}\n" }; return if ("[dependencies]\n" in manifest) manifest.replaceFirst("[dependencies]\n", "[dependencies]\n$add") else manifest.trimEnd() + "\n\n[dependencies]\n$add" }

class Bench(private val app: Uredo) {
    val dir = File(app.ctx.filesDir, "bench").apply { mkdirs() }; val projects = mutableStateListOf<String>(); var project by mutableStateOf("scratch"); var file by mutableStateOf("src/main.rs"); val files = mutableStateListOf<String>(); private val buffers = HashMap<String, Buffer>()
    val out = Session(); val term = Session(); var cwd by mutableStateOf(dir); var diags by mutableStateOf<List<Diag>>(emptyList()); var raw by mutableStateOf(""); var busy by mutableStateOf<String?>(null); var trace by mutableStateOf<Trace?>(null); var release by mutableStateOf(false); var profile by mutableStateOf<Profile?>(null); var pane by mutableIntStateOf(0); var height by mutableFloatStateOf(.36f)
    private var job: Job? = null; val root get() = File(dir, project)
    val buffer: Buffer get() = buffers.getOrPut("$project/$file") { Buffer(runCatching { File(root, file).readText() }.getOrDefault("")) }
    init { if (!File(dir, "scratch").exists()) create("scratch", HELLO); projects += dir.listFiles().orEmpty().filter { it.isDirectory }.map { it.name }.sorted(); open("scratch") }
    private fun create(n: String, main: String) { val r = File(dir, n); File(r, "src").mkdirs(); File(r, "Cargo.toml").writeText("[package]\nname = \"$n\"\nversion = \"0.1.0\"\nedition = \"2024\"\n\n[dependencies]\n"); File(r, "src/main.rs").writeText(main) }
    fun open(n: String) { save(); project = n; file = if (File(root, "src/main.rs").exists()) "src/main.rs" else "src/lib.rs"; list(); diags = emptyList(); trace = null; profile = null; cwd = root }
    /** After files were replaced behind our back. */
    fun reload() { buffers.clear(); projects.clear(); projects += dir.listFiles().orEmpty().filter { it.isDirectory }.map { it.name }.sorted(); project = "scratch"; file = "src/main.rs"; open("scratch") }
    fun list() { files.clear(); files += root.walkTopDown().onEnter { it.name != "target" && !it.name.startsWith(".") }.filter { it.isFile && it.name != "Cargo.lock" && it.length() < 400_000 }.map { it.relativeTo(root).path }.sorted() }
    fun new(name: String): String? { val n = name.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-").trim('-'); if (n.isEmpty() || n[0].isDigit()) return "Start the name with a letter."; if (File(dir, n).exists()) return "There is already a project called $n."; create(n, HELLO); projects += n; projects.sort(); open(n); return null }
    fun add(path: String): String? { val p = path.trim().trimStart('/'); val f = File(root, p); if (p.isEmpty() || !f.canonicalPath.startsWith(root.canonicalPath)) return "That path is outside the project."; if (f.exists()) return "$p already exists."; f.parentFile?.mkdirs(); f.writeText(""); list(); file = p; return null }
    fun delete(p: String) { File(root, p).delete(); buffers.remove("$project/$p"); list(); if (file == p) file = files.firstOrNull { it.endsWith(".rs") } ?: files.firstOrNull() ?: "src/main.rs" }
    fun drop(n: String) { File(dir, n).deleteRecursively(); buffers.keys.removeAll { it.startsWith("$n/") }; projects -= n; if (n == "scratch") { create("scratch", HELLO); projects.add(0, "scratch") }; project = "scratch"; open("scratch") }
    fun save() { files.forEach { f -> buffers["$project/$f"]?.let { b -> val t = File(root, f); if (runCatching { t.readText() }.getOrNull() != b.text) { t.parentFile?.mkdirs(); t.writeText(b.text) } } } }
    fun scratch(src: String) { open("scratch"); buffer.put(TextFieldValue(src)); val m = File(root, "Cargo.toml"); val t = withShelf(m.readText(), src); m.writeText(t); buffers["$project/Cargo.toml"]?.put(TextFieldValue(t)); save() }
    fun adopt(id: String, src: String, tests: String) { val n = "build-$id"; if (!File(dir, n).exists()) { create(n, src.trimEnd() + (if ("fn main" in src) "" else "\n\nfn main() {}\n") + "\n\n#[cfg(test)]\nmod tests {\n    use super::*;\n${tests.prependIndent("    ")}\n}\n"); projects += n; projects.sort() }; open(n) }

    private fun work(name: String, f: suspend () -> Unit) { stop(); save(); job = app.scope.launch { busy = name; try { f() } finally { busy = null } } }
    fun stop() { out.stop(); job?.cancel(); busy = null }
    private fun show(b: Built) { diags = b.diags; raw = b.raw; b.errors.firstOrNull()?.code?.let(app.learner::met); buffer.diags = b.diags.filter { d -> d.at?.file?.let { file.endsWith(it) || it.endsWith(file) } == true }; if (!b.ok) pane = 1 }
    fun run() = work("cargo build") { out.text = ""; val b = app.engine.cargo(root, "build", release); show(b); if (!b.ok) return@work
        if (b.binary == null) { out.text = "Built in ${b.millis} ms. A library has nothing to run. Try Test."; pane = 0; return@work }
        busy = null; pane = 0; val t = System.nanoTime(); out.run({ app.engine.process(app.engine.runCommand(b.binary), root, mapOf("RUST_BACKTRACE" to "1"), true) }) { x -> val ms = (System.nanoTime() - t) / 1_000_000; "\n${if (x == 0) "Finished" else "Ended with code $x"} after $ms ms. Built in ${b.millis} ms${if (release) ", optimised" else ""}.\n" } }
    fun command(name: String, vararg a: String) = work(name) { out.text = ""; pane = 0; out.run({ app.engine.process(listOf("${app.engine.root}/bin/cargo", *a), root, mapOf("LD_PRELOAD" to "${app.engine.root}/lib/libshim.so", "CARGO_TERM_COLOR" to "always"), true) }) { x -> if (x == 0) "\nAll good.\n" else "\nEnded with code $x.\n" } }
    fun check() = work("cargo check") { show(app.engine.cargo(root, "check")); pane = 1 }
    fun clippy() = work("clippy") { show(app.engine.cargo(root, "clippy")); pane = 1 }
    fun format() = work("rustfmt") { app.engine.format(buffer.text)?.let { buffer.put(TextFieldValue(it)); save() } ?: app.toast("rustfmt needs code that parses. Fix the error first.") }
    fun profile() = work("Profiling") { val (b, r) = app.engine.profile(root); show(b); if (!b.ok) return@work; if (r == null) { app.toast("A library has nothing to run. Profile a program that uses it."); return@work }; r.onSuccess { profile = it; pane = 4; height = .62f }.onFailure { app.toast(it.message ?: "") } }
    fun expand() = work("Expanding") { val r = app.engine.expand(root); out.text = if (r.exit == 0) r.out else r.err; pane = 0; height = .62f }
    fun lens() = work("Looking inside") { val c = app.engine.build(buffer.text, File(app.engine.work, "lenscheck")); if (!c.ok) { show(c); return@work }; app.engine.lens(buffer.text).onSuccess { trace = it; pane = 2; height = .62f }.onFailure { app.toast(it.message ?: "") } }
    fun live() { if (busy != null || out.running || !file.endsWith(".rs")) return; save(); job = app.scope.launch { val v = buffer.version; val b = app.engine.cargo(root, "check"); if (buffer.version == v) { diags = b.diags; raw = b.raw; buffer.diags = b.diags.filter { d -> (d.isError || d.code !in quietLints) && d.at?.file?.let { file.endsWith(it) || it.endsWith(file) } == true } } } }
    fun shell(cmd: String) { if (term.running) { term.send(cmd); return }; if (cmd.isBlank()) return; if (cmd.trim() == "clear") { term.text = ""; return }; save(); term.text += "$ $cmd\n"; val mark = File(app.engine.work, "cwd")
        app.scope.launch { term.run({ app.engine.process(listOf("/system/bin/sh", "-c", "$cmd\nx=\$?; pwd > '$mark'; exit \$x"), cwd, mapOf("LD_PRELOAD" to "${app.engine.root}/lib/libshim.so", "CARGO_TERM_COLOR" to "always"), true) }) { x -> if (x == 0) "" else "(code $x)\n" }; runCatching { File(mark.readText().trim()) }.getOrNull()?.takeIf { it.isDirectory }?.let { cwd = it }; buffers.keys.filter { it.startsWith("$project/") }.forEach { k -> val f = File(dir, k); val b = buffers[k]!!; if (f.exists() && f.readText() != b.text) b.put(TextFieldValue(f.readText())) }; projects.clear(); projects += dir.listFiles().orEmpty().filter { it.isDirectory }.map { it.name }.sorted(); list() } }
    companion object { const val HELLO = "fn main() {\n    println!(\"Hello from your own compiler.\");\n}\n" }
}

@Composable fun BenchScreen(app: Uredo) = Underside { val c = side; val b = app.bench; val buf = b.buffer; val typing = WindowInsets.isImeVisible2(); var menu by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf<String?>(null) }; var inCode by remember { mutableStateOf(false) }
    LaunchedEffect(buf, buf.version) { if (buf.version > 0) { delay(400); b.save(); if (app.learner.live) { delay(700); b.live() } } }
    DisposableEffect(Unit) { onDispose { b.save() } }
    BackHandler(menu) { menu = false }
    BoxWithConstraints(Modifier.fillMaxSize().background(c.ground).statusBarsPadding().imePadding()) { val wide = maxWidth > 780.dp; val full = maxHeight
        val top: @Composable () -> Unit = { Row(Modifier.fillMaxWidth().background(c.ground), verticalAlignment = Alignment.CenterVertically) {
            Tap(b.project, color = c.ink) { menu = !menu }; Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) { b.files.filter { it.endsWith(".rs") || it.endsWith(".toml") }.forEach { f -> val on = f == b.file; Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Tab) { b.save(); b.file = f }.drawBehind { if (on) drawLine(c.spore, Offset(0f, size.height), Offset(size.width, size.height), 4.dp.toPx()) }.padding(10.dp, 13.dp)) { BasicText(f.removePrefix("src/"), style = code(13.5.sp, if (on) c.ink else c.quiet)) } } }
            if (b.busy != null || b.out.running) Tap("Stop", color = c.excl) { b.stop() } else Tap("Run", color = c.spore, size = 17.sp) { app.hideKeys(); b.run() } } }
        val editor: @Composable (Modifier) -> Unit = { m -> Column(m) { key(buf) { Editor(buf, Modifier.weight(1f).fillMaxWidth(), app.learner.size) { inCode = it } }; if (typing && inCode) KeyStrip(buf) } }
        Column(Modifier.fillMaxSize()) { top(); if (wide) Row(Modifier.weight(1f)) { editor(Modifier.weight(1.2f)); Panel(app, b, Modifier.weight(1f).fillMaxHeight(), false, full) } else { editor(Modifier.weight(1f)); if (!typing || !inCode) Panel(app, b, Modifier.fillMaxWidth().height(full * b.height), true, full) } }
        if (menu) Column(Modifier.padding(top = 48.dp).width(300.dp).heightIn(max = full * .8f).clip(RoundedCornerShape(bottomEnd = 6.dp)).background(c.raised).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            BasicText("Files in ${b.project}", Modifier.padding(14.dp, 6.dp), label()); b.files.forEach { f -> Row(verticalAlignment = Alignment.CenterVertically) { Tap(f, Modifier.weight(1f), color = if (f == b.file) c.spore else c.ink) { b.save(); b.file = f; menu = false }; if (f != "Cargo.toml" && f != "src/main.rs") Confirm("Delete") { b.delete(f) } } }
            Tap("New file") { naming = "file" }; BasicText("Projects", Modifier.padding(14.dp, 12.dp, 14.dp, 4.dp), label()); b.projects.forEach { p -> Row(verticalAlignment = Alignment.CenterVertically) { Tap(p, Modifier.weight(1f), color = if (p == b.project) c.spore else c.ink) { b.open(p); menu = false }; Confirm(if (p == "scratch") "Clear" else "Delete") { b.drop(p) } } }; Tap("New project") { naming = "project" }
            naming?.let { k -> Ask(if (k == "file") "src/parser.rs" else "my-tool", if (k == "file") "Create file" else "Create project") { v -> val e = if (k == "file") b.add(v) else b.new(v); if (e == null) { naming = null; menu = false } else app.toast(e) } } } }
}
@Composable private fun Confirm(t: String, f: () -> Unit) { var sure by remember { mutableStateOf(false) }; LaunchedEffect(sure) { if (sure) { delay(3000); sure = false } }; Tap(if (sure) "Sure?" else t, color = if (sure) side.excl else side.quiet, size = 13.sp) { if (sure) f() else sure = true } }
@Composable private fun Ask(hint: String, verb: String, f: (String) -> Unit) { val c = side; var v by remember { mutableStateOf("") }; val fr = remember { androidx.compose.ui.focus.FocusRequester() }; LaunchedEffect(Unit) { fr.requestFocus() }
    Column(Modifier.padding(14.dp)) { BasicTextField(v, { v = it }, Modifier.fillMaxWidth().focusRequester(fr), textStyle = code(15.sp), cursorBrush = SolidColor(c.spore), singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii, ImeAction.Done), keyboardActions = KeyboardActions { f(v) }, decorationBox = { i -> Box(Modifier.background(c.ground, RoundedCornerShape(4.dp)).padding(12.dp)) { if (v.isEmpty()) BasicText(hint, style = code(15.sp, c.quiet)); i() } }); Tap(verb) { f(v) } } }

@Composable private fun Panel(app: Uredo, b: Bench, m: Modifier, drag: Boolean, full: Dp) { val c = side; val d = LocalDensity.current; val errs = b.diags.count { it.isError }
    Column(m.background(c.raised)) {
        Column(if (drag) Modifier.pointerInput(Unit) { detectVerticalDragGestures { ch, y -> ch.consume(); b.height = (b.height - y / with(d) { full.toPx() }).coerceIn(.13f, .86f) } } else Modifier) {
            if (drag) Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 7.dp).size(44.dp, 4.dp).background(c.vein, RoundedCornerShape(2.dp)))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { listOf("Output", if (b.diags.isEmpty()) "Problems" else "Problems ${b.diags.size}", "Lens", "Terminal", "Tools").forEachIndexed { i, t -> Tap(t, color = if (i == b.pane) c.spore else if (i == 1 && errs > 0) c.excl else c.quiet) { b.pane = i; if (b.height < .25f) b.height = .4f } } } }
        Box(Modifier.weight(1f).fillMaxWidth()) { b.busy?.let { Busy(it, Modifier.padding(horizontal = 16.dp)) } ?: when (b.pane) {
            0 -> Console(b.out, if (b.out.text.isEmpty()) "Run a program and what it prints appears here." else "", b.out.running, "type a line for the program") { b.out.send(it) }
            1 -> if (b.diags.isEmpty()) Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { if (b.raw.isNotEmpty()) BasicText(ansi(b.raw, c), style = code(12.5.sp)) else Prose("No problems. Clippy, under Tools, is pickier than the compiler.", body(15.sp, c.quiet)) }
                else LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 30.dp)) { itemsIndexed(b.diags.sortedBy { !it.isError }) { i, x -> val src = x.at?.file?.let { f -> runCatching { File(b.root, f).readText() }.getOrNull() } ?: b.buffer.text; if (i > 0) Box(Modifier.padding(vertical = 16.dp).fillMaxWidth().height(1.dp).background(c.vein)); x.at?.let { BasicText(it.file, style = label()) }; Teacher(x, src, app.course, { app.engine.explain(it) }, onLine = { n -> x.at?.file?.let { f -> if (f in b.files) b.file = f }; b.buffer.line(n) }, onLesson = { app.go(Screen.Lesson(it.id)) }) } }
            2 -> b.trace?.let { LensView(it, modifier = Modifier.verticalScroll(rememberScrollState()), codeLines = 6) } ?: Column(Modifier.padding(16.dp)) { Prose("The lens runs your program and records its memory at every step: which variable owns what, where each reference points, when each block is freed. It works on one file at a time.", body(15.sp, c.quiet)); Tap("Look inside ${b.file.removePrefix("src/")}") { app.hideKeys(); b.lens() } }
            3 -> Console(b.term, if (b.term.text.isEmpty()) "A real shell. Try: cargo new hello, cargo test, cargo doc, rustc --explain E0502, ls ${'$'}UREDO/sysroot/shelf" else "", true, if (b.term.running) "input for the program" else "${b.cwd.name} $") { b.shell(it) }
            else -> Column(Modifier.verticalScroll(rememberScrollState()).padding(6.dp)) { b.profile?.let { Heat(it, { h -> runCatching { File(b.root, h.file).readLines()[h.line - 1].trim() }.getOrDefault("") }, { b.profile = null }) { h -> if (h.file in b.files) b.file = h.file; b.buffer.line(h.line); b.height = .36f }; return@Column }; @Composable fun Tool(n: String, w: String, f: () -> Unit) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).clickable(role = Role.Button) { app.hideKeys(); f() }.padding(12.dp, 8.dp)) { BasicText(n, style = body(16.sp)); BasicText(w, style = label()) }
                Tool("Test", "cargo test: run every #[test]") { b.command("cargo test", "test") }; Tool("Lens", "Watch this file's memory as it runs") { b.lens() }; Tool("Clippy", "Hundreds of checks for unidiomatic code") { b.clippy() }; Tool("Format", "rustfmt, the style everyone uses") { b.format() }; Tool("Check", "Find errors without building") { b.check() }; Tool("Profile", "Where does the time go? Shown line by line") { b.profile() }; Tool("Expand macros", "Your code after every macro has run") { b.expand() }; Tool(if (b.release) "Optimised build: on" else "Optimised build: off", "Slower to compile, far faster to run. Use it before you measure anything") { b.release = !b.release }; SaveTap(app, "Export ${b.project} as a zip", { "${b.project}.zip" }) { listOf(b.project to b.root) } } } } } }

/** The profiler's answer: the project's own lines, hottest first, with the share of time as the length of the bar behind them. */
@Composable private fun Heat(p: Profile, code: (Hot) -> String, close: () -> Unit, go: (Hot) -> Unit) { val c = side
    Row(verticalAlignment = Alignment.CenterVertically) { BasicText("Where the time went", Modifier.weight(1f).padding(12.dp, 6.dp), head(20.sp)); Tap("Tools", color = c.quiet, size = 14.sp) { close() } }
    if (p.total < 15) { Prose("The program finished after ${p.millis} ms, too soon to say anything reliable. Give it more work, or repeat the interesting part in a loop.", body(15.sp, c.quiet), Modifier.padding(12.dp, 4.dp)); return }
    Prose("${p.total} looks at the optimised program${if (p.cut) ", stopped after ${p.millis / 1000} seconds" else " in ${p.millis} ms"}. The bar shows how often a line was the one at work, together with any library code it called.", body(14.sp, c.quiet), Modifier.padding(12.dp, 0.dp, 12.dp, 8.dp))
    val most = p.hot.groupBy { it.file to it.line }.values.map { l -> l[0].copy(own = l.sumOf { it.own }, all = l.sumOf { it.all }) }.sortedByDescending { it.own * 1000L + it.all }.filter { it.own * 100 >= p.total || it.all * 20 >= p.total }.take(12)
    most.forEach { h -> val s = h.own / p.total.toFloat(); val src = remember(h) { code(h) }
        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(5.dp)).drawBehind { drawRect(c.raised); drawRect(c.spore.copy(.16f + .5f * s), size = size.copy(width = size.width * s)) }.clickable(role = Role.Button) { go(h) }.padding(12.dp, 8.dp)) {
            Row { BasicText("${(s * 100).toInt()} %", Modifier.width(52.dp), code(14.sp)); BasicText(Paint.rust(src, c).firstOrNull() ?: AnnotatedString(""), Modifier.weight(1f), code(13.sp), softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, maxLines = 1) }
            BasicText("${h.file.removePrefix("src/")} line ${h.line}${if (h.all > h.own) ", ${h.all * 100 / p.total} % with everything below it" else ""}", Modifier.padding(start = 52.dp), label()) } }
    if (p.other * 20 > p.total) Prose("The remaining ${p.other * 100 / p.total} % could not be traced to a line of yours: the system, or library code entered some other way.", body(14.sp, c.quiet), Modifier.padding(12.dp, 8.dp)) }

@Composable private fun Console(s: Session, empty: String, input: Boolean, hint: String, send: (String) -> Unit) { val c = side; val v = rememberScrollState(); var t by remember { mutableStateOf("") }; LaunchedEffect(s.text) { delay(30); v.scrollTo(v.maxValue) }
    Column(Modifier.fillMaxSize()) { androidx.compose.foundation.text.selection.SelectionContainer(Modifier.weight(1f)) { Column(Modifier.fillMaxSize().verticalScroll(v).padding(16.dp, 4.dp)) { if (empty.isNotEmpty() && s.text.isEmpty()) Prose(empty, body(15.sp, c.quiet)) else BasicText(remember(s.text) { ansi(s.text.takeLast(24_000), c) }, style = code(13.sp)) } }
        if (input) PlainKeys { Row(Modifier.fillMaxWidth().background(c.ground), verticalAlignment = Alignment.CenterVertically) { BasicTextField(t, { t = it }, Modifier.weight(1f).padding(16.dp, 13.dp).semantics { contentDescription = hint }, textStyle = code(14.sp), cursorBrush = SolidColor(c.spore), singleLine = true, keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Ascii, ImeAction.Send), keyboardActions = KeyboardActions { send(t); t = "" }, decorationBox = { i -> Box { if (t.isEmpty()) BasicText(hint, style = code(14.sp, c.quiet)); i() } }); if (s.running) { Tap("End input", color = c.quiet, size = 13.sp) { s.eof() }; Tap("Stop", color = c.excl, size = 13.sp) { s.stop() } } else Tap("Send") { send(t); t = "" } } } } }
