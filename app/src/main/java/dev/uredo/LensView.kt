package dev.uredo

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*

private class Spots { val at = mutableStateMapOf<String, Rect>(); var box: LayoutCoordinates? = null }
private fun Modifier.spot(s: Spots, key: String) = onGloballyPositioned { c -> s.box?.takeIf { it.isAttached }?.let { b -> val r = b.localBoundingBoxOf(c, false); if (s.at[key] != r) s.at[key] = r } }

/** Step through a recorded run. [notes] lets a lesson speak at particular lines; otherwise the trace narrates itself. */
@Composable fun LensView(trace: Trace, notes: Map<Int, String> = emptyMap(), modifier: Modifier = Modifier, codeLines: Int = 9, onDone: () -> Unit = {}) = Underside {
    var i by remember(trace) { mutableIntStateOf(0) }
    val last = trace.steps.lastIndex
    if (last < 0) return@Underside
    val s = trace.steps[i.coerceIn(0, last)]
    LaunchedEffect(i) { if (i == last) onDone() }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(side.ground)) {
        CodeWindow(trace.source, s, codeLines)
        Memory(s, Modifier.fillMaxWidth())
        val told = notes[s.ran]?.takeIf { s.event == "at" || s.event == "ret" }
        Column(Modifier.fillMaxWidth().background(side.raised).padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 76.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            if (told != null) Prose(told, body(15.sp))
            else (s.story.ifEmpty { listOf(if (s.event == "end") "The block ended." else "Nothing in memory changed.") }).forEach { Prose(it, body(15.sp)); Spacer(Modifier.height(3.dp)) }
        }
        Scrubber(i, last) { i = it }
        if (trace.capped && i == last) BasicText("The lens stops after 500 steps.", Modifier.padding(16.dp, 0.dp, 16.dp, 12.dp), label())
    }
}

