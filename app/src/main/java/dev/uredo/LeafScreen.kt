package dev.uredo

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlin.random.Random

/** The small veins between the big ones: a honeycomb whose corners have been nudged, as areoles are. */
fun CacheDrawScope.areoles(seed: Int, cell: Float): Path { val p = Path(); val rows = (size.height / (cell * 1.5f)).toInt() + 2; val cols = (size.width / (cell * 1.732f)).toInt() + 2
    fun v(x: Float, y: Float): Offset { val r = Random((x / cell * 10).roundToInt() * 73856093 xor (y / cell * 10).roundToInt() * 19349663 xor seed); return Offset(x + (r.nextFloat() - .5f) * cell * .75f, y + (r.nextFloat() - .5f) * cell * .75f) }
    for (r in -1..rows) for (q in -1..cols) { val cx = (q + if (r and 1 == 1) .5f else 0f) * cell * 1.732f; val cy = r * cell * 1.5f
        for (a in 0..2) { val t0 = a * PI.toFloat() / 3; val t1 = (a + 1) * PI.toFloat() / 3; val s = v(cx + cell * sin(t0), cy - cell * cos(t0)); val e = v(cx + cell * sin(t1), cy - cell * cos(t1)); p.moveTo(s.x, s.y); p.lineTo(e.x, e.y) } }
    return p }

/** A rust pustule: never quite round, ringed by loose spores once it is ripe. */
fun DrawScope.pustule(at: Offset, r: Float, ripe: Float, color: Color, seed: Int, hollow: Boolean = false) { val rnd = Random(seed); val n = 11; val pts = List(n) { val a = 2 * PI.toFloat() * it / n; val q = r * (1 + (rnd.nextFloat() - .5f) * .3f); Offset(at.x + q * cos(a), at.y + q * sin(a)) }
    val p = Path(); pts.forEachIndexed { i, a -> val b = pts[(i + 1) % n]; val d = pts[(i + 2) % n]; if (i == 0) p.moveTo((a.x + b.x) / 2, (a.y + b.y) / 2); p.quadraticTo(b.x, b.y, (b.x + d.x) / 2, (b.y + d.y) / 2) }; p.close()
    if (hollow) drawPath(p, color, style = Stroke(2.2.dp.toPx())) else drawPath(p, color)
    repeat((ripe * 15).toInt()) { val a = rnd.nextFloat() * 6.283f; val q = r * (1.35f + rnd.nextFloat() * 1.3f); drawCircle(color, r * (.06f + rnd.nextFloat() * .13f), Offset(at.x + q * cos(a), at.y + q * sin(a))) } }

/** Amplitude follows height, so the slope matches where one stretch of the midrib meets the next. */
private fun Density.rib(y: Float, h: Float, w: Float) = spine(w.toDp()).toPx() + min(h * .011f, min(w, 420.dp.toPx()) * .03f) * sin(2 * PI.toFloat() * y / h)
/** On a phone the midrib runs down the left and veins leave it one way. With room, it runs down the middle and they leave it both ways. */
private fun broad(w: Dp) = w >= 700.dp
private fun spine(w: Dp) = if (broad(w)) w * .5f else w * .115f
private fun gutter(w: Dp) = if (broad(w)) w * .5f + 44.dp else 76.dp

