package dev.uredo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Option(val text: String, val ok: Boolean, val why: String)
class Beat(val id: String, val t: String, val j: JSONObject) {
    private fun s(k: String) = j.optString(k)
    val text get() = s("text"); val code get() = s("code"); val why get() = s("why"); val ask get() = s("ask"); val skill get() = s("skill")
    val out get() = s("out"); val err get() = s("err"); val tests get() = s("tests"); val solution get() = s("solution"); val name get() = s("name")
    val hints by lazy { j.optJSONArray("hints").strings() }
    val lines by lazy { j.optJSONArray("lines").strings() }
    val decoys by lazy { j.optJSONArray("decoys").strings() }
    val chips by lazy { j.optJSONArray("chips").strings() }
    val options by lazy { j.optJSONArray("options").objects().map { Option(it.getString("s"), it.optBoolean("ok"), it.optString("why")) } }
    val notes by lazy { j.optJSONObject("notes")?.let { n -> n.keys().asSequence().associate { it.toInt() to n.getString(it) } } ?: emptyMap() }
    val trace get() = s("trace")
    /** can this come back later as a question? */
    val recallable get() = t in setOf("predict", "verdict", "fill", "order") && skill.isNotEmpty()
    val asks get() = t in setOf("predict", "verdict", "fill", "order", "task")
}
class Lesson(val id: String, val title: String, val goal: String, val beats: List<Beat>, val chapter: Int) { val skills = beats.map { it.skill }.filter { it.isNotEmpty() }.distinct() }
class Chapter(val id: String, val word: String, val line: String, val able: String, val lessons: List<Lesson>)
class Build(val id: String, val title: String, val brief: String, val able: String, val needs: String, val think: List<String>, val stages: List<Beat>, val review: String)
class ErrorPage(val code: String, val title: String, val saw: String, val rule: String, val ask: List<String>, val ways: List<String>, val skill: String)
class Page(val title: String, val group: String, val text: String, val code: String, val tags: String, val runs: Boolean) {
    /** Short pages leave out the frame that every program needs. */
    val program get() = if (!runs) null else if ("fn main" in code) code else "fn main() {\n${code.prependIndent("    ")}\n}\n"
}

fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).map { getString(it) }
fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

class Course(private val read: (String) -> String) {
    constructor(ctx: Context) : this({ n -> ctx.assets.open(n).bufferedReader().use { it.readText() } })

    private val j = JSONObject(read("course.json"))
    val chapters = j.getJSONArray("chapters").objects().mapIndexed { ci, c ->
        Chapter(c.getString("id"), c.getString("word"), c.optString("line"), c.optString("able"), c.getJSONArray("lessons").objects().map { l ->
            Lesson(l.getString("id"), l.getString("title"), l.optString("goal"), l.getJSONArray("beats").objects().mapIndexed { i, b -> Beat("${l.getString("id")}.$i", b.getString("t"), b) }, ci) })
    }
    val lessons = chapters.flatMap { it.lessons }
    val lesson = lessons.associateBy { it.id }
    val builds = j.getJSONArray("builds").objects().map { b -> Build(b.getString("id"), b.getString("title"), b.getString("brief"), b.optString("able"), b.optString("needs"), b.optJSONArray("think").strings(),
        b.getJSONArray("stages").objects().mapIndexed { i, s -> Beat("${b.getString("id")}.$i", "task", s) }, b.optString("review")) }
    val skills: Map<String, String> = j.getJSONObject("skills").let { s -> s.keys().asSequence().associateWith { s.getString(it) } }
    val home: Map<String, Lesson> = HashMap<String, Lesson>().apply { lessons.forEach { l -> l.skills.forEach { putIfAbsent(it, l) } } }
    val errors = j.getJSONArray("errors").objects().map { ErrorPage(it.getString("code"), it.getString("title"), it.getString("saw"), it.getString("rule"), it.optJSONArray("ask").strings(), it.optJSONArray("ways").strings(), it.optString("skill")) }.associateBy { it.code }
    val pages = j.getJSONArray("atlas").objects().map { Page(it.getString("title"), it.getString("group"), it.getString("text"), it.optString("code"), it.optString("tags"), it.optInt("run", 1) == 1) }
    val beats = lessons.flatMap { l -> l.beats }.associateBy { it.id }

    private val traces = HashMap<String, Trace>()
    fun trace(b: Beat): Trace = traces.getOrPut(b.trace) { Trace.parse(b.code, read("traces/${b.trace}.jsonl").lines().filter { it.isNotBlank() }) }
}