@Composable fun Scrubber(i: Int, last: Int, set: (Int) -> Unit) {
    val c = side
    Row(Modifier.fillMaxWidth().padding(8.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Arrow(true, i > 0, "Previous step") { set(i - 1) }
        val span = remember { mutableIntStateOf(1) }
        Canvas(Modifier.weight(1f).height(48.dp).onSizeChanged { span.intValue = it.width }
            .semantics { contentDescription = "Step ${i + 1} of ${last + 1}"; progressBarRangeInfo = ProgressBarRangeInfo(i.toFloat(), 0f..max(1, last).toFloat()); setProgress { set(it.roundToInt().coerceIn(0, last)); true } }
            .pointerInput(last) { detectTapGestures { set((it.x / span.intValue * last).roundToInt().coerceIn(0, last)) } }
            .pointerInput(last) { detectHorizontalDragGestures { p, _ -> p.consume(); set((p.position.x / span.intValue * last).roundToInt().coerceIn(0, last)) } }) {
            val y = size.height / 2; val pad = 10.dp.toPx(); val w = size.width - 2 * pad
            drawLine(c.vein, Offset(pad, y), Offset(pad + w, y), 2.dp.toPx())
            if (last in 1..40) for (k in 0..last) drawCircle(if (k <= i) c.spore else c.vein, 3.dp.toPx(), Offset(pad + w * k / last, y))
            drawLine(c.spore, Offset(pad, y), Offset(pad + w * i / max(1, last), y), 2.dp.toPx())
            drawCircle(c.spore, 9.dp.toPx(), Offset(pad + w * i / max(1, last), y))
        }
        Arrow(false, i < last, "Next step") { set(i + 1) }
    }
}

@Composable fun Arrow(back: Boolean, on: Boolean, name: String, go: () -> Unit) {
    val c = side
    Canvas(Modifier.size(56.dp, 48.dp).clip(RoundedCornerShape(6.dp)).clickable(on, onClickLabel = name, role = Role.Button, onClick = go).semantics { contentDescription = name }) {
        val d = if (back) -1 else 1; val m = center; val r = 9.dp.toPx()
        val p = Path().apply { moveTo(m.x - d * r * .6f, m.y - r); lineTo(m.x + d * r * .7f, m.y); lineTo(m.x - d * r * .6f, m.y + r) }
        drawPath(p, if (on) c.spore else c.vein, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable private fun CodeWindow(src: String, s: Step, rows: Int) {
    val lines = remember(src) { src.trimEnd().lines() }
    val lit = Paint.rust(src, Under)
    val v = rememberScrollState(); val row = with(LocalDensity.current) { 21.sp.toPx() }
    LaunchedEffect(s) { v.animateScrollTo(max(0f, (s.line - rows / 2f) * row).toInt()) }
    val c = side
    Box(Modifier.fillMaxWidth().heightIn(max = (21 * rows + 16).dp).verticalScroll(v).horizontalScroll(rememberScrollState())) {
        Column(Modifier.padding(vertical = 8.dp).width(IntrinsicSize.Max).widthIn(min = 420.dp)) {
            lines.forEachIndexed { k, _ ->
                val next = k + 1 == s.line; val ran = k + 1 == s.ran && !next
                Row(Modifier.fillMaxWidth().background(if (next) c.spore.copy(.20f) else if (ran) c.raised else Color.Transparent).height(with(LocalDensity.current) { 21.sp.toDp() }), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(if (next) "▸" else "${k + 1}", Modifier.width(34.dp).padding(end = 8.dp), code(12.sp, if (next) c.spore else c.quiet).copy(textAlign = androidx.compose.ui.text.style.TextAlign.End))
                    BasicText(lit.getOrElse(k) { androidx.compose.ui.text.AnnotatedString("") }, Modifier.padding(end = 16.dp), code(13.sp), softWrap = false)
                }
            }
        }
    }
}

@Composable private fun Memory(s: Step, modifier: Modifier) {
    val spots = remember { Spots() }; val c = side
    val live = remember(s) { buildSet { s.frames.forEach { f -> f.vars.forEach { v -> walk(v) { add("c${it.addr}") } } }; s.heap.forEach { b -> add("b${b.addr}"); walk(Cell("", b.addr, b.size, b.v)) { add("c${it.addr}") } } } }
    val shown = s.heap.filter { b -> b.live || s.hold.values.isNotEmpty() }.takeLast(10)
    Box(modifier.heightIn(min = 150.dp, max = 340.dp).clipToBounds().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().onGloballyPositioned { spots.box = it }) {
            Row(Modifier.fillMaxWidth().padding(12.dp, 10.dp)) {
                Column(Modifier.weight(1.12f)) {
                    BasicText("stack", style = label())
                    s.frames.forEach { f -> key(f.id) { FrameView(f, s, spots) } }
                }
                Spacer(Modifier.width(38.dp))
                Column(Modifier.weight(1f)) {
                    BasicText("heap", style = label())
                    if (shown.isEmpty()) BasicText("empty", Modifier.padding(top = 8.dp), label(c.quiet))
                    shown.forEach { b -> key(b.addr) { BlockView(b, s, spots) } }
                }
            }
            // owning arrows are keyed by the block, so when ownership moves the arrow's tail slides to the new owner
            s.frames.forEach { f -> f.vars.forEach { v -> cells(v).forEach { Wire(it, s, spots, live) } } }
            s.heap.filter { it.live }.forEach { b -> cells(Cell("", b.addr, b.size, b.v)).forEach { Wire(it, s, spots, live) } }
        }
    }
}

private fun cells(c: Cell): List<Cell> = ArrayList<Cell>().also { l -> walk(c) { l += it } }
private fun walk(c: Cell, f: (Cell) -> Unit) { f(c); when (val v = c.v) { is Group -> v.fields.forEach { walk(it, f) }; is Arr -> v.items.forEach { walk(it, f) }; else -> {} } }

@Composable private fun Wire(cell: Cell, s: Step, spots: Spots, live: Set<String>) {
    val c = side
    when (val v = cell.v) {
        is Own -> if (v.to != 0L) {
            val h = s.hold[cell.addr] ?: return
            if (h == Hold.Owns) key(if (v.strong > 1 || v.name == "Rc" || v.name == "Arc") "o${cell.addr}" else "o${v.to}") { Line(spots.at["c${cell.addr}"], spots.at["b${v.to}"], c.spore, false, true) }
            else if (h == Hold.Moved) Line(spots.at["c${cell.addr}"], spots.at["b${v.to}"], c.quiet.copy(.35f), true, true)
        }
        is Ref -> {
            val col = if (v.raw) c.quiet else if (v.mut) c.excl else c.shared
            val tgt = "c${v.to}".takeIf { it in live } ?: s.heap.firstOrNull { v.to >= it.addr && v.to < it.addr + max(1, it.size) }?.let { "b${it.addr}" } ?: "c${v.to}"
            if (tgt in live) key("r${cell.addr}") { Line(spots.at["c${cell.addr}"], spots.at[tgt], col, v.weak, tgt[0] == 'b') }
        }
        else -> {}
    }
}

@Composable private fun Line(from: Rect?, to: Rect?, color: Color, dashed: Boolean, toBlock: Boolean) {
    if (from == null || to == null) return
    val spec = spring<Offset>(.82f, 260f)
    val across = to.left > from.right
    val a by animateOffsetAsState(Offset(from.right, from.center.y), spec, label = "tail")
    val b by animateOffsetAsState(if (across) Offset(to.left, min(to.top + 14 * 2.6f, to.center.y)) else Offset(to.right, to.center.y), spec, label = "tip")
    val phase by if (dashed) remember { mutableFloatStateOf(0f) } else rememberUpdatedState(0f)
    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
        val r = 4.dp.toPx(); val p = Path().apply { moveTo(a.x, a.y)
            if (across) { val m = (b.x - a.x) * .55f; cubicTo(a.x + m, a.y, b.x - m, b.y, b.x - r, b.y) }
            else { val o = 14.dp.toPx() + abs(b.y - a.y) * .12f; val x = max(a.x, b.x) + min(o, 30.dp.toPx()); cubicTo(x, a.y, x, b.y, b.x + r, b.y) } }
        drawPath(p, color, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(9f, 9f), phase) else null))
        val d = if (across) 1f else -1f
        drawPath(Path().apply { moveTo(b.x, b.y); lineTo(b.x - d * r * 2, b.y - r * 1.4f); lineTo(b.x - d * r * 2, b.y + r * 1.4f); close() }, color)
        drawCircle(color, 3.2.dp.toPx(), a)
    }
}

