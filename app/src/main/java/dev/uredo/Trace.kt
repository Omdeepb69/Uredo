package dev.uredo

import org.json.JSONArray
import org.json.JSONObject

sealed interface Val
data class Scalar(val v: String) : Val
data class Text(val v: String) : Val
data class Opaque(val type: String) : Val
data class Ref(val to: Long, val mut: Boolean, val raw: Boolean, val weak: Boolean, val len: Int?, val bytes: Int, val peek: Val?) : Val
data class Own(val name: String, val to: Long, val len: Int?, val cap: Int?, val strong: Int) : Val
data class Group(val kind: String, val name: String, val fields: List<Cell>) : Val
data class Arr(val items: List<Cell>, val len: Int) : Val
data class Cell(val name: String, val addr: Long, val size: Int, val v: Val, val type: String = "")
data class Frame(val fn: String, val id: Int, val thread: Int, val line: Int, val vars: List<Cell>)
data class Block(val addr: Long, val size: Int, val live: Boolean, val kind: String, val v: Val)

enum class Hold { Owns, Moved, Dropped, None }

class Step(val event: String, val line: Int, val thread: Int, val out: String, val frames: List<Frame>, val heap: List<Block>) {
    var ran = 0
    /** what each owning slot (by address) is to the block it points at */
    val hold = HashMap<Long, Hold>()
    /** block address -> name of the slot that owns it */
    val owner = HashMap<Long, String>()
    var story: List<String> = emptyList()

    fun held(c: Cell): Hold {
        val s = ArrayList<Hold>(); owners(c) { a, _ -> hold[a]?.let(s::add) }
        return when { s.isEmpty() -> Hold.None; s.all { it == Hold.Moved } -> Hold.Moved; s.all { it == Hold.Dropped || it == Hold.Moved } -> Hold.Dropped; else -> Hold.Owns }
    }
}

fun owners(c: Cell, f: (Long, Own) -> Unit) {
    when (val v = c.v) {
        is Own -> if (v.to != 0L) f(c.addr, v)
        is Group -> v.fields.forEach { owners(it, f) }
        is Arr -> v.items.forEach { owners(it, f) }
        else -> {}
    }
}
private fun refs(c: Cell, f: (Long, Ref) -> Unit) {
    when (val v = c.v) { is Ref -> f(c.addr, v); is Group -> v.fields.forEach { refs(it, f) }; is Arr -> v.items.forEach { refs(it, f) }; else -> {} }
}

class Trace(val source: String, val steps: List<Step>, val capped: Boolean) {
    val threads get() = steps.maxOfOrNull { s -> s.frames.maxOfOrNull { it.thread } ?: 0 } ?: 0