@Composable fun LeafScreen(app: Uredo) {
    val c = side; val me = app.learner; me.now; val next = me.next(app.course); val at = next?.chapter ?: 0; val list = rememberLazyListState(if (at > 0) at + 1 else 0); val fading = remember(me.now, me.done.size) { me.due(app.course, 30).map { it.skill }.distinct().size }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 128.dp)) {
            item { BoxWithConstraints(Modifier.fillMaxWidth().vein(c, 5)) { Box(Modifier.statusBarsPadding().padding(start = gutter(maxWidth), top = 26.dp, end = 20.dp, bottom = 8.dp)) { Column { BasicText("Uredo", Modifier.semantics { heading() }, TextStyle(fontFamily = Type.word(1f), fontSize = 50.sp, color = c.ink)); Prose(if (me.done.isEmpty()) "Rust, from the first line." else app.course.chapters.lastOrNull { ch -> ch.lessons.all { it.id in me.done } }?.able?.let { "You can $it" } ?: "Rust, from the first line.", body(16.sp, c.quiet)) } } } }
            items(app.course.chapters, key = { it.id }) { ch -> ChapterView(app, ch, next) }
            item { Box(Modifier.fillMaxWidth().height(90.dp).drawBehind { val x = spine(size.width.toDp()).toPx(); val d = 34.dp.toPx(); drawPath(Path().apply { moveTo(x, 0f); quadraticTo(x + d * .06f, size.height * .5f, x + d, size.height * .9f) }, c.vein, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round)) }) }
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).padding(16.dp, 10.dp)) {
            if (fading > 0) Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(5.dp)).background(c.raised).border(1.5.dp, c.vein, RoundedCornerShape(5.dp)).clickable(role = Role.Button) { app.go(Screen.Drill) }.padding(16.dp, 12.dp)) { Prose(if (fading == 1) "One idea is fading. Bring it back" else "$fading ideas are fading. Bring them back", body(15.5.sp).copy(fontWeight = FontWeight.Bold)) }
            next?.let { l -> Plate((if (me.done.isEmpty() && me.place.isEmpty()) "Begin: " else "Continue: ") + l.title, Modifier.fillMaxWidth()) { app.go(Screen.Lesson(l.id)) } }
        }
        Box(Modifier.fillMaxWidth().height(with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }).background(c.ground.copy(.92f)))
    }
}
private fun Modifier.vein(c: Side, seed: Int) = drawWithCache { val net = areoles(seed, 19.dp.toPx()); val m = Path().apply { moveTo(rib(0f, size.height, size.width), 0f); var y = 0f; while (y < size.height) { y = min(size.height, y + 12f); lineTo(rib(y, size.height, size.width), y) } }
    onDrawBehind { drawPath(net, c.vein.copy(if (c.dark) .28f else .5f), style = Stroke(1.1.dp.toPx())); drawPath(m, c.vein, style = Stroke(7.dp.toPx())) } }

@Composable private fun ChapterView(app: Uredo, ch: Chapter, next: Lesson?) { val c = side; val me = app.learner; val m by animateFloatAsState(me.mastery(ch), tween(900), label = "m")
    var top by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds().vein(c, ch.id.hashCode())) { val wide = maxWidth; val meter = rememberTextMeasurer(); val den = LocalDensity.current
        val g = gutter(wide)
        Column(Modifier.padding(top = 34.dp, bottom = 10.dp)) {
            val fam = Type.word(m); val room = with(den) { (wide - g - 20.dp).toPx() }; val size = remember(m, room) { val w = meter.measure(ch.word, TextStyle(fontFamily = fam, fontSize = 66.sp), softWrap = false).size.width; (66f * min(1f, room / w)).sp }
            BasicText(ch.word, Modifier.padding(start = g, end = 16.dp).semantics { heading() }, TextStyle(fontFamily = fam, fontSize = size, color = c.ink), softWrap = false)
            Prose(ch.line, body(15.5.sp, c.quiet), Modifier.padding(start = g, end = 24.dp, top = 2.dp, bottom = 8.dp))
            ch.lessons.forEachIndexed { i, l -> LessonRow(l, i, me.mastery(l), l.id in me.done, l == next, wide) { app.go(Screen.Lesson(l.id)) } }
            app.course.builds.filter { it.needs == ch.id }.forEach { b -> val n = b.stages.count { me.passed[it.id] == true }
                Row(Modifier.padding(start = g, end = 16.dp, top = 14.dp).widthIn(max = 460.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(c.ink).clickable(role = Role.Button) { app.go(Screen.Build(b.id)) }.padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { BasicText("Build: ${b.title}", style = head(19.sp, c.ground)); BasicText(if (n == 0) "${b.stages.size} stages" else if (n == b.stages.size) "Finished" else "$n of ${b.stages.size} stages stand", style = label(c.ground.copy(.8f))) }
                    Canvas(Modifier.size(34.dp)) { pustule(center, 11.dp.toPx(), n / b.stages.size.toFloat(), c.spore, b.id.hashCode(), n == 0) } } }
        } }
}
@Composable private fun LessonRow(l: Lesson, i: Int, m: Float, done: Boolean, next: Boolean, wide: Dp, go: () -> Unit) { val c = side; val seed = l.id.hashCode(); val inset = 84 + (abs(seed) % 3) * 9
    val beat = if (next) rememberInfiniteTransition(label = "next").animateFloat(.8f, 1.15f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "r").value else 1f
    val both = broad(wide); val left = both && i % 2 == 1; val away = (52 + (abs(seed) % 4) * 17).dp; val at = if (!both) inset.dp else if (left) spine(wide) - away else spine(wide) + away
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open lesson", onClick = go).heightIn(min = 58.dp).drawBehind {
        val y = size.height / 2; val x = at.toPx(); val x0 = spine(wide).toPx()
        drawPath(Path().apply { moveTo(x0, y - 26.dp.toPx()); quadraticTo(x0 + (x - x0) * .35f, y - 2.dp.toPx(), x, y) }, if (done) c.spore else c.vein, style = Stroke((if (done) 3.4f else 2.6f).dp.toPx(), cap = StrokeCap.Round))
        if (!done) drawCircle(c.ground, 9.dp.toPx(), Offset(x, y)); pustule(Offset(x, y), (if (done) 6.5f + 5.5f * m else 7f).dp.toPx() * beat, if (done) m else 0f, if (done || next) c.spore else c.vein, seed, !done)
    }.padding(start = if (left) 24.dp else at + 24.dp, end = if (left) wide - at + 24.dp else 16.dp, top = 7.dp, bottom = 7.dp), if (left) Arrangement.End else Arrangement.Start, Alignment.CenterVertically) {
        Column(horizontalAlignment = if (left) Alignment.End else Alignment.Start) { BasicText(l.title, style = body(18.sp, c.ink).copy(fontWeight = if (next || done) FontWeight.Bold else FontWeight.Normal, lineHeight = 1.2.em)); if (next) Prose(l.goal, label()) else if (done && m < .42f) BasicText("fading", style = label(c.sporeText)) } } }

