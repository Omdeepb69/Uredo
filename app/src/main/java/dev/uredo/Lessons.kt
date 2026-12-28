package dev.uredo

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

private fun stop(l: Lesson, from: Int): Int { var i = from; while (i < l.beats.size) { val t = l.beats[i++].t; if (t != "say" && t != "code") break }; return i }

@Composable fun LessonScreen(app: Uredo, l: Lesson) {
    val c = side; val me = app.learner; val scroll = rememberScrollState(); val scope = rememberCoroutineScope()
    var shown by remember(l) { mutableIntStateOf((me.place[l.id] ?: 0).let { if (it > 0) it else stop(l, 0) }.coerceAtMost(l.beats.size)) }
    val answered = remember(l) { mutableStateMapOf<Int, Boolean>().apply { for (i in 0 until (me.place[l.id] ?: 0) - 1) put(i, true) } }
    val was = remember(l) { l.id in me.done }
    val current = shown - 1; val open = l.beats.getOrNull(current)?.let { !it.asks || answered[current] == true || me.passed[it.id] == true } ?: true
    val grow by animateFloatAsState(if (l.beats.isEmpty()) 1f else shown / l.beats.size.toFloat(), tween(700, easing = FastOutSlowInEasing), label = "vein")
    BackHandler { app.back() }
    Column(Modifier.fillMaxSize().background(c.ground).safeDrawingPadding().verticalScroll(scroll)) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) { Arrow(true, true, "Back to the leaf") { app.back() }; BasicText(app.course.chapters[l.chapter].word, Modifier.weight(1f), label()); app.course.lessons.getOrNull(app.course.lessons.indexOf(l) + 1)?.let { n -> if (was) Tap("Next lesson") { app.swap(Screen.Lesson(n.id)) } } }
        Row(Modifier.height(IntrinsicSize.Min).widthIn(max = 720.dp).align(Alignment.CenterHorizontally)) {
            // the midrib runs on down the margin of the lesson
            Box(Modifier.width(22.dp).fillMaxHeight().drawBehind {
                val x = 12.dp.toPx(); val p = Path().apply { moveTo(x, 0f); var y = 0f; var k = 1f; while (y < size.height) { quadraticTo(x + 5.dp.toPx() * k, y + 60.dp.toPx(), x, y + 120.dp.toPx()); y += 120.dp.toPx(); k = -k } }
                drawPath(p, c.vein, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx())); clipRectTo(size.height * grow) { drawPath(p, c.spore, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx())) } })
            Column(Modifier.weight(1f).padding(start = 6.dp, end = 18.dp)) {
                BasicText(l.title, Modifier.semantics { heading() }, head(40.sp)); Spacer(Modifier.height(10.dp)); Prose(l.goal, body(17.sp, c.quiet)); Spacer(Modifier.height(18.dp))
                for (i in 0 until shown) key(l.beats[i].id) { val b = l.beats[i]; val fresh = remember { MutableTransitionState(i < (me.place[l.id] ?: 0) || i == 0).apply { targetState = true } }
                    AnimatedVisibility(fresh, enter = fadeIn(tween(420)) + slideInVertically(tween(420)) { 40 }) { Column(Modifier.padding(bottom = 26.dp)) {
                        BeatView(app, b, answered[i] == true) { ok -> if (answered[i] != true) { answered[i] = true; me.answered(b.skill, b.id, ok, if (b.t == "task") 1.6 else 1.0) } } } } }
                if (shown < l.beats.size) Plate(if (open) "Go on" else "Answer to go on", Modifier.fillMaxWidth(), on = open) { val from = scroll.maxValue; shown = stop(l, shown); me.place[l.id] = shown; me.save(); scope.launch { kotlinx.coroutines.delay(80); scroll.animateScrollTo(minOf(scroll.maxValue, from + 480), tween(600)) } }
                else { if (l.skills.isNotEmpty() && was.not()) { BasicText("What stays with you", style = label()); l.skills.forEach { s -> Swell(app.course.skills[s] ?: s, me.strength(s).toFloat()) }; Spacer(Modifier.height(18.dp)) }
                    Plate(if (was) "Back to the leaf" else "Finish lesson", Modifier.fillMaxWidth(), on = open || was) { if (!was) me.finish(l); app.home() } }
                Spacer(Modifier.height(60.dp))
            }
        }
    }
}
private fun androidx.compose.ui.graphics.drawscope.DrawScope.clipRectTo(h: Float, f: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) = with(drawContext) { canvas.save(); canvas.clipRect(0f, 0f, size.width, h); f(); canvas.restore() }

