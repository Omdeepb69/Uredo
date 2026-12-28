package dev.uredo

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

/** The one loud button on a screen. */
@Composable fun Plate(text: String, modifier: Modifier = Modifier, on: Boolean = true, loud: Boolean = true, go: () -> Unit) {
    val c = side; val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) .97f else 1f, spring(.6f, 700f), label = "press"); val h = LocalHapticFeedback.current
    Box(modifier.scale(s).heightIn(min = 52.dp).clip(RoundedCornerShape(5.dp)).background(if (!on) c.vein.copy(.4f) else if (loud) c.spore else c.raised)
        .then(if (loud || !on) Modifier else Modifier.border(1.5.dp, c.vein, RoundedCornerShape(5.dp)))
        .clickable(src, null, on, role = Role.Button) { h.performHapticFeedback(HapticFeedbackType.ContextClick); go() }.padding(20.dp, 12.dp), Alignment.Center) {
        BasicText(text, style = body(17.sp, if (!on) c.quiet else if (loud) c.onSpore else c.ink).copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, textAlign = TextAlign.Center))
    }
}

/** A quiet text action. Still a full-size target. */
@Composable fun Tap(text: String, modifier: Modifier = Modifier, on: Boolean = true, color: Color = side.sporeText, size: TextUnit = 15.sp, go: () -> Unit) =
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(5.dp)).clickable(on, role = Role.Button, onClick = go).padding(12.dp, 10.dp), Alignment.Center) {
        BasicText(text, style = body(size, if (on) color else side.quiet.copy(.6f)).copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
    }

/** Code on the underside of the leaf. */
@Composable fun CodeBlock(src: String, modifier: Modifier = Modifier, marks: Set<Int> = emptySet(), numbers: Boolean = false, footer: (@Composable () -> Unit)? = null) = Underside {
    val c = side; val lit = remember(src) { Paint.rust(src, Under) }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(c.ground)) {
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Column(Modifier.padding(vertical = 12.dp).width(IntrinsicSize.Max)) {
                lit.forEachIndexed { i, l -> Row(Modifier.fillMaxWidth().background(if (i + 1 in marks) c.spore.copy(.18f) else Color.Transparent)) {
                    if (numbers) BasicText("${i + 1}", Modifier.width(34.dp).padding(end = 8.dp), code(14.sp, c.quiet.copy(.7f)).copy(textAlign = TextAlign.End))
                    BasicText(l, Modifier.padding(start = if (numbers) 0.dp else 16.dp, end = 16.dp), code(14.sp), softWrap = false) } }
            }
        }
        footer?.invoke()
    }
}

@Composable fun Output(text: String, bad: Boolean = false, modifier: Modifier = Modifier) = Underside {
    BasicText(ansi(text.trimEnd().ifEmpty { "(it printed nothing)" }, side), modifier.fillMaxWidth().background(side.raised).padding(16.dp, 10.dp), code(13.sp, if (bad) side.excl else side.ink))
}

/** Just enough of the escape codes that cargo and rustc print. */
fun ansi(s: String, c: Side): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    var st = androidx.compose.ui.text.SpanStyle(); var last = 0
    Regex("\u001B\\[([0-9;]*)([A-Za-z])").findAll(s).forEach { m ->
        pushStyle(st); append(s, last, m.range.first); pop(); last = m.range.last + 1
        if (m.groupValues[2] == "m") { val p = m.groupValues[1].split(';').map { it.toIntOrNull() ?: 0 }; var i = 0
            while (i < p.size) { when (val n = p[i]) { 0 -> st = androidx.compose.ui.text.SpanStyle(); 1 -> st = st.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                38 -> { val q = p.getOrNull(i + 2) ?: 0; st = st.copy(color = tint(q % 8, c)); i += 2 }; in 30..37 -> st = st.copy(color = tint(n - 30, c)); in 90..97 -> st = st.copy(color = tint(n - 90, c)) }; i++ } }
    }
    pushStyle(st); append(s, last, s.length); pop()
}
private fun tint(n: Int, c: Side) = when (n) { 1 -> c.excl; 2 -> c.good; 3 -> Color(0xFFE8C062); 4, 6 -> c.shared; 5 -> c.excl; else -> c.ink }

