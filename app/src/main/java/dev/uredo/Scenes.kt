package dev.uredo

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlin.math.*

/** Things to push around with a finger until the rule is obvious. */
@Composable fun Scene(name: String, intro: String) = Column {
    if (intro.isNotEmpty()) { Prose(intro); Spacer(Modifier.height(12.dp)) }
    Underside { Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(side.ground).padding(16.dp)) {
        when (name) { "handoff" -> Handoff(); "borrows" -> Borrows(); "outlive" -> Outlive(); "race" -> Race(); "deadlock" -> Deadlock(); "poll" -> Poll(); "grow" -> Grow(); "pull" -> Pull(); "padding" -> Padding(); "dispatch" -> Dispatch(); "bits" -> Bits(); "utf8" -> Utf8() } } }
}
@Composable private fun Verdict(ok: Boolean, text: String) { val c = side; Row(Modifier.fillMaxWidth().padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
    Canvas(Modifier.padding(top = 6.dp, end = 10.dp).size(11.dp)) { if (ok) drawCircle(c.good) else { drawCircle(c.excl, style = Stroke(2.5.dp.toPx())) } }; Prose(text, body(15.5.sp)) } }
@Composable private fun Btns(vararg b: Triple<String, Boolean, () -> Unit>) = FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { b.forEach { (t, on, f) -> val c = side
    Box(Modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(5.dp)).background(if (on) c.raised else c.ground).border(1.5.dp, if (on) c.spore else c.vein, RoundedCornerShape(5.dp)).clickable(on, role = Role.Button, onClick = f).padding(14.dp, 11.dp), Alignment.Center) { BasicText(t, style = code(14.sp, if (on) c.ink else c.quiet)) } } }

// One String, four places it could live. Drag it.
@Composable private fun Handoff() {
    val c = side; val places = listOf("a", "b", "eat(s)", "the end"); var at by remember { mutableIntStateOf(0) }; val log = remember { mutableStateListOf("let a = String::from(\"spore\");") }
    var said by remember { mutableStateOf(true to "`a` owns the String. Drag it somewhere else.") }; var drag by remember { mutableStateOf(Offset.Zero) }; var w by remember { mutableIntStateOf(1) }
    val x by animateFloatAsState(at.toFloat(), spring(.7f, 300f), label = "x"); val dead = at == 3
    fun go(to: Int) { if (to == at) return
        when { dead -> said = false to "It has been dropped. There is no value left to move."
            to == 0 -> said = false to "`a` was declared without `mut`, so nothing can be moved back into it. Start over to try another route."
            to == 1 -> { log += "let b = a;"; at = 1; said = true to "Moved. `b` is the owner now. `a` still exists as a name, but using it is an error: *borrow of moved value*." }
            to == 2 -> { log += "eat(${places[at]});"; at = 3; said = true to "The parameter `s` became the owner, `eat` finished, and `s` went out of scope. The String was freed there, inside `eat`. The caller cannot use it again." }
            to == 3 -> { log += "}  // ${places[at]} goes out of scope"; at = 3; said = true to "The owner reached the end of its scope, so the text was freed. You never wrote a line to do it." } } }
    Column {
        Box(Modifier.fillMaxWidth().height(118.dp).onSizeChanged { w = it.width }) {
            Row(Modifier.fillMaxSize()) { places.forEachIndexed { i, p -> Column(Modifier.weight(1f).fillMaxHeight().padding(3.dp).drawBehind { drawRoundRect(if (i == at) c.spore else c.vein, style = Stroke(2.dp.toPx(), pathEffect = if (i == 3) PathEffect.dashPathEffect(floatArrayOf(9f, 9f)) else null), cornerRadius = CornerRadius(5.dp.toPx())) }.clickable(role = Role.Button, onClickLabel = "Move the String to $p") { go(i) }.padding(6.dp), Arrangement.Bottom) { BasicText(p, style = code(12.5.sp, if (i == at) c.spore else c.quiet), maxLines = 1) } } }
            val cell = w / 4f
            Box(Modifier.offset { IntOffset((x * cell + cell * .14f + drag.x).roundToInt(), (16.dp.toPx() + drag.y).roundToInt()) }.size(with(LocalDensity.current) { (cell * .72f).toDp() }, 48.dp).alpha(if (dead) .3f else 1f).clip(CircleShape).background(c.spore)
                .pointerInput(at) { detectDragGestures(onDragEnd = { val t = ((x * cell + cell / 2 + drag.x) / cell).toInt().coerceIn(0, 3); drag = Offset.Zero; go(t) }, onDragCancel = { drag = Offset.Zero }) { ch, d -> ch.consume(); drag += d } }, Alignment.Center) { BasicText(if (dead) "freed" else "spore", style = code(13.sp, c.onSpore)) }
        }
        log.forEach { BasicText(Paint.whole(it, c), Modifier.padding(top = 5.dp), code(13.5.sp)) }
        Verdict(said.first, said.second); Btns(Triple("println!(\"{a}\")", true) { said = if (at == 0) true to "Fine. `a` owns it, and printing only looks." else false to "**Rejected.** `a` gave the String away. rustc knows this without running anything." }, Triple("Start over", log.size > 1) { at = 0; log.clear(); log += "let a = String::from(\"spore\");"; said = true to "`a` owns the String." })
    }
}