/** A word that takes up as much room as you have mastery of it. */
@Composable fun Swell(text: String, m: Float, size: TextUnit = 26.sp, modifier: Modifier = Modifier) { val a by animateFloatAsState(m, tween(900, easing = FastOutSlowInEasing), label = "swell")
    BasicText(text, modifier.padding(vertical = 2.dp).semantics { stateDescription = "${(m * 100).toInt()} percent" }, androidx.compose.ui.text.TextStyle(fontFamily = Type.word(a), fontSize = size, color = side.ink)) }

@Composable fun BeatView(app: Uredo, b: Beat, done: Boolean, inRecall: Boolean = false, answer: (Boolean) -> Unit) {
    when (b.t) {
        "say" -> Say(b.text)
        "code" -> RunBlock(app, b.code)
        "lens" -> Column { if (b.ask.isNotEmpty()) { Prose(b.ask); Spacer(Modifier.height(10.dp)) }; LensView(remember(b.id) { app.course.trace(b) }, b.notes) }
        "predict" -> Predict(b, done, answer)
        "verdict" -> Verdict(app, b, done, answer)
        "fill" -> Fill(b, done, answer)
        "order" -> Order(app, b, done, answer)
        "task" -> TaskCard(app, b)
        "scene" -> Scene(b.name, b.text)
    }
}

@Composable fun Say(text: String) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    text.split("\n\n").forEach { p -> when {
        p.startsWith("# ") -> BasicText(p.drop(2), Modifier.padding(top = 6.dp).semantics { heading() }, head(24.sp))
        p.startsWith("- ") -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { p.lines().forEach { Row { val c = side; Canvas(Modifier.padding(top = 9.dp, end = 11.dp).size(8.dp)) { drawCircle(c.spore) }; Prose(it.removePrefix("- ")) } } }
        p.startsWith("```") -> CodeBlock(p.removePrefix("```").removeSuffix("```").trim('\n'))
        else -> Prose(p.replace("\n", " "))
    } }
}

/** [full] is what really gets compiled when [src] is only an excerpt; null means it can only be read or opened. */
@Composable fun RunBlock(app: Uredo, src: String, full: String? = src.takeIf { "fn main" in it }) {
    var out by remember(src) { mutableStateOf<Pair<Boolean, String>?>(null) }; var busy by remember(src) { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    CodeBlock(src, footer = { val c = side; Column {
        if (busy) Busy("rustc is compiling", Modifier.padding(horizontal = 16.dp)); out?.let { Output(it.second, !it.first) }
        Row { if (full != null) Tap("Run", color = c.spore, on = !busy) { busy = true; scope.launch { val r = app.runSnippet(full); out = r; busy = false } }; if (full != null || "fn main" in src) Tap("Open in Bench", color = c.quiet) { app.toBench(full ?: src) } } } })
}

@Composable private fun Choice(text: String, state: Int, on: Boolean, go: () -> Unit) { val c = side // 0 open, 1 right, 2 wrong, 3 unchosen
    val bg by animateColorAsState(when (state) { 1 -> c.good.copy(.28f); 2 -> c.excl.copy(.16f); else -> c.raised }, label = "bg")
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(5.dp)).background(bg).border(1.5.dp, when (state) { 1 -> c.good; 2 -> c.excl; else -> c.vein }, RoundedCornerShape(5.dp)).clickable(on, role = Role.Button, onClick = go).heightIn(min = 50.dp).padding(14.dp, 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Prose(text, body(16.sp, if (state == 3) c.quiet else c.ink), Modifier.weight(1f)); if (state == 1 || state == 2) BasicText(if (state == 1) "yes" else "no", style = label(if (state == 1) c.good else c.excl)) } }

