package dev.uredo

import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.*

/** What we believe about one idea: how long it survives without practice, and when it was last used. */
data class Memory(val half: Double, val last: Long, val right: Int, val wrong: Int) {
    fun recall(now: Long) = 2.0.pow(-((now - last) / DAY) / half)
    /** belief that it would be answered correctly now */
    fun strength(now: Long): Double = recall(now) * ((right + 1.0) / (right + wrong + 1.5)).coerceAtMost(1.0) * (1 - 2.0.pow(-(right + wrong).toDouble())).coerceAtLeast(.0)
    companion object { const val DAY = 86_400_000.0 }
}

/**
 * The learner model. Every answer, passed exercise and compiler error feeds it. A right answer that
 * was nearly forgotten stretches an idea's half-life much more than one repeated a minute later.
 */
class Learner(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    val done = mutableStateMapOf<String, Long>()
    val place = mutableStateMapOf<String, Int>()
    val passed = mutableStateMapOf<String, Boolean>()
    val skills = mutableStateMapOf<String, Memory>()
    val errors = mutableStateMapOf<String, Int>()
    private val asked = HashMap<String, Long>()
    val drafts = HashMap<String, String>()
    var night by mutableIntStateOf(0); var size by mutableFloatStateOf(1f); var opened by mutableStateOf(false); var live by mutableStateOf(true)
    /** chapters before this one were already familiar when the learner arrived */
    var from by mutableIntStateOf(0)
    /** strength decays with time; bumping this re-reads it */
    var now by mutableLongStateOf(clock()); private set
    fun tick() { now = clock() }

    val path get() = file
    init { runCatching { load(JSONObject(file.readText())) } }
    fun restore(text: String) { val j = JSONObject(text); done.clear(); place.clear(); passed.clear(); skills.clear(); errors.clear(); asked.clear(); drafts.clear(); load(j); opened = true; tick(); save() }

    fun strength(skill: String) = skills[skill]?.strength(now) ?: 0.0
    fun mastery(l: Lesson): Float { if (l.skills.isEmpty()) return if (l.id in done) 1f else 0f; return (l.skills.sumOf { strength(it) } / l.skills.size).toFloat() }
    fun mastery(c: Chapter) = if (c.lessons.isEmpty()) 0f else c.lessons.map { mastery(it) * if (it.id in done) 1f else .4f }.average().toFloat()

    fun answered(skill: String, item: String, ok: Boolean, weight: Double = 1.0) {
        val t = clock(); asked[item] = t; if (skill.isEmpty()) return
        val m = skills[skill]
        skills[skill] = if (m == null) Memory(if (ok) 1.0 else .25, t, if (ok) 1 else 0, if (ok) 0 else 1)
        else { val p = m.recall(t)
            val h = if (ok) m.half * (1 + weight * (.25 + 2.2 * (1 - p))) else m.half * .45
            Memory(h.coerceIn(.02, 400.0), t, min(m.right + if (ok) 1 else 0, 12), if (ok) max(0, m.wrong - if (m.right % 3 == 2) 1 else 0) else min(m.wrong + 1, 6)) }
        now = t; save()
    }
    fun met(code: String) { errors[code] = (errors[code] ?: 0) + 1; save() }
    fun finish(l: Lesson) { done[l.id] = clock(); place.remove(l.id); tick(); save() }
    fun pass(id: String) { passed[id] = true; save() }

    /** Someone who programs still needs Rust's own first words, only not the lesson on what a program is. Someone who knows some Rust starts at that chapter. */
    fun next(c: Course): Lesson? = c.lessons.firstOrNull { it.id !in done && when (from) { 0 -> true; 1 -> it != c.lessons[0]; else -> it.chapter >= from } } ?: c.lessons.firstOrNull { it.id !in done }

    /** Questions worth asking now: the ideas closest to being lost, mixed so that no idea is asked twice in a row. */
    fun due(c: Course, n: Int = 10, force: Boolean = false): List<Beat> {
        val t = clock()
        val pool = c.lessons.filter { it.id in done }.flatMap { it.beats }.filter { it.recallable && (force || t - (asked[it.id] ?: 0) > 4 * 3_600_000L) }.groupBy { it.skill }
        val order = pool.keys.filter { force || (skills[it]?.recall(t) ?: 0.0) < .72 || strength(it) < .45 }.sortedBy { strength(it) }
        val queues = order.map { k -> ArrayDeque(pool[k]!!.sortedBy { asked[it.id] ?: 0 }) }
        val out = ArrayList<Beat>()
        while (out.size < n && queues.any { it.isNotEmpty() }) for (q in queues) { if (out.size >= n) break; q.removeFirstOrNull()?.let(out::add) }
        return out
    }
    fun weak(c: Course) = skills.keys.filter { it in c.skills && strength(it) < .42 }.sortedBy { strength(it) }
    fun solid(c: Course) = skills.keys.filter { it in c.skills && strength(it) >= .6 }.sortedByDescending { strength(it) }

    fun save() {
        val j = JSONObject()
        j.put("done", JSONObject(done.toMap())); j.put("place", JSONObject(place.toMap())); j.put("passed", JSONArray(passed.keys.toList())); j.put("errors", JSONObject(errors.toMap()))
        j.put("skills", JSONObject().also { o -> skills.forEach { (k, m) -> o.put(k, JSONArray(listOf(m.half, m.last, m.right, m.wrong))) } })
        j.put("asked", JSONObject(asked.toMap())); j.put("drafts", JSONObject(drafts.toMap())); j.put("night", night); j.put("size", size.toDouble()); j.put("opened", opened); j.put("live", live); j.put("from", from)
        val t = File(file.path + ".new"); t.writeText(j.toString()); t.renameTo(file)
    }
    private fun load(j: JSONObject) {
        fun <T> each(k: String, f: (String, JSONObject) -> T) = j.optJSONObject(k)?.let { o -> o.keys().forEach { f(it, o) } }
        each("done") { k, o -> done[k] = o.getLong(k) }; each("place") { k, o -> place[k] = o.getInt(k) }; each("errors") { k, o -> errors[k] = o.getInt(k) }
        j.optJSONArray("passed").strings().forEach { passed[it] = true }
        each("skills") { k, o -> val a = o.getJSONArray(k); skills[k] = Memory(a.getDouble(0), a.getLong(1), a.getInt(2), a.getInt(3)) }
        each("asked") { k, o -> asked[k] = o.getLong(k) }; each("drafts") { k, o -> drafts[k] = o.getString(k) }
        night = j.optInt("night"); size = j.optDouble("size", 1.0).toFloat(); opened = j.optBoolean("opened"); live = j.optBoolean("live", true); from = j.optInt("from")
    }
}