// Two borrows of the same value, each alive from creation to last use. Stretch them.
@Composable private fun Borrows() {
    val c = side; var m1 by remember { mutableStateOf(false) }; var m2 by remember { mutableStateOf(true) }; var e1 by remember { mutableIntStateOf(3) }; var e2 by remember { mutableIntStateOf(5) }
    val overlap = e1 > 2; val ok = !overlap || (!m1 && !m2)
    val src = (1..6).map { l -> when { l == 1 -> "let r1 = &${if (m1) "mut " else ""}v;"; l == 2 -> "let r2 = &${if (m2) "mut " else ""}v;"; else -> listOfNotNull(if (l == e1) "use(r1);" else null, if (l == e2) "use(r2);" else null).joinToString(" ").ifEmpty { "// …" } } }.toMutableList().also { if (e1 == 2) it[1] = "use(r1); " + it[1] }
    var h by remember { mutableIntStateOf(1) }
    Row(Modifier.height(222.dp)) {
        Column(Modifier.weight(1f)) { BasicText(Paint.whole("let mut v = vec![1, 2];", c), Modifier.height(30.dp), code(13.sp), softWrap = false); src.forEach { BasicText(Paint.whole(it, c), Modifier.height(32.dp), code(13.sp), softWrap = false) } }
        listOf(Triple(m1, 1, e1), Triple(m2, 2, e2)).forEachIndexed { k, (m, s, e) -> val col = if (m) c.excl else c.shared; val end by animateFloatAsState(e.toFloat(), spring(.8f, 500f), label = "e")
            Canvas(Modifier.width(54.dp).fillMaxHeight().padding(top = 30.dp).onSizeChanged { h = it.height }.semantics { contentDescription = "Last use of r${k + 1}, line $e"; setProgress { v -> val n = v.roundToInt(); if (k == 0) e1 = n.coerceIn(2, 6) else e2 = n.coerceIn(3, 6); true }; progressBarRangeInfo = ProgressBarRangeInfo(e.toFloat(), 2f..6f, 3) }
                .pointerInput(k) { detectVerticalDragGestures { ch, _ -> ch.consume(); val n = (ch.position.y / (h / 6f)).toInt() + 1; if (k == 0) e1 = n.coerceIn(2, 6) else e2 = n.coerceIn(3, 6) } }) {
                val u = size.height / 6; val x = size.width / 2; val a = (s - .5f) * u; val b = (end - .5f) * u
                if (!ok) drawRect(c.excl.copy(.18f), Offset(0f, 1.2f * u), Size(size.width, (max(1.6f, min(e1, e2) - .2f) - 1.2f) * u))
                drawLine(col, Offset(x, a), Offset(x, b), 6.dp.toPx(), StrokeCap.Round); drawCircle(col, 8.dp.toPx(), Offset(x, a)); drawCircle(c.ground, 9.dp.toPx(), Offset(x, b)); drawCircle(col, 9.dp.toPx(), Offset(x, b), style = Stroke(4.dp.toPx())) } }
    }
    BasicText("Drag the hollow ends: that is the last use of each borrow.", style = label())
    Verdict(ok, when { ok && !overlap -> "`r1` is finished before `r2` begins. A borrow ends at its **last use**, not at the closing brace, so any kinds may follow each other."; ok -> "Both only look. Any number of readers may overlap."; m1 && m2 -> "Two exclusive borrows overlap. Each was promised that nobody else could touch `v`. (E0499)"; else -> "A reader and a writer overlap. The reader was promised that `v` would not change under it. (E0502)" })
    Btns(Triple(if (m1) "r1: make shared" else "r1: make &mut", true) { m1 = !m1 }, Triple(if (m2) "r2: make shared" else "r2: make &mut", true) { m2 = !m2 })
}