@Composable private fun After(ok: Boolean, why: String) { val c = side
    Column(Modifier.padding(top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }) { BasicText(if (ok) "Right." else "Not quite.", style = head(22.sp, if (ok) c.good else c.sporeText)); Spacer(Modifier.height(4.dp)); Say(why) } }

@Composable private fun Predict(b: Beat, done: Boolean, answer: (Boolean) -> Unit) {
    val tried = remember(b.id) { mutableStateListOf<Int>() }; val order = remember(b.id) { b.options.indices.shuffled(kotlin.random.Random(b.id.hashCode() + System.currentTimeMillis() / 3_600_000)) }
    val right = b.options.indexOfFirst { it.ok }; val over = done || right in tried
    Column {
        if (b.code.isNotEmpty()) { CodeBlock(b.code); Spacer(Modifier.height(14.dp)) }
        Prose(b.ask, body(18.sp).copy(fontWeight = FontWeight.Bold))
        order.forEach { i -> Choice(b.options[i].text, when { over && i == right -> 1; i in tried -> 2; over -> 3; else -> 0 }, !over && i !in tried) { tried += i; if (i == right) answer(tried.size == 1) } 
            if (i in tried && i != right && b.options[i].why.isNotEmpty()) Prose(b.options[i].why, body(15.sp, side.quiet), Modifier.padding(14.dp, 6.dp, 8.dp, 2.dp)) }
        if (over) After(done && tried.isEmpty() || tried.size == 1, b.why)
    }
}

@Composable private fun Verdict(app: Uredo, b: Beat, done: Boolean, answer: (Boolean) -> Unit) {
    var said by remember(b.id) { mutableStateOf<Boolean?>(null) }; val truth = b.err.isEmpty(); val over = done || said != null
    Column {
        CodeBlock(b.code, numbers = true); Spacer(Modifier.height(14.dp)); Prose(b.ask.ifEmpty { "You are the compiler. Do you accept this?" }, body(18.sp).copy(fontWeight = FontWeight.Bold)); Spacer(Modifier.height(10.dp))
        if (!over) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf(true to "Accept", false to "Reject").forEach { (v, t) -> Plate(t, Modifier.weight(1f), loud = false) { said = v; answer(v == truth) } } }
        else { After(said == null || said == truth, (if (truth) "It compiles. " else "rustc rejects it. ") + b.why)
            val d = remember(b.id) { b.j.optJSONObject("diag")?.let(Diagnostics::one) }
            if (d != null) { Spacer(Modifier.height(16.dp)); Teacher(d, b.code, app.course, { app.engine.explain(it) }) } }
    }
}

@Composable private fun Fill(b: Beat, done: Boolean, answer: (Boolean) -> Unit) {
    val c = side; val want = remember(b.id) { Regex("⟦(.*?)⟧").findAll(b.code).map { it.groupValues[1] }.toList() }
    val put = remember(b.id) { mutableStateListOf<String?>().apply { addAll(if (done) want else List(want.size) { null }) } }
    val chips = remember(b.id) { (want + b.chips).distinct().shuffled(kotlin.random.Random(b.id.hashCode())) }
    var misses by remember(b.id) { mutableIntStateOf(0) }; var wrong by remember(b.id) { mutableStateOf(false) }; var over by remember(b.id) { mutableStateOf(done) }
    Column {
        if (b.ask.isNotEmpty()) { Prose(b.ask, body(18.sp).copy(fontWeight = FontWeight.Bold)); Spacer(Modifier.height(12.dp)) }
        Underside { val u = side; Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(u.ground).horizontalScroll(rememberScrollState()).padding(16.dp, 12.dp)) {
            var k = 0
            b.code.lines().forEach { line -> Row(verticalAlignment = Alignment.CenterVertically) { var at = 0
                Regex("⟦(.*?)⟧").findAll(line).forEach { m -> if (m.range.first > at) BasicText(Paint.whole(line.substring(at, m.range.first), u), style = code(14.sp), softWrap = false); val i = k++
                    val v = put[i]; val bad = wrong && v != want[i]
                    Box(Modifier.padding(horizontal = 2.dp, vertical = 2.dp).widthIn(min = 44.dp).heightIn(min = 26.dp).clip(RoundedCornerShape(3.dp)).background(if (bad) u.excl.copy(.3f) else u.raised).border(1.5.dp, if (v == null) u.spore else if (bad) u.excl else u.vein, RoundedCornerShape(3.dp)).clickable(!over && v != null, "Clear blank") { put[i] = null; wrong = false }.padding(6.dp, 2.dp), Alignment.Center) { BasicText(v ?: " ", style = code(14.sp, u.spore)) }
                    at = m.range.last + 1 }
                BasicText(if (at < line.length) Paint.whole(line.substring(at), u) else androidx.compose.ui.text.AnnotatedString(" "), style = code(14.sp), softWrap = false) } }
        } }
        if (!over) { FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { chips.forEach { t ->
                Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(5.dp)).background(c.raised).border(1.5.dp, c.vein, RoundedCornerShape(5.dp)).clickable(role = Role.Button) { val i = put.indexOfFirst { it == null }; if (i >= 0) { put[i] = t; wrong = false } }.padding(13.dp, 9.dp), Alignment.Center) { BasicText(t, style = code(15.sp)) } } }
            Spacer(Modifier.height(12.dp)); Plate("Check", Modifier.fillMaxWidth(), on = put.none { it == null }, loud = false) { if (put.toList() == want) { over = true; answer(misses == 0) } else { misses++; wrong = true } }
            if (wrong) Prose("The marked blanks don't fit. Tap one to clear it.", body(15.sp, c.sporeText), Modifier.padding(top = 8.dp)) }
        else After(misses == 0, b.why)
    }
}