@Composable fun Welcome(app: Uredo) { val c = side; val t = remember { Animatable(0f) }; LaunchedEffect(Unit) { t.animateTo(1f, tween(1800, 250, FastOutSlowInEasing)) }
    Box(Modifier.fillMaxSize().drawWithCache { val net = areoles(3, 24.dp.toPx()); onDrawBehind { drawPath(net, c.vein.copy(if (c.dark) .35f else .6f), style = Stroke(1.3.dp.toPx())); val edge = Path().apply { val y = 288.dp.toPx(); moveTo(0f, y); var x = 0f; val e = Random(5); while (x < size.width) { val n = x + (18 + e.nextInt(26)).dp.toPx(); lineTo(n, y + (e.nextFloat() - .5f) * 26.dp.toPx()); x = n }; lineTo(size.width, size.height); lineTo(0f, size.height); close() }; drawPath(edge, c.ground); val r = Random(11); repeat((t.value * 34).toInt()) { val o = Offset(r.nextFloat() * size.width, 268.dp.toPx() * (.04f + .92f * r.nextFloat())); val s = r.nextFloat(); pustule(o, (2.5f + 11f * s * s).dp.toPx(), s * .6f, c.spore, it) } } }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(24.dp).widthIn(max = 560.dp), Arrangement.Bottom) { Spacer(Modifier.height(250.dp))
            Column(Modifier.padding(vertical = 14.dp)) {
                BasicText("Uredo", Modifier.semantics { heading() }, TextStyle(fontFamily = Type.word(t.value), fontSize = 60.sp, color = c.ink), softWrap = false)
                Prose("Rust the language is named after rust the fungus: over-engineered for survival. *Uredo* is the stage of its life that repeats, and takes hold.", body(17.sp)); Spacer(Modifier.height(12.dp))
                Prose("The real Rust compiler is inside this app. Everything works without a connection, for good.", body(17.sp)); Spacer(Modifier.height(18.dp))
                val p = app.installed; if (p != null) { BasicText("Unpacking the compiler, once: ${(p * 100).toInt()}%", style = label()); Canvas(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(8.dp)) { drawLine(c.vein, Offset(0f, 4.dp.toPx()), Offset(size.width, 4.dp.toPx()), 3.dp.toPx(), StrokeCap.Round); drawLine(c.spore, Offset(0f, 4.dp.toPx()), Offset(size.width * p, 4.dp.toPx()), 7.dp.toPx(), StrokeCap.Round) } } else BasicText("The compiler is ready.", style = label())
                Spacer(Modifier.height(14.dp)); BasicText("Where are you starting from?", style = head(22.sp)); Spacer(Modifier.height(10.dp))
                fun start(n: Int) { app.learner.from = n; app.learner.opened = true; app.learner.save() }
                Plate("I have never programmed", Modifier.fillMaxWidth()) { start(0) }; Spacer(Modifier.height(8.dp)); Plate("I program, but not in Rust", Modifier.fillMaxWidth(), loud = false) { start(1) }; Spacer(Modifier.height(8.dp)); Plate("I know some Rust", Modifier.fillMaxWidth(), loud = false) { start(3) }
                Spacer(Modifier.height(10.dp)); Prose("This only decides what is suggested first. Every lesson is always open.", label()) } } } }
