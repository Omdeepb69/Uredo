package dev.uredo

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** What holds, what is slipping, what it all adds up to. */
@Composable fun RecallScreen(app: Uredo) { val c = side; val me = app.learner; me.now; val co = app.course; val due = remember(me.now) { me.due(co, 30) }; val weak = me.weak(co); val solid = me.solid(co); val rest = me.skills.keys.filter { it in co.skills && it !in weak && it !in solid }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(22.dp, 20.dp, 22.dp, 40.dp)) {
        item { BasicText("Recall", Modifier.semantics { heading() }, androidx.compose.ui.text.TextStyle(fontFamily = Type.word(.9f), fontSize = 50.sp, color = c.ink)); Spacer(Modifier.height(8.dp)) }
        if (me.skills.isEmpty()) item { Prose("Nothing to recall yet. Once you finish a lesson, its ideas appear here. Each word grows as the idea takes hold and thins as you forget it. You practise an idea when it is about to slip, which is when practice does the most.") }
        else { item { Prose(if (due.isEmpty()) "Nothing needs you today. Learn something new, or build." else "${due.map { it.skill }.distinct().size} ideas are close to slipping. About ${maxOf(1, due.size.coerceAtMost(10) / 2)} minutes."); Spacer(Modifier.height(14.dp))
                if (due.isNotEmpty()) Plate("Bring them back", Modifier.fillMaxWidth()) { app.go(Screen.Drill) } else if (me.done.isNotEmpty()) Plate("Practise anyway", Modifier.fillMaxWidth(), loud = false) { app.go(Screen.Drill) } }
            fun part(t: String, l: List<String>) { if (l.isNotEmpty()) { item { BasicText(t, Modifier.padding(top = 30.dp, bottom = 4.dp), label()) }; items(l, key = { it }) { s -> val h = co.home[s]; Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).clickable(h != null, role = Role.Button, onClickLabel = "Open its lesson") { app.go(Screen.Lesson(h!!.id)) }.heightIn(min = 48.dp).padding(vertical = 5.dp)) { Swell(co.skills[s]!!, me.strength(s).toFloat(), 25.sp) } } } }
            part("Slipping. Tap one to read it again", weak); part("Taking hold", rest); part("Yours", solid) }
        val trouble = me.errors.entries.filter { it.value >= 2 && it.key in co.errors }.sortedByDescending { it.value }.take(5)
        if (trouble.isNotEmpty()) { item { BasicText("Errors you keep meeting", Modifier.padding(top = 30.dp, bottom = 4.dp), label()) }; items(trouble, key = { it.key }) { (k, n) -> val e = co.errors[k]!!; Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { co.home[e.skill]?.let { app.go(Screen.Lesson(it.id)) } }.padding(vertical = 8.dp)) { Prose("**${e.title}**"); BasicText("$k, $n times", style = label()) } } }
        val able = co.chapters.filter { ch -> ch.lessons.all { it.id in me.done } }.map { it.able to me.mastery(it) } + co.builds.filter { b -> b.stages.all { me.passed[it.id] == true } }.map { it.able to 1f }
        if (able.any { it.first.isNotEmpty() }) { item { BasicText("You can now", Modifier.padding(top = 30.dp, bottom = 4.dp), label()) }; items(able.filter { it.first.isNotEmpty() }) { (t, m) -> Prose(t.replaceFirstChar(Char::uppercase) + if (m < .4f) " *(getting rusty, the wrong way)*" else "", body(18.sp), Modifier.padding(vertical = 5.dp)) } }
        item { Settings(app) }
    } }
@Composable private fun Settings(app: Uredo) { val c = side; val me = app.learner; Column(Modifier.padding(top = 40.dp)) { BasicText("The app", style = label())
    @Composable fun Pick(name: String, opts: List<Pair<String, Boolean>>, set: (Int) -> Unit) { Prose(name, modifier = Modifier.padding(top = 12.dp)); Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { opts.forEachIndexed { i, (t, on) -> Box(Modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(5.dp)).background(if (on) c.ink else c.raised).choose(on) { set(i); me.save() }.padding(15.dp, 11.dp), Alignment.Center) { BasicText(t, style = body(15.sp, if (on) c.ground else c.ink)) } } } }
    Pick("Light", listOf("Follow phone" to (me.night == 0), "Upper side" to (me.night == 1), "Underside" to (me.night == 2))) { me.night = it }
    val s = listOf(.85f, 1f, 1.2f, 1.4f); Pick("Code size", listOf("S", "M", "L", "XL").mapIndexed { i, t -> t to (me.size == s[i]) }) { me.size = s[it] }
    Pick("Check code while typing", listOf("On" to me.live, "Off, saves battery" to !me.live)) { me.live = it == 0 }
    Spacer(Modifier.height(18.dp)); Prose("rustc 1.100.1, cargo, clippy and rustfmt run on this device. Nothing you write leaves it. The compiler is built by the Termux project from the Rust sources.", label())
    Prose("Your work", modifier = Modifier.padding(top = 26.dp)); FlowRow { SaveTap(app, "Save a copy", { "uredo-backup.zip" }) { listOf("learner.json" to app.learner.path, "bench" to app.bench.dir) }; RestoreTap(app) }
    Tap("What this app is made of", color = c.quiet) { app.go(Screen.Notices) } } }
