package dev.uredo

import android.text.InputType
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*

/** One open buffer: text, undo history and what the compiler last said about it. */
class Buffer(text: String) {
    var v by mutableStateOf(TextFieldValue(text)); private set
    var diags by mutableStateOf<List<Diag>>(emptyList())
    var version by mutableIntStateOf(0); private set
    private val undo = ArrayDeque<TextFieldValue>(); private val redo = ArrayDeque<TextFieldValue>(); private var stamp = 0L
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    val text get() = v.text
    fun type(n: TextFieldValue) = put(Editing.smart(v, n))
    fun put(n: TextFieldValue) {
        if (n.text != v.text) {
            val t = System.currentTimeMillis()
            if (t - stamp > 600 || undo.isEmpty() || kotlin.math.abs(n.text.length - v.text.length) > 1) { undo.addLast(v); if (undo.size > 200) undo.removeFirst() }
            stamp = t; redo.clear(); version++; diags = emptyList(); canUndo = true; canRedo = false
        }
        v = n
    }
    fun undo() { undo.removeLastOrNull()?.let { redo.addLast(v); v = it; version++; stamp = 0; diags = emptyList() }; canUndo = undo.isNotEmpty(); canRedo = redo.isNotEmpty() }
    fun redo() { redo.removeLastOrNull()?.let { undo.addLast(v); v = it; version++; stamp = 0; diags = emptyList() }; canUndo = undo.isNotEmpty(); canRedo = redo.isNotEmpty() }
    fun line(n: Int) { var at = 0; repeat(n - 1) { at = text.indexOf('\n', at).let { if (it < 0) text.length else it + 1 } }; v = v.copy(selection = TextRange(at.coerceAtMost(text.length))) }
}

private fun mark(b: Buffer, c: Side) = VisualTransformation { t ->
    val base = Paint.whole(t.text, c); val starts = IntArray(t.text.count { it == '\n' } + 1); var k = 1; t.text.forEachIndexed { i, ch -> if (ch == '\n') starts[k++] = i + 1 }
    val under = b.diags.flatMap { d -> d.spans.filter { it.primary }.mapNotNull { s ->
        val x = starts.getOrNull(s.line - 1)?.plus(s.col - 1) ?: return@mapNotNull null; val y = starts.getOrNull(s.endLine - 1)?.plus(s.endCol - 1) ?: return@mapNotNull null
        if (x > t.text.length || y > t.text.length) null else AnnotatedString.Range(SpanStyle(background = (if (d.isError) c.spore else Color(0xFFE8C062)).copy(.28f), textDecoration = TextDecoration.Underline), x, maxOf(y, minOf(x + 1, t.text.length))) } }
    TransformedText(AnnotatedString(base.text, base.spanStyles + under.filter { it.end > it.start }), OffsetMapping.Identity)
}