@Composable private fun Order(app: Uredo, b: Beat, done: Boolean, answer: (Boolean) -> Unit) {
    val c = side; val scope = rememberCoroutineScope(); val all = remember(b.id) { (b.lines + b.decoys).shuffled(kotlin.random.Random(b.id.hashCode())) }
    val put = remember(b.id) { mutableStateListOf<Int>().apply { if (done) addAll(b.lines.map { all.indexOf(it) }) } }
    var over by remember(b.id) { mutableStateOf(done) }; var misses by remember(b.id) { mutableIntStateOf(0) }; var say by remember(b.id) { mutableStateOf<String?>(null) }; var busy by remember(b.id) { mutableStateOf(false) }
    Column {
        Prose(b.ask, body(18.sp).copy(fontWeight = FontWeight.Bold)); Spacer(Modifier.height(12.dp))
        Underside { val u = side; Column(Modifier.fillMaxWidth().animateContentSize().clip(RoundedCornerShape(6.dp)).background(u.ground).heightIn(min = 72.dp).padding(vertical = 8.dp)) {
            if (put.isEmpty()) BasicText("Tap lines below to build the program here.", Modifier.padding(16.dp, 14.dp), label())
            var depth = 0
            put.forEachIndexed { k, i -> val t = all[i].trim(); if (t.startsWith("}")) depth = maxOf(0, depth - 1); val d = depth; if (t.endsWith("{")) depth++
                Box(Modifier.fillMaxWidth().clickable(!over, "Take this line out") { put.removeAt(k); say = null }.heightIn(min = 36.dp).horizontalScroll(rememberScrollState()).padding(start = (16 + d * 18).dp, end = 12.dp), Alignment.CenterStart) { BasicText(Paint.whole(t, u), style = code(14.sp), softWrap = false) } }
        } }
        if (!over) {
            all.indices.filter { it !in put }.forEach { i -> Box(Modifier.fillMaxWidth().padding(top = 7.dp).clip(RoundedCornerShape(5.dp)).background(c.raised).border(1.5.dp, c.vein, RoundedCornerShape(5.dp)).clickable(role = Role.Button) { put += i; say = null }.heightIn(min = 44.dp).horizontalScroll(rememberScrollState()).padding(12.dp, 9.dp), Alignment.CenterStart) { BasicText(Paint.whole(all[i].trim(), c), style = code(14.sp), softWrap = false) } }
            if (busy) Busy("Trying your order")
            Spacer(Modifier.height(12.dp)); Plate("Check", Modifier.fillMaxWidth(), on = put.isNotEmpty() && !busy, loud = false) {
                val mine = put.map { all[it] }; if (mine.map { it.trim() } == b.lines.map { it.trim() }) { over = true; answer(misses == 0) }
                else { busy = true; scope.launch { val (ok, o) = app.runSnippet(mine.joinToString("\n")); busy = false
                    // any order that compiles and behaves the same is right
                    if (ok && b.out.isNotEmpty() && o.trim() == b.out.trim() && mine.none { it in b.decoys }) { over = true; answer(misses == 0) } else { misses++; say = if (!ok) "That doesn't compile: ${o.lines().first().take(140)}" else "It compiles, but it isn't doing what was asked yet." } } } }
            say?.let { Prose(it, body(15.sp, c.sporeText), Modifier.padding(top = 8.dp)) }
        } else After(misses == 0, b.why)
    }
}