private fun Modifier.choose(on: Boolean, f: () -> Unit) = this.clickable(role = Role.RadioButton, onClick = f).semantics { selected = on }

@Composable fun DrillScreen(app: Uredo) { val c = side; val items = remember { app.learner.due(app.course, 10).ifEmpty { app.learner.due(app.course, 8, true) } }; var i by remember { mutableIntStateOf(0) }; var done by remember { mutableStateOf(false) }; var right by remember { mutableIntStateOf(0) }; val missed = remember { mutableStateListOf<String>() }; val sc = rememberScrollState(); LaunchedEffect(i) { sc.scrollTo(0) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) { Arrow(true, true, "Leave") { app.back() }; BasicText(if (i < items.size) "${i + 1} of ${items.size}" else "", style = label()) }
        Column(Modifier.weight(1f).verticalScroll(sc).padding(22.dp, 6.dp).widthIn(max = 640.dp)) { val b = items.getOrNull(i)
            if (b != null) key(b.id) { BeatView(app, b, false, true) { ok -> done = true; if (ok) right++ else missed += b.skill; app.learner.answered(b.skill, b.id, ok) }; if (done) { Spacer(Modifier.height(20.dp)); Plate("Next", Modifier.fillMaxWidth()) { done = false; i++ } } }
            else { BasicText(if (items.isEmpty()) "Nothing here yet" else "$right of ${items.size}", style = head(44.sp)); Spacer(Modifier.height(10.dp)); Prose(if (items.isEmpty()) "Finish a lesson first." else if (missed.isEmpty()) "All of it came back. These ideas can now wait longer before you see them again." else "What you missed will come back sooner. Reading it once more now helps:"); missed.distinct().forEach { s -> app.course.home[s]?.let { l -> Tap(l.title) { app.swap(Screen.Lesson(l.id)) } } }; Spacer(Modifier.height(18.dp)); Plate("Done", Modifier.fillMaxWidth()) { app.home() } }
            Spacer(Modifier.height(40.dp)) } } }