    companion object {
        fun parse(src: String, lines: List<String>): Trace {
            var cap = false
            val steps = lines.mapNotNull { l ->
                val j = runCatching { JSONObject(l) }.getOrNull() ?: return@mapNotNull null
                if (j.optString("e") == "cap") { cap = true; null } else step(j)
            }
            analyse(steps)
            return Trace(src, steps, cap)
        }

        private inline fun <T> JSONArray.map(f: (JSONObject) -> T) = (0 until length()).map { f(getJSONObject(it)) }
        private fun step(j: JSONObject) = Step(j.getString("e"), j.getInt("l"), j.getInt("t"), j.optString("o"),
            j.getJSONArray("f").map { f -> Frame(f.getString("fn"), f.getInt("id"), f.getInt("t"), f.getInt("l"), f.getJSONArray("v").map(::cell)) },
            j.getJSONArray("h").map { h -> Block(h.getLong("a"), h.getInt("s"), h.getInt("live") == 1, h.getString("y"), value(h.getJSONObject("v"))) })
        private fun cell(j: JSONObject): Cell = Cell(j.getString("n"), j.getLong("a"), j.getInt("s"), value(j.getJSONObject("v")), j.optString("y"))
        private fun value(j: JSONObject): Val = when (j.getString("k")) {
            "i" -> Scalar(j.getString("v")); "text" -> Text(j.getString("v")); "?" -> Opaque(j.getString("v"))
            "p" -> Ref(j.getLong("to"), j.optInt("m") == 1, j.optInt("raw") == 1, j.optInt("w") == 1, if (j.has("len")) j.getInt("len") else null, j.optInt("bytes"), j.optJSONObject("v")?.let(::value))
            "own" -> Own(j.getString("n"), j.getLong("to"), if (j.has("len")) j.getInt("len") else null, if (j.has("cap")) j.getInt("cap") else null, j.optInt("strong", 1))
            "arr" -> Arr(j.getJSONArray("f").map(::cell), j.getInt("len"))
            else -> Group(j.getString("k"), j.getString("n"), j.getJSONArray("f").map(::cell))
        }

        /**
         * A move copies the pointer and leaves the old bits behind, so several slots can hold the
         * same address. The newest one to receive it is the owner; the older ones were moved from.
         */
        private fun analyse(steps: List<Step>) {
            var seen = HashMap<Pair<Long, Long>, Int>(); var tick = 0
            val prevLine = HashMap<Int, Int>()
            for ((i, s) in steps.withIndex()) {
                s.ran = prevLine[s.thread] ?: 0; prevLine[s.thread] = s.line
                val live = s.heap.associateBy { it.addr }
                val now = HashMap<Pair<Long, Long>, Int>(); val sites = HashMap<Long, MutableList<Triple<Int, Long, String>>>(); val strong = HashMap<Long, Int>()
                fun visit(root: String, c: Cell) = owners(c) { a, o ->
                    if (live[o.to]?.live == false) { s.hold[a] = Hold.Dropped; return@owners }
                    val k = a to o.to; val t = seen[k] ?: ++tick; now[k] = t
                    sites.getOrPut(o.to) { ArrayList() } += Triple(t, a, root); strong[o.to] = maxOf(1, o.strong)
                }
                s.frames.forEach { f -> f.vars.forEach { visit(it.name, it) } }
                s.heap.filter { it.live }.forEach { b -> visit(if (b.kind == "buf") "the Vec's buffer" else "a heap block", Cell("", b.addr, b.size, b.v)) }
                sites.forEach { (b, l) ->
                    l.sortByDescending { it.first }; val n = strong[b]!!
                    l.forEachIndexed { k, (_, a, r) -> s.hold[a] = if (k < n) Hold.Owns else Hold.Moved; if (k == 0) s.owner[b] = r }
                }
                seen = now
                s.story = tell(steps.getOrNull(i - 1), s)
            }
        }

        fun plain(v: Val): String = when (v) {
            is Scalar -> v.v; is Text -> "\"${v.v}\""; is Opaque -> v.type; is Ref -> "&"; is Own -> v.name; is Arr -> "[${v.items.joinToString { plain(it.v) }}]"
            is Group -> if (v.fields.isEmpty()) v.name else v.name + "(" + v.fields.joinToString { plain(it.v) } + ")"
        }
        private fun what(b: Block) = when (val v = b.v) { is Text -> "the text \"${v.v.take(24)}\""; is Arr -> if (v.items.isEmpty()) "an empty buffer" else "${v.len} item${if (v.len == 1) "" else "s"}"; is Scalar -> "the value ${v.v}"; else -> "${b.size} bytes" }

        private fun tell(p: Step?, s: Step): List<String> {
            if (p == null) return listOf("The program is about to start. `main` has a frame on the stack and nothing in it yet.")
            val o = ArrayList<String>()
            val was = p.frames.associateBy { it.id }; val isNow = s.frames.associateBy { it.id }
            s.frames.filter { it.id !in was }.forEach { o += if (it.thread != 0 && s.frames.none { f -> f.thread == it.thread && f.id in was }) "A new thread began in `${it.fn}`, with a stack of its own." else "Called `${it.fn}`. It gets a fresh frame on the stack." }
            p.frames.filter { it.id !in isNow }.forEach { o += "`${it.fn}` returned, and its frame is gone." }
            val pb = p.heap.associateBy { it.addr }; val nb = s.heap.associateBy { it.addr }
            val freed = s.heap.filter { !it.live && pb[it.addr]?.live == true } + p.heap.filter { it.live && it.addr !in nb }
            val fresh = s.heap.filter { it.live && it.addr !in pb }
            fresh.forEach { b ->
                val w = s.owner[b.addr]; val grown = freed.firstOrNull { it.kind == "buf" && b.kind == "buf" && p.owner[it.addr] == w }
                o += if (grown != null) "`$w` outgrew its buffer. It asked for a bigger block (${b.size} bytes), carried everything across and let the old one go."
                else if (b.kind == "rc") "`${w ?: "?"}` put ${what(b)} on the heap beside a counter of its owners."
                else "${if (w == null) "Something" else if (w.contains(' ')) "A slot in $w" else "`$w`"} now owns ${what(b)}, in a new ${b.size}-byte heap block."
            }
            s.heap.filter { it.live && it.addr in pb }.forEach { b ->
                val a = p.owner[b.addr]; val c = s.owner[b.addr]
                if (b.kind == "rc") { val x = rcCount(pb[b.addr]!!); val y = rcCount(b); if (x != y) o += "The count went from $x to $y. ${if (y > x) "One more owner of the same value; nothing was copied." else "One owner left."}" }
                else if (a != null && c != null && a != c) o += "Ownership of ${what(b)} moved from `$a` to ${if (c.contains(' ')) c else "`$c`"}. Only the pointer was copied; `$a` may not be used again."
            }
            val single = freed.filter { f -> fresh.none { it.kind == "buf" && f.kind == "buf" && p.owner[f.addr] == s.owner[it.addr] } }
            if (single.size == 1) o += "${what(single[0]).replaceFirstChar(Char::uppercase)} went back to the heap. Its owner${p.owner[single[0].addr]?.takeIf { !it.contains(' ') }?.let { " `$it`" } ?: ""} is gone, so it is gone."
            else if (single.size > 1) o += "${single.size} heap blocks were freed, because everything that owned them is gone."
            s.frames.forEach { f ->
                val old = was[f.id]?.vars?.associateBy { it.name + it.addr } ?: emptyMap()
                f.vars.forEach { c ->
                    val b = old[c.name + c.addr]
                    if (b == null) refs(c) { _, r -> if (!r.raw && !r.weak) targetName(s, r.to, f)?.let { t -> o += if (r.mut) "`${c.name}` borrows `$t` exclusively. Until `${c.name}` is finished, nothing else may touch `$t`." else "`${c.name}` borrows `$t`. It may look but not change." } }
                    if (b != null && b.v != c.v) { if (c.v is Scalar && b.v is Scalar) o += "`${c.name}` changed from ${b.v.v} to ${c.v.v}." }
                    else if (b == null && c.v is Scalar && f.id in was) o += "`${c.name}` is ${c.v.v}, stored right in the frame."
                }
            }
            if (s.out.isNotEmpty()) o += "Printed ${s.out.trim().lines().joinToString(" / ").take(80)}"
            return o.distinct().take(5)
        }
        private fun rcCount(b: Block) = ((b.v as? Group)?.fields?.firstOrNull { it.name == "strong" }?.v as? Scalar)?.v?.toIntOrNull() ?: 0

        fun targetName(s: Step, to: Long, from: Frame? = null): String? {
            fun dig(c: Cell, path: String): String? {
                if (to < c.addr || to >= c.addr + maxOf(1, c.size)) return null
                (c.v as? Group)?.fields?.forEach { f -> dig(f, if (f.name[0].isDigit()) path else "$path.${f.name}")?.let { return it } }
                return path
            }
            s.frames.asReversed().forEach { f -> f.vars.forEach { v -> dig(v, v.name)?.let { return it } } }
            return s.heap.firstOrNull { it.live && to >= it.addr && to < it.addr + it.size }?.let { s.owner[it.addr] }?.takeIf { !it.contains(' ') }
        }
    }
}