@Composable fun Editor(b: Buffer, modifier: Modifier = Modifier, scale: Float = 1f, minLines: Int = 1, scrolls: Boolean = true, focus: (Boolean) -> Unit = {}) = Underside {
    val c = side; val size = (14 * scale).sp; val row = 1.5f
    val st = code(size)
    val lines = remember(b.v.text) { b.v.text.count { it == '\n' } + 1 }
    val bad = remember(b.diags) { b.diags.flatMap { d -> d.spans.filter { it.primary }.map { it.line to d.isError } }.toMap() }
    val look = remember(b.diags, b) { mark(b, c) }
    val lh = with(LocalDensity.current) { (size * row).toDp() }
    val v = rememberScrollState(); val target = remember { FocusRequester() }; val keys = LocalSoftwareKeyboardController.current
    // A tap below the last line means "carry on writing".
    val below = Modifier.pointerInput(b) { detectTapGestures { b.type(b.v.copy(selection = TextRange(b.v.text.length))); target.requestFocus(); keys?.show() } }
    PlainKeys { Row(modifier.background(c.ground).then(below).then(if (scrolls) Modifier.verticalScroll(v) else Modifier).padding(vertical = 10.dp)) {
        Column(Modifier.width(38.dp)) { for (i in 1..maxOf(lines, minLines)) Box(Modifier.height(lh).fillMaxWidth(), Alignment.CenterEnd) {
            val e = bad[i]; if (e != null) Box(Modifier.align(Alignment.CenterStart).padding(start = 3.dp).size(6.dp).background(if (e) c.spore else Color(0xFFE8C062), RoundedCornerShape(3.dp)))
            BasicText(if (i <= lines) "$i" else "", Modifier.padding(end = 9.dp), code(size * .85f, if (e == true) c.spore else c.quiet.copy(.65f)).copy(textAlign = TextAlign.End)) } }
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            BasicTextField(b.v, b::type, Modifier.widthIn(min = 600.dp).padding(end = 40.dp).focusRequester(target).onFocusChanged { focus(it.isFocused) }.semantics { contentDescription = "Code editor" }
                .onPreviewKeyEvent { e -> if (e.type != KeyEventType.KeyDown) false else when {
                    e.key == Key.Tab -> { b.put(Editing.insert(b.v, "    ")); true }
                    e.isCtrlPressed && e.key == Key.Z -> { if (e.isShiftPressed) b.redo() else b.undo(); true }
                    e.isCtrlPressed && e.key == Key.Slash -> { b.put(Editing.comment(b.v)); true }
                    else -> false } },
                textStyle = st, cursorBrush = SolidColor(c.spore), visualTransformation = look, minLines = minLines,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.None))
        }
    } }
}
/** Tells the keyboard that this is code: nothing to suggest, nothing to correct. */
@OptIn(ExperimentalComposeUiApi::class) @Composable fun PlainKeys(content: @Composable () -> Unit) = InterceptPlatformTextInput({ request, next ->
    next.startInputMethod(PlatformTextInputMethodRequest { out -> request.createInputConnection(out).also { out.inputType = (out.inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT.inv() } }) }, content)
/** Completions and the symbols a phone keyboard hides, in one strip above the keys. */
@Composable fun KeyStrip(b: Buffer, modifier: Modifier = Modifier) = Underside {
    val c = side; val picks = remember(b.v) { if (b.v.selection.collapsed) runCatching { Editing.complete(b.v.text, b.v.selection.start) }.getOrDefault(emptyList()) else emptyList() }
    Column(modifier.fillMaxWidth().background(c.raised)) {
        if (picks.isNotEmpty()) LazyRow(Modifier.height(44.dp).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 6.dp)) { items(picks, key = { it.show }) { p ->
            Box(Modifier.fillMaxHeight().clickable(role = Role.Button) { b.put(Editing.accept(b.v, p)) }.padding(horizontal = 11.dp), Alignment.Center) { BasicText(p.show, style = code(14.5.sp, Color(0xFFF6E7B0))) } } }
        Row(Modifier.height(46.dp).fillMaxWidth().horizontalScroll(rememberScrollState())) {
            @Composable fun K(t: String, name: String = t, on: Boolean = true, f: () -> Unit) = Box(Modifier.fillMaxHeight().widthIn(min = 40.dp).clickable(on, role = Role.Button, onClickLabel = name, onClick = f).semantics { contentDescription = name }, Alignment.Center) { BasicText(t, Modifier.padding(horizontal = 9.dp), code(17.sp, if (on) c.ink else c.vein)) }
            K("⇥", "Indent") { b.put(Editing.insert(b.v, "    ")) }; K("↶", "Undo", b.canUndo) { b.undo() }; K("↷", "Redo", b.canRedo) { b.redo() }
            listOf("{" to "{}", "(" to "()", "&" to "&", "\"" to "\"\"", ";" to ";", ":" to ":", "::" to "::", "." to ".", "=" to "=", "->" to "->", "=>" to "=>", "|" to "|", "!" to "!", "<" to "<", ">" to ">", "[" to "[]", "'" to "'", "_" to "_", "#" to "#", "?" to "?", "*" to "*", "/" to "/", "+" to "+", "-" to "-", "%" to "%", "@" to "@", "\\" to "\\").forEach { (k, ins) -> K(k) { b.put(Editing.insert(b.v, ins, if (ins.length == 2 && ins[0] in "{([\"") 1 else ins.length)) } }
            K("//", "Comment") { b.put(Editing.comment(b.v)) }
            K("◂", "Left") { b.put(b.v.copy(selection = TextRange((b.v.selection.min - 1).coerceAtLeast(0)))) }; K("▸", "Right") { b.put(b.v.copy(selection = TextRange((b.v.selection.max + 1).coerceAtMost(b.text.length)))) }
        }
    }
}