@Composable fun TaskCard(app: Uredo, b: Beat) { val c = side; val ok = app.learner.passed[b.id] == true
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(c.raised).padding(18.dp)) {
        BasicText(b.j.optString("title").ifEmpty { "Your turn" }, style = head(23.sp)); Spacer(Modifier.height(8.dp)); Say(b.ask); Spacer(Modifier.height(16.dp))
        Plate(if (ok) "Passed. Open again" else "Write it", Modifier.fillMaxWidth(), loud = !ok) { app.go(Screen.Task(b.id)) } } }

/** The workshop: one exercise, a real editor, the real compiler. */
@Composable fun TaskScreen(app: Uredo, b: Beat) {
    val c = side; val me = app.learner; val scope = rememberCoroutineScope(); val buf = remember(b.id) { Buffer(me.drafts[b.id] ?: b.code) }
    var built by remember(b.id) { mutableStateOf<Built?>(null) }; var checks by remember(b.id) { mutableStateOf<List<Check>>(emptyList()) }; var note by remember(b.id) { mutableStateOf("") }
    var busy by remember(b.id) { mutableStateOf(false) }; var hints by remember(b.id) { mutableIntStateOf(0) }; var tries by remember(b.id) { mutableIntStateOf(0) }; var brief by remember(b.id) { mutableStateOf(true) }; var ours by remember(b.id) { mutableStateOf(false) }; var lens by remember(b.id) { mutableStateOf<Trace?>(null) }
    var typing by remember { mutableStateOf(false) }; val passed = me.passed[b.id] == true; val dir = remember { java.io.File(app.engine.work, "task") }
    LaunchedEffect(buf.version) { if (buf.version > 0) { kotlinx.coroutines.delay(500); me.drafts[b.id] = buf.text; me.save(); if (me.live) { kotlinx.coroutines.delay(500); val r = app.engine.build(buf.text, java.io.File(dir, "live"), "live", checkOnly = true); buf.diags = r.diags.filter { it.isError || it.code !in quietLints } } } }
    BackHandler { if (lens != null) lens = null else { me.drafts[b.id] = buf.text; me.save(); app.back() } }
    fun check() { busy = true; note = ""; lens = null; tries++; scope.launch {
        if (b.tests.isNotEmpty()) { val (r, l) = app.engine.checks(buf.text, b.tests, dir); built = r; checks = l; r.errors.firstOrNull()?.code?.let(me::met); if (r.raw.isNotEmpty()) note = r.raw.take(600) }
        else { val r = app.engine.build(buf.text, dir); built = r; r.errors.firstOrNull()?.code?.let(me::met); checks = if (r.binary == null) emptyList() else { val x = app.engine.exec(app.engine.runCommand(r.binary), dir, stdin = b.j.optString("stdin"), seconds = 10); note = x.out + x.err.let { if (it.isBlank()) "" else "\n$it" }
            listOf(Check("prints exactly what was asked", x.out.trim() == b.out.trim(), if (x.timedOut) "It was still running after 10 seconds." else "Wanted:\n${b.out.trim()}\n\nGot:\n${x.out.trim()}")) } }
        buf.diags = built!!.diags; if (checks.isNotEmpty() && checks.all { it.ok }) { if (!passed) { me.pass(b.id); me.answered(b.skill, b.id, hints < 2, 1.6) } }
        busy = false; brief = false } }
    Column(Modifier.fillMaxSize().background(c.ground).statusBarsPadding().imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) { Arrow(true, true, "Back to the lesson") { me.drafts[b.id] = buf.text; me.save(); app.back() }
            BasicText(b.j.optString("title").ifEmpty { "Your turn" }, Modifier.weight(1f), head(21.sp)); Tap(if (brief) "Hide brief" else "Brief") { brief = !brief } }
        AnimatedVisibility(brief && !typing) { Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(18.dp, 0.dp, 18.dp, 14.dp)) { Say(b.ask) } }
        Editor(buf, Modifier.weight(1f).fillMaxWidth(), me.size) { typing = it }
        val r = built
        if (!typing || busy) AnimatedVisibility(r != null || busy || hints > 0 || lens != null) { Column(Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(18.dp, 6.dp, 18.dp, 10.dp)) {
            if (busy) Busy("rustc is checking your work")
            else if (lens != null) LensView(lens!!)
            else { if (checks.isNotEmpty()) { val good = checks.all { it.ok }
                    BasicText(if (good) "It holds." else "${checks.count { it.ok }} of ${checks.size} hold", style = head(26.sp, if (good) c.good else c.sporeText)); Spacer(Modifier.height(6.dp))
                    checks.forEach { k -> Row(Modifier.padding(top = 5.dp)) { Canvas(Modifier.padding(top = 7.dp, end = 10.dp).size(10.dp)) { if (k.ok) drawCircle(c.good) else drawCircle(c.sporeText, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) }; Column { BasicText(k.name, style = body(15.5.sp)); if (!k.ok && k.why.isNotEmpty()) BasicText(k.why, Modifier.padding(top = 2.dp), code(12.5.sp, c.quiet)) } } }
                    if (good) { if (b.why.isNotEmpty()) { Spacer(Modifier.height(10.dp)); Say(b.why) }; r?.diags?.filter { !it.isError && it.code !in quietLints }?.takeIf { it.isNotEmpty() }?.let { Prose("It works, and rustc still has a remark about style.", body(15.sp, c.quiet), Modifier.padding(top = 8.dp)) } } }
                r?.errors?.firstOrNull()?.let { d -> Teacher(d, buf.text, app.course, { app.engine.explain(it) }, onLine = { buf.line(it) }, onLesson = { app.go(Screen.Lesson(it.id)) }); if (r.errors.size > 1) Prose("${r.errors.size - 1} more after this one. Fix the first and check again; the rest are often its echoes.", body(14.sp, c.quiet)) }
                if (r != null && r.ok && b.tests.isEmpty() && note.isNotBlank()) Output(note, modifier = Modifier.padding(top = 10.dp)); if (r != null && !r.ok && r.errors.isEmpty()) Output(note.ifEmpty { r.raw }, true)
                b.hints.take(hints).forEachIndexed { i, h -> Prose("**Hint ${i + 1}.** $h", body(15.5.sp), Modifier.padding(top = 10.dp)) }
                if (ours) { Spacer(Modifier.height(12.dp)); BasicText("One good way", style = label()); CodeBlock(b.solution) } } } }
        if (typing) KeyStrip(buf)
        Row(Modifier.fillMaxWidth().then(if (typing) Modifier else Modifier.navigationBarsPadding()).padding(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Plate(if (passed && checks.isNotEmpty() && checks.all { it.ok }) "Back to the lesson" else "Check", Modifier.weight(1f), on = !busy) { if (passed && checks.isNotEmpty() && checks.all { it.ok }) app.back() else { app.hideKeys(); check() } }
            if (!typing) { if (hints < b.hints.size) Tap("Hint") { hints++ } else if (passed || tries >= 3 || hints >= b.hints.size && hints > 0) Tap(if (ours) "Hide ours" else "Ours") { ours = !ours }
                if ("fn main" in buf.text) Tap("Lens", on = !busy) { busy = true; scope.launch { app.engine.lens(buf.text).onSuccess { lens = it }.onFailure { app.toast(it.message ?: "") }; busy = false } }
                else Tap("Reset") { buf.put(androidx.compose.ui.text.input.TextFieldValue(b.code)) } }
        }
    }
}
val quietLints = setOf("dead_code", "unused_variables", "unused_imports", "unused_mut", "unused_must_use")