@Composable fun AtlasScreen(app: Uredo) { val c = side; var q by remember { mutableStateOf("") }; var open by remember { mutableStateOf<String?>(null) }; val co = app.course
    val w = q.trim().lowercase(); fun hit(vararg s: String) = w.split(' ').all { p -> s.any { it.lowercase().contains(p) } }
    val pages = remember(w) { co.pages.filter { w.isEmpty() || hit(it.title, it.tags, it.text, it.code) } }; val errs = remember(w) { if (w.isEmpty()) emptyList() else co.errors.values.filter { hit(it.code, it.title, it.saw) } }; val ls = remember(w) { if (w.isEmpty()) emptyList() else co.lessons.filter { hit(it.title, it.goal) } }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().imePadding(), contentPadding = PaddingValues(22.dp, 20.dp, 22.dp, 40.dp)) {
        item { BasicText("Atlas", Modifier.semantics { heading() }, androidx.compose.ui.text.TextStyle(fontFamily = Type.word(.9f), fontSize = 50.sp, color = c.ink)); Spacer(Modifier.height(10.dp))
            BasicTextField(q, { q = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Search the atlas" }, textStyle = body(18.sp), cursorBrush = SolidColor(c.spore), singleLine = true, decorationBox = { f -> Box(Modifier.background(c.raised, RoundedCornerShape(5.dp)).border(1.5.dp, c.vein, RoundedCornerShape(5.dp)).padding(15.dp, 13.dp)) { if (q.isEmpty()) BasicText("A method, a word, an error code", style = body(18.sp, c.quiet)); f() } }) }
        if (pages.isEmpty() && errs.isEmpty() && ls.isEmpty()) item { Prose("Nothing for \"$q\". In the Bench terminal, `rustc --explain E0382` works for every error code.", modifier = Modifier.padding(top = 20.dp)) }
        items(ls, key = { "l${it.id}" }) { l -> Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { app.go(Screen.Lesson(l.id)) }.padding(vertical = 10.dp)) { Prose("**${l.title}**"); BasicText("Lesson in ${co.chapters[l.chapter].word}", style = label()) } }
        items(errs, key = { it.code }) { e -> Entry("${e.code}  ${e.title}", open == e.code, { open = if (open == e.code) null else e.code }) { Prose(e.saw); Spacer(Modifier.height(8.dp)); Prose(e.rule); Spacer(Modifier.height(8.dp)); e.ways.forEach { Prose("•  $it") } } }
        pages.groupBy { it.group }.forEach { (g, l) -> item(key = "g$g") { BasicText(g, Modifier.padding(top = 26.dp, bottom = 2.dp).semantics { heading() }, head(24.sp)) }; items(l, key = { "p$g${it.title}" }) { p -> Entry(p.title, open == g + p.title, { open = if (open == g + p.title) null else g + p.title }) { Say(p.text); if (p.code.isNotEmpty()) { Spacer(Modifier.height(10.dp)); RunBlock(app, p.code, p.program) } } } }
    } }
@Composable private fun Entry(t: String, open: Boolean, go: () -> Unit, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth()) { Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Open", onClick = go).heightIn(min = 48.dp).padding(vertical = 11.dp), Alignment.CenterStart) { Prose(t, body(17.sp).copy(fontWeight = if (open) FontWeight.Bold else FontWeight.Normal)) }; if (open) Column(Modifier.padding(bottom = 18.dp)) { content() } }

/** A project: decide first, then build in stages, then compare. */
@Composable fun BuildScreen(app: Uredo, b: Build) { val c = side; val me = app.learner; var seen by remember { mutableIntStateOf(if (b.stages.any { me.passed[it.id] == true }) b.think.size else 0) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) { Row(verticalAlignment = Alignment.CenterVertically) { Arrow(true, true, "Back") { app.back() }; BasicText("Build", style = label()) }
        Column(Modifier.widthIn(max = 680.dp).padding(22.dp, 4.dp)) { BasicText(b.title, Modifier.semantics { heading() }, head(42.sp)); Spacer(Modifier.height(12.dp)); Say(b.brief); Spacer(Modifier.height(24.dp))
            BasicText("Before you type", style = head(24.sp)); Spacer(Modifier.height(6.dp)); Prose("Answer each of these to yourself, on paper if you can. There is more than one good answer.", body(15.5.sp, c.quiet))
            b.think.take(seen + 1).forEachIndexed { i, q -> Row(Modifier.padding(top = 12.dp)) { Canvas(Modifier.padding(top = 5.dp, end = 12.dp).size(14.dp)) { pustule(center, 5.dp.toPx(), 0f, c.spore, i, i == seen && seen < b.think.size) }; Prose(q) } }
            if (seen < b.think.size) Tap(if (seen == b.think.size - 1) "I have a design" else "I've thought about it") { seen++ }
            Spacer(Modifier.height(24.dp)); b.stages.forEachIndexed { i, s -> val ok = me.passed[s.id] == true; val open = seen >= b.think.size && (i == 0 || me.passed[b.stages[i - 1].id] == true)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(6.dp)).background(if (open && !ok) c.raised else Color.Transparent).border(1.5.dp, c.vein, RoundedCornerShape(6.dp)).clickable(open || ok, role = Role.Button) { if (i > 0 && me.drafts[s.id] == null) carry(app, b, i); app.go(Screen.Task(s.id)) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(28.dp)) { pustule(center, 9.dp.toPx(), if (ok) .7f else 0f, if (open || ok) c.spore else c.vein, s.id.hashCode(), !ok) }; Column(Modifier.padding(start = 14.dp)) { Prose("**${s.j.optString("title")}**", body(17.sp, if (open || ok) c.ink else c.quiet)); BasicText(if (ok) "Stands" else if (open) "Ready" else if (seen < b.think.size) "Think first" else "After the stage above", style = label()) } } }
            if (b.stages.all { me.passed[it.id] == true }) { Spacer(Modifier.height(26.dp)); BasicText("Looking back", style = head(24.sp)); Spacer(Modifier.height(8.dp)); Say(b.review); Spacer(Modifier.height(12.dp)); Plate("Take it further in the Bench", Modifier.fillMaxWidth(), loud = false) { app.bench.adopt(b.id, me.drafts[b.stages.last().id] ?: b.stages.last().solution, b.stages.last().tests); app.go(Screen.Bench) } }
            Spacer(Modifier.height(50.dp)) } } }
/** Later stages continue from the learner's own code; a stage only says what to add. */
private fun carry(app: Uredo, b: Build, i: Int) { val prev = app.learner.drafts[b.stages[i - 1].id] ?: return; val add = b.stages[i].j.optString("add"); app.learner.drafts[b.stages[i].id] = if (add.isEmpty()) prev else prev.trimEnd() + "\n\n" + add }