/** Waiting on the compiler: a spore pulsing, no spinner. */
@Composable fun Busy(text: String, modifier: Modifier = Modifier) {
    val c = side; val t = rememberInfiniteTransition(label = "busy"); val r by t.animateFloat(.35f, 1f, infiniteRepeatable(tween(620, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "r")
    Row(modifier.padding(vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(20.dp)) { drawCircle(c.spore, size.minDimension / 2 * r) }; Spacer(Modifier.width(12.dp)); BasicText(text, style = body(15.sp)) }
}

/**
 * The compiler as a teacher. What it saw comes first, drawn on the learner's own lines. The rule,
 * the questions, the possible directions and finally rustc's own fix are each one deliberate tap away.
 */
@Composable fun Teacher(d: Diag, source: String, course: Course, explain: suspend (String) -> String, modifier: Modifier = Modifier, onLine: ((Int) -> Unit)? = null, onLesson: ((Lesson) -> Unit)? = null) {
    val page = d.code?.let { course.errors[it] }; val c = side; val lines = remember(source) { source.lines() }
    var rung by remember(d) { mutableIntStateOf(0) }; var full by remember(d) { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth().animateContentSize(spring(1f, 500f))) {
        BasicText(page?.title ?: if (d.isError) "rustc can't accept this yet" else "rustc has a remark", style = head(21.sp, if (d.isError) c.sporeText else c.ink))
        Spacer(Modifier.height(4.dp))
        Prose(d.message.replaceFirstChar(Char::uppercase) + (d.code?.let { "  ($it)" } ?: ""), body(15.sp, c.quiet))
        val spans = d.spans.filter { it.line in 1..lines.size }.sortedWith(compareBy({ it.line }, { it.col }))
        // Labels wrap below their marks instead of running off a narrow screen.
        if (spans.isNotEmpty()) Underside { val u = side; val lit = remember(source) { Paint.rust(source, Under) }; val scroll = rememberScrollState()
            val shown = spans.map { it.line }.distinct(); val indent = shown.minOf { n -> lines[n - 1].takeWhile(Char::isWhitespace).length }
            Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(u.ground).padding(vertical = 10.dp)) {
                var prev = 0
                shown.forEach { n ->
                    if (prev != 0 && n > prev + 1) BasicText("   ⋮", style = code(13.sp, u.quiet)); prev = n
                    Row(Modifier.fillMaxWidth().then(if (onLine != null) Modifier.clickable { onLine(n) } else Modifier)) {
                        BasicText("$n", Modifier.width(38.dp).padding(end = 10.dp), code(13.sp, u.quiet).copy(textAlign = TextAlign.End))
                        Column(Modifier.weight(1f)) {
                            val line = lit.getOrElse(n - 1) { AnnotatedString("") }
                            // Each mark is followed by what it says. Two notes on the same stretch share one mark.
                            Column(Modifier.horizontalScroll(scroll).padding(end = 16.dp)) { BasicText(line.subSequence(minOf(indent, line.length), line.length), style = code(13.sp, u.ink), softWrap = false) }
                            spans.filter { it.line == n }.groupBy { s -> s.col to if (s.endLine == s.line) (s.endCol - s.col).coerceAtLeast(1) else (lines[n - 1].length - s.col + 1).coerceAtLeast(1) }.forEach { (at, here) ->
                                val first = here.any { it.primary }; val ink = if (first) u.spore else u.shared
                                Column(Modifier.horizontalScroll(scroll).padding(end = 16.dp)) { BasicText(" ".repeat((at.first - 1 - indent).coerceAtLeast(0)) + (if (first) "^" else "~").repeat(at.second), style = code(13.sp, ink), softWrap = false) }
                                here.mapNotNull { it.label }.distinct().forEach { BasicText(it, Modifier.padding(end = 14.dp, bottom = 5.dp), code(13.sp, ink)) }
                            }
                        }
                    }
                }
            }
        }
        d.notes.filter { it.second.isNotBlank() }.take(3).forEach { Prose("${if (it.first == "help") "Hint from rustc" else "Note"}: ${it.second.lines().joinToString(" ") { l -> l.trim() }}", body(14.sp, c.quiet), Modifier.padding(top = 6.dp)) }
        if (page != null) {
            if (rung >= 1) Rung("What happened", page.saw)
            if (rung >= 2) Rung("Why Rust insists", page.rule)
            if (rung >= 3) Rung("Ask yourself", page.ask.joinToString("\n") { "•  $it" })
            if (rung >= 4) Rung("Directions that work", page.ways.joinToString("\n") { "•  $it" } + "\nWhich one fits depends on what you meant.")
        }
        val top = if (page != null) 4 else 0
        if (rung > top && d.fixes.isNotEmpty()) Rung("rustc's own suggestion", d.fixes.joinToString("\n") { (m, s) -> "${m.replaceFirstChar(Char::uppercase)}${s?.fix?.trim()?.takeIf { it.isNotEmpty() }?.let { ": `$it` on line ${s.line}" } ?: ""}" })
        full?.let { Rung("The full explanation", it.replace("```", "")) }
        FlowRow {
            val nextName = when { page != null && rung < 4 -> listOf("What happened?", "Why does Rust insist?", "Ask me a question", "Show directions")[rung]; rung <= top && d.fixes.isNotEmpty() -> "Show rustc's suggestion"; else -> null }
            nextName?.let { Tap(it) { rung = if (rung < top) rung + 1 else top + 1 } }
            if (page == null && d.code?.startsWith("E") == true && full == null) { var want by remember { mutableStateOf(false) }; Tap("Explain ${d.code}") { want = true }; if (want) LaunchedEffect(d) { full = explain(d.code) } }
            if (onLesson != null && rung >= 2) course.home[page?.skill]?.let { l -> Tap("Lesson: ${l.title}") { onLesson(l) } }
        }
    }
}
@Composable private fun Rung(name: String, text: String) { val c = side
    Column(Modifier.padding(top = 14.dp).drawBehind { drawLine(c.spore, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), 2.dp.toPx()) }.padding(start = 12.dp)) { BasicText(name, style = label(c.quiet)); Prose(text, body(15.5.sp)) } }