@Composable private fun FrameView(f: Frame, s: Step, spots: Spots) {
    val c = side; val active = f.thread == s.thread
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).drawBehind { drawLine(if (active) c.spore else c.vein, Offset(0f, 0f), Offset(0f, size.height), 2.dp.toPx()) }.padding(start = 9.dp, bottom = 4.dp)) {
        BasicText(if (f.thread == 0) f.fn else "${f.fn} · thread ${f.thread}", style = code(12.sp, if (active) c.ink else c.quiet))
        f.vars.takeLast(12).forEach { v -> key(v.name, v.addr) { CellView(v, s, spots, 0) } }
        if (f.vars.isEmpty()) BasicText("no variables yet", style = label(c.quiet, 12.sp))
    }
}

@Composable private fun CellView(cell: Cell, s: Step, spots: Spots, depth: Int) {
    val c = side; val h = s.held(cell); val gone = h == Hold.Moved || h == Hold.Dropped
    val ink by animateColorAsState(if (gone) c.quiet.copy(.6f) else c.ink, label = "ink")
    val v = cell.v
    val nested = v is Group && v.fields.isNotEmpty() && !(v.fields.size == 1 && v.fields[0].v !is Group && v.name in setOf("Some", "Ok", "Err")) || v is Arr && v.items.any { it.v is Own || it.v is Group }
    Column(Modifier.padding(start = (depth * 8).dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).spot(spots, "c${cell.addr}").clip(RoundedCornerShape(3.dp))
            .background(if (h == Hold.Owns && v is Own) c.spore.copy(.16f) else c.raised.copy(if (gone) .35f else 1f)).padding(6.dp, 3.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(cell.name, style = code(12.5.sp, if (gone) ink else if (h == Hold.Owns) c.spore else c.quiet).copy(textDecoration = if (gone) TextDecoration.LineThrough else null), maxLines = 1)
            Spacer(Modifier.width(7.dp))
            BasicText(when { h == Hold.Moved && depth == 0 -> "moved"; h == Hold.Dropped && depth == 0 -> "dropped"; else -> short(v) }, Modifier.weight(1f), code(12.5.sp, ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // a payload that owns or borrows needs its own anchor even when it is shown inline
        if (!nested && v is Group && v.fields.size == 1) Spacer(Modifier.fillMaxWidth().height(0.dp).spot(spots, "c${v.fields[0].addr}"))
        if (nested && !gone) when (v) { is Group -> if (v.kind == "map") v.fields.chunked(2).take(6).forEach { (k, x) -> CellView(x.copy(name = short(k.v)), s, spots, depth + 1) } else v.fields.take(8).forEach { CellView(it, s, spots, depth + 1) }; is Arr -> v.items.take(8).forEach { CellView(it, s, spots, depth + 1) }; else -> {} }
    }
}

private fun short(v: Val): String = when (v) {
    is Scalar -> v.v; is Text -> "\"${v.v}\""; is Opaque -> v.type.take(28)
    is Ref -> (if (v.raw) "*" else if (v.weak) "weak " else if (v.mut) "&mut " else "&") + (v.peek?.let { p -> when (p) { is Scalar -> p.v; is Text -> "\"${p.v.take(14)}\""; is Arr -> "[${p.len}]"; is Own -> p.name; is Group -> p.name; else -> "" } } ?: "")
    is Own -> when { v.cap == 0 -> "${v.name}, empty"; v.len != null && v.cap != null -> "len ${v.len} cap ${v.cap}"; else -> v.name }
    is Arr -> v.items.take(8).joinToString(", ", "[", if (v.len > 8) ", …]" else "]") { short(it.v) }
    is Group -> if (v.kind == "map") "${v.name}, ${v.fields.size / 2} entries" else if (v.fields.size == 1 && v.fields[0].v !is Group && v.name in setOf("Some", "Ok", "Err")) "${v.name}(${short(v.fields[0].v)})" else v.name.ifEmpty { "( )" }
}

@Composable private fun BlockView(b: Block, s: Step, spots: Spots) {
    val c = side; val edge by animateColorAsState(if (b.live) c.spore else c.quiet.copy(.4f), label = "edge")
    val a by animateFloatAsState(if (b.live) 1f else .5f, label = "a")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).spot(spots, "b${b.addr}").alpha(a).drawBehind {
        drawRoundRect(edge, style = Stroke(1.6.dp.toPx(), pathEffect = if (b.live) null else PathEffect.dashPathEffect(floatArrayOf(8f, 8f))), cornerRadius = CornerRadius(4.dp.toPx()))
    }.padding(8.dp, 5.dp)) {
        BasicText(if (b.live) "${b.size} bytes" else "freed", style = label(size = 11.sp))
        when (val v = b.v) {
            is Text -> BasicText(v.v.take(60), style = code(13.sp))
            is Arr -> if (v.items.all { it.v is Scalar }) Row(Modifier.horizontalScroll(rememberScrollState())) { v.items.forEach { e -> Box(Modifier.padding(end = 3.dp, top = 3.dp).spot(spots, "c${e.addr}").background(c.raised, RoundedCornerShape(2.dp)).padding(5.dp, 2.dp)) { BasicText(short(e.v), style = code(12.5.sp)) } }
                val spare = (b.size / max(1, v.items.firstOrNull()?.size ?: b.size)) - v.len
                repeat(spare.coerceIn(0, 8)) { Box(Modifier.padding(end = 3.dp, top = 3.dp).size(16.dp, 22.dp).border(1.dp, c.vein, RoundedCornerShape(2.dp))) } }
                else v.items.take(8).forEach { CellView(it, s, spots, 0) }
            is Group -> v.fields.forEach { CellView(it, s, spots, 0) }
            else -> Box(Modifier.spot(spots, "c${b.addr}")) { BasicText(short(v), style = code(13.sp)) }
        }
    }
}