// A reference and the thing it points to: one must outlive the other.
@Composable private fun Outlive() {
    val c = side; var dies by remember { mutableIntStateOf(3) }; var used by remember { mutableIntStateOf(5) }; var h by remember { mutableIntStateOf(1) }; val ok = used < dies
    val rows = (1..6).map { l -> when (l) { 1 -> "{"; 2 -> "  let x = 5; r = &x;"; else -> listOfNotNull(if (l == used) "println!(\"{r}\");" else null, if (l == dies) "}  // x dies" else null).joinToString(" ").ifEmpty { "" } } }
    Row(Modifier.height(222.dp)) {
        Column(Modifier.weight(1f)) { BasicText(Paint.whole("let r;", c), Modifier.height(30.dp), code(13.sp)); rows.forEach { BasicText(Paint.whole(it, c), Modifier.height(32.dp), code(13.sp), softWrap = false) } }
        listOf(Triple("x lives", 2, dies) to c.spore, Triple("r is needed", 2, used) to c.shared).forEachIndexed { k, (t, col) -> val end by animateFloatAsState(t.third.toFloat(), spring(.8f, 500f), label = "e")
            Canvas(Modifier.width(54.dp).fillMaxHeight().padding(top = 30.dp).onSizeChanged { h = it.height }.semantics { contentDescription = "${t.first} until line ${t.third}"; setProgress { v -> val n = v.roundToInt().coerceIn(3, 6); if (k == 0) dies = n else used = n; true }; progressBarRangeInfo = ProgressBarRangeInfo(t.third.toFloat(), 3f..6f, 2) }
                .pointerInput(k) { detectVerticalDragGestures { ch, _ -> ch.consume(); val n = ((ch.position.y / (h / 6f)).toInt() + 1).coerceIn(3, 6); if (k == 0) dies = n else used = n } }) {
                val u = size.height / 6; val x = size.width / 2; drawLine(col, Offset(x, (t.second - .5f) * u), Offset(x, (end - .5f) * u), 6.dp.toPx(), StrokeCap.Round)
                if (k == 1 && !ok) drawLine(c.excl, Offset(x, (dies - .5f) * u), Offset(x, (end - .5f) * u), 6.dp.toPx(), StrokeCap.Round); drawCircle(c.ground, 9.dp.toPx(), Offset(x, (end - .5f) * u)); drawCircle(if (k == 1 && !ok) c.excl else col, 9.dp.toPx(), Offset(x, (end - .5f) * u), style = Stroke(4.dp.toPx())) } }
    }
    BasicText("Orange: how long `x` lives. Teal: how long `r` is needed. Drag the ends.", style = label())
    Verdict(ok, if (ok) "Every use of `r` falls inside the life of `x`. That comparison is all a lifetime check is." else if (used == dies) "`r` is needed on the very line where `x` dies. Too late: `x` *does not live long enough*. (E0597)" else "`r` would be read after `x` is gone. In C this compiles and reads garbage. Here it is E0597.")
}

private class T(val name: String) { var pc by mutableIntStateOf(0); var reg by mutableIntStateOf(0) }
@Composable private fun Race() {
    val c = side; var locked by remember { mutableStateOf(false) }; var n by remember { mutableIntStateOf(0) }; var holder by remember { mutableIntStateOf(-1) }; val t = remember { listOf(T("Thread 1"), T("Thread 2")) }
    val plain = listOf("read counter", "add 1", "write back"); val safe = listOf("lock()") + plain + "unlock"; val ops = if (locked) safe else plain
    fun step(i: Int) { val x = t[i]; when (ops.getOrNull(x.pc)) { "lock()" -> { if (holder != -1) return; holder = i }; "read counter" -> x.reg = n; "add 1" -> x.reg++; "write back" -> n = x.reg; "unlock" -> holder = -1; else -> return }; x.pc++ }
    fun reset() { n = 0; holder = -1; t.forEach { it.pc = 0; it.reg = 0 } }
    BasicText("counter = $n", style = head(30.sp, c.spore)); if (locked) BasicText(if (holder < 0) "Mutex: open" else "Mutex: held by ${t[holder].name}", style = label())
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { t.forEachIndexed { i, x -> val blocked = locked && x.pc == 0 && holder != -1; Column(Modifier.weight(1f)) { BasicText("${x.name} · holds ${x.reg}", style = label())
        ops.forEachIndexed { k, o -> BasicText(o, Modifier.fillMaxWidth().padding(top = 3.dp).background(if (k == x.pc) c.spore.copy(.22f) else Color.Transparent, RoundedCornerShape(3.dp)).padding(6.dp, 3.dp), code(13.sp, if (k < x.pc) c.quiet.copy(.5f) else c.ink)) }
        Btns(Triple(if (blocked) "waiting" else "Run one step", x.pc < ops.size && !blocked) { step(i) }) } } }
    val fin = t.all { it.pc >= ops.size }
    if (fin) Verdict(n == 2, if (n == 2) (if (locked) "Two. With the lock there is no order you could pick that loses an update. Try to break it." else "Two, this time. Now alternate: let both read before either writes.") else "Two additions, and the counter says 1. Both read the same old value, so one update was written over. In Rust, sharing the counter like this **does not compile**.")
    else Verdict(true, "You are the scheduler. Choose which thread runs next.")
    Btns(Triple("Reset", true) { reset() }, Triple(if (locked) "Remove the Mutex" else "Put it behind a Mutex", true) { locked = !locked; reset() })
}
@Composable private fun Deadlock() {
    val c = side; var same by remember { mutableStateOf(false) }; val held = remember { mutableStateListOf(-1, -1) }; val pc = remember { mutableStateListOf(0, 0) }
    val want = listOf(listOf(0, 1), if (same) listOf(0, 1) else listOf(1, 0)); val nm = listOf("A", "B")
    fun can(i: Int) = when (pc[i]) { 0, 1 -> held[want[i][pc[i]]] == -1; 2 -> true; else -> false }
    fun step(i: Int) { if (!can(i)) return; if (pc[i] < 2) held[want[i][pc[i]]] = i else for (k in 0..1) if (held[k] == i) held[k] = -1; pc[i]++ }
    fun reset() { held[0] = -1; held[1] = -1; pc[0] = 0; pc[1] = 0 }
    val stuck = (0..1).all { pc[it] < 3 && !can(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) { nm.forEachIndexed { k, l -> Column { Box(Modifier.size(58.dp).border(3.dp, if (held[k] >= 0) c.spore else c.vein, CircleShape), Alignment.Center) { BasicText(l, style = head(24.sp)) }; BasicText(if (held[k] < 0) "open" else "thread ${held[k] + 1}", style = label()) } } }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { (0..1).forEach { i -> Column(Modifier.weight(1f)) { BasicText("Thread ${i + 1}", style = label()); listOf("lock ${nm[want[i][0]]}", "lock ${nm[want[i][1]]}", "work, unlock both").forEachIndexed { k, o -> BasicText(o, Modifier.fillMaxWidth().padding(top = 3.dp).background(if (k == pc[i]) c.spore.copy(.22f) else Color.Transparent).padding(6.dp, 3.dp), code(13.sp, if (k < pc[i]) c.quiet.copy(.5f) else c.ink)) }; Btns(Triple(if (pc[i] < 3 && !can(i)) "waiting" else "Step", can(i)) { step(i) }) } } }
    Verdict(!stuck, if (stuck) "Stuck forever. Each thread holds what the other needs. Rust prevents data races, but it does **not** prevent deadlock; that is still your design." else if (pc.all { it == 3 }) "Both finished. ${if (same) "With one agreed order, no schedule can jam them." else "A lucky order. Try one step each."}" else "Give each thread one step, alternately.")
    Btns(Triple("Reset", true) { reset() }, Triple(if (same) "Use opposite orders" else "Always lock A first", true) { same = !same; reset() })
}
@Composable private fun Poll() {
    val c = side; var ready by remember { mutableStateOf(false) }; var state by remember { mutableIntStateOf(0) }; var woken by remember { mutableStateOf(true) }; var polls by remember { mutableIntStateOf(0) }; var msg by remember { mutableStateOf("An `async fn` has been called. **Nothing has run.** Calling it only built the state machine below.") }
    val names = listOf("Start", "Waiting on read()", "Done")
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { names.forEachIndexed { i, n -> Box(Modifier.weight(1f).height(64.dp).background(if (i == state) c.spore else c.raised, RoundedCornerShape(5.dp)).padding(6.dp), Alignment.Center) { BasicText(n, style = code(12.sp, if (i == state) c.onSpore else c.quiet)) } } }
    BasicText("polled $polls times · data ${if (ready) "has arrived" else "not here yet"}", Modifier.padding(top = 8.dp), label())
    Verdict(true, msg)
    Btns(Triple("poll()", state < 2) { polls++; if (state == 0) { state = 1; msg = "It ran up to the `.await`, found no data, left a waker with the reader and returned `Pending`. The thread is free for other tasks." ; woken = false; if (ready) { state = 2; msg = "The data was already here, so it ran straight through and returned `Ready`." } } else if (ready) { state = 2; msg = "It resumed exactly where it stopped, with its local variables intact, and returned `Ready(value)`." } else msg = "`Pending` again. Polling without being woken only burns battery. A good executor waits for the waker." },
        Triple("data arrives", !ready) { ready = true; msg = if (state == 1) { woken = true; "The reader called `wake()`. The executor now knows this task is worth polling again." } else "Data is here, but nobody has asked for it. Futures are lazy." }, Triple("Reset", true) { state = 0; ready = false; polls = 0; msg = "A fresh future. Nothing has run." })
}
@Composable private fun Grow() {
    val c = side; var len by remember { mutableIntStateOf(0) }; var cap by remember { mutableIntStateOf(0) }; var home by remember { mutableIntStateOf(0) }; var ref by remember { mutableStateOf(-1) }; var msg by remember { mutableStateOf(true to "`Vec::new()` asks the heap for nothing at all. Push something.") }; var copied by remember { mutableIntStateOf(0) }
    BasicText("len $len   cap $cap   items carried so far: $copied", style = code(13.sp, c.quiet)); Spacer(Modifier.height(10.dp))
    AnimatedContent(home, transitionSpec = { (slideInHorizontally { it } + fadeIn()) togetherWith (slideOutVertically { it } + fadeOut()) }, label = "home") { h -> Column { BasicText(if (cap == 0) "no buffer" else "buffer at 0x${(0x7a40 + h * 0x1c0).toString(16)}", style = label()); FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { repeat(cap) { i -> Box(Modifier.size(34.dp).background(if (i < len) c.spore else Color.Transparent, RoundedCornerShape(3.dp)).border(1.5.dp, if (i == 0 && ref == h) c.shared else if (i < len) c.spore else c.vein, RoundedCornerShape(3.dp)), Alignment.Center) { if (i < len) BasicText("${i + 1}", style = code(13.sp, c.onSpore)) } } } } }
    Verdict(msg.first, msg.second)
    Btns(Triple("push", len < 32) { if (len == cap) { copied += len; val had = ref == home && ref >= 0; cap = if (cap == 0) 4 else cap * 2; home++; msg = if (had) false to "The buffer moved, and your `&v[0]` still points at the **old** address, which has been freed. This is why Rust refuses `push` while a reference is alive." else true to (if (len == 0) "First push: room for 4 at once, so the next three are free." else "Full. A block twice the size, everything carried over, the old one freed. Doubling makes this rare, so a push costs about one step on average.") } else msg = true to "There was room, so it only wrote one slot."; len++ },
        Triple("let r = &v[0]", len > 0 && ref != home) { ref = home; msg = true to "`r` holds the address of slot 0 in **this** buffer. Now push until it is full." }, Triple("with_capacity(32)", true) { len = 0; cap = 32; copied = 0; home++; ref = -1; msg = true to "If you know the size, say so. No carrying at all." })
}
@Composable private fun Pull() {
    val c = side; var at by remember { mutableIntStateOf(0) }; val out = remember { mutableStateListOf<Int>() }; val log = remember { mutableStateListOf<String>() }; val lim = 2
    BasicText(Paint.whole("(1..).map(|x| x * x)\n     .filter(|x| x % 2 == 1)\n     .take(2)", c), style = code(14.sp)); Spacer(Modifier.height(8.dp))
    log.takeLast(7).forEach { BasicText(it, Modifier.padding(top = 2.dp), code(12.5.sp, if (it.startsWith("→")) c.spore else c.quiet)) }
    Verdict(true, when { log.isEmpty() -> "The source is endless, yet building this chain did nothing. No element has been touched."; out.size >= lim -> "`take` has its two and says `None`. Only ${at} numbers were ever produced, out of infinitely many."; else -> "One request went up the chain, and one value came down. No list was built in between." })
    Btns(Triple("next()", true) { if (out.size >= lim) log += "→ None" else while (true) { at++; val s = at * at; log += "source gives $at, map makes $s"; if (s % 2 == 1) { log += "→ Some($s)"; out += s; break } else log += "filter drops $s, asks for another" } }, Triple("Reset", at > 0) { at = 0; out.clear(); log.clear() })
}
@Composable private fun Padding() {
    val c = side; val f = remember { mutableStateListOf("a: u8" to 1, "b: u64" to 8, "c: u8" to 1, "d: u32" to 4) }
    val bytes = ArrayList<Int>(); f.forEachIndexed { i, (_, s) -> while (bytes.size % s != 0) bytes += -1; repeat(s) { bytes += i } }; while (bytes.size % 8 != 0) bytes += -1
    val tints = listOf(c.spore, c.shared, c.excl, Color(0xFFE8C062))
    BasicText("${bytes.size} bytes, ${bytes.count { it < 0 }} of them wasted", style = head(24.sp)); Spacer(Modifier.height(8.dp))
    bytes.chunked(8).forEach { r -> Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) { r.forEach { b -> Box(Modifier.weight(1f).height(26.dp).background(if (b < 0) Color.Transparent else tints[b], RoundedCornerShape(2.dp)).border(1.dp, if (b < 0) c.vein else Color.Transparent, RoundedCornerShape(2.dp))) } } }
    Spacer(Modifier.height(8.dp)); f.forEachIndexed { i, (n, _) -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(12.dp).background(tints[i], RoundedCornerShape(2.dp))); Spacer(Modifier.width(10.dp)); BasicText(n, Modifier.weight(1f), code(14.sp)); Tap("up", on = i > 0) { val x = f.removeAt(i); f.add(i - 1, x) } } }
    Verdict(bytes.count { it < 0 } <= 2, if (bytes.count { it < 0 } <= 2) "Big fields first leaves almost no gaps. By default **Rust reorders fields for you**. With `#[repr(C)]` it keeps your order, and this becomes your job." else "A `u64` must start at a multiple of 8, so gaps appear before it. Reorder the fields to close them.")
}
@Composable private fun Dispatch() {
    val c = side; var dyn by remember { mutableStateOf(false) }; val types = listOf("Circle", "Square", "Blob")
    BasicText(Paint.whole(if (dyn) "fn area(s: &dyn Shape) -> f64 {\n    s.area()\n}" else "fn area<S: Shape>(s: &S) -> f64 {\n    s.area()\n}", c), style = code(14.sp)); Spacer(Modifier.height(12.dp))
    BasicText("what ends up in the program", style = label())
    if (!dyn) types.forEach { BasicText("area::<$it>   calls $it::area directly", Modifier.fillMaxWidth().padding(top = 5.dp).background(c.raised, RoundedCornerShape(3.dp)).padding(8.dp, 5.dp), code(12.5.sp)) }
    else { BasicText("area   one copy, looks the method up", Modifier.fillMaxWidth().padding(top = 5.dp).background(c.raised, RoundedCornerShape(3.dp)).padding(8.dp, 5.dp), code(12.5.sp)); types.forEach { BasicText("vtable for $it:  drop · size · align · area", Modifier.fillMaxWidth().padding(top = 5.dp).border(1.5.dp, c.spore, RoundedCornerShape(3.dp)).padding(8.dp, 5.dp), code(12.5.sp)) } }
    Verdict(true, if (dyn) "The reference is two words: a pointer to the data and a pointer to its vtable. One function serves types that don't exist yet, and a `Vec` can mix them. Each call costs one lookup and cannot be inlined." else "The compiler wrote three functions. Each call is direct and can be inlined, so the abstraction costs nothing at run time. You pay in compile time and binary size, and one `Vec` can hold only one type.")
    Btns(Triple(if (dyn) "Use a generic" else "Use dyn", true) { dyn = !dyn })
}
@Composable private fun Bits() {
    val c = side; var v by remember { mutableIntStateOf(250) }; var msg by remember { mutableStateOf(true to "A `u8` is eight switches. Tap them, or do some arithmetic near the edge.") }
    BasicText("$v", style = head(44.sp, c.spore)); Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (b in 7 downTo 0) { val on = v shr b and 1 == 1; Column(Modifier.weight(1f).clickable(role = Role.Switch) { v = v xor (1 shl b); msg = true to "That switch is worth ${1 shl b}." }, horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.fillMaxWidth().height(46.dp).background(if (on) c.spore else c.raised, RoundedCornerShape(3.dp)), Alignment.Center) { BasicText(if (on) "1" else "0", style = code(17.sp, if (on) c.onSpore else c.quiet)) }; BasicText("${1 shl b}", style = label(size = 11.sp)) } } }
    Verdict(msg.first, msg.second); Btns(Triple("v + 10", true) { if (v + 10 > 255) msg = false to "**Panic**: attempt to add with overflow. In a debug build Rust stops rather than hand you ${(v + 10) and 255}." else { v += 10; msg = true to "Fits." } }, Triple("wrapping_add(10)", true) { val o = v; v = (v + 10) and 255; msg = true to if (o > v) "Past 255 it starts again from 0. You asked for that by name." else "Fits, so it is ordinary addition." }, Triple("saturating_add(10)", true) { v = min(255, v + 10); msg = true to "It stops at 255 and stays." }, Triple("checked_add(10)", true) { msg = true to if (v + 10 > 255) "`None`. You decide what to do about it." else "`Some(${v + 10})`" })
}
@Composable private fun Utf8() {
    val c = side; var s by remember { mutableStateOf("né🍄") }; var cut by remember { mutableIntStateOf(2) }; val by = s.toByteArray(); val starts = HashSet<Int>().apply { var n = 0; s.codePoints().forEach { add(n); n += String(Character.toChars(it)).toByteArray().size }; add(n) }; val k = cut.coerceAtMost(by.size)
    BasicTextField(s, { if (it.length < 14) s = it }, Modifier.fillMaxWidth().background(c.raised, RoundedCornerShape(4.dp)).padding(12.dp).semantics { contentDescription = "Text to inspect" }, textStyle = code(22.sp), cursorBrush = SolidColor(c.spore), singleLine = true)
    BasicText("len() is ${by.size}    chars().count() is ${s.codePointCount(0, s.length)}", Modifier.padding(top = 10.dp), code(13.sp, c.quiet))
    FlowRow(Modifier.padding(top = 8.dp)) { var ch = -1; by.forEachIndexed { i, b -> if (i in starts) ch++; Row { if (i == k) Box(Modifier.width(3.dp).height(38.dp).background(if (k in starts) c.good else c.excl)); Column(Modifier.clickable(onClickLabel = "Cut before byte $i") { cut = i }.padding(1.dp).background(if (ch % 2 == 0) c.spore.copy(.3f) else c.shared.copy(.3f), RoundedCornerShape(2.dp)).padding(5.dp, 3.dp), horizontalAlignment = Alignment.CenterHorizontally) { BasicText("%02x".format(b), style = code(13.sp)); BasicText("$i", style = label(size = 10.sp)) } } } }
    Verdict(k in starts, if (k in starts) "`&s[..$k]` is \"${String(by, 0, k)}\". The cut falls between characters." else "`&s[..$k]` would **panic**: byte $k is in the middle of a character. That is why `s[0]` does not exist in Rust: it could not promise you a character."); BasicText("Tap a byte to cut there. One colour, one character.", Modifier.padding(top = 8.dp), label())
}
