package dev.uredo

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EditingTest {
    /** `|` marks the caret. */
    private fun v(s: String) = TextFieldValue(s.replace("|", ""), TextRange(s.indexOf('|')))
    private fun show(x: TextFieldValue) = x.text.substring(0, x.selection.start) + "|" + x.text.substring(x.selection.start)
    private fun type(s: String, c: Char): String { val o = v(s); val at = o.selection.start; return show(Editing.smart(o, TextFieldValue(o.text.substring(0, at) + c + o.text.substring(at), TextRange(at + 1)))) }
    private fun back(s: String): String { val o = v(s); val at = o.selection.start; return show(Editing.smart(o, TextFieldValue(o.text.removeRange(at - 1, at), TextRange(at - 1)))) }

    @Test fun bracketsComeInPairs() { assertEquals("f(|)", type("f|", '(')); assertEquals("x = \"|\";", type("x = |;", '"')) }
    @Test fun noPairBeforeAWord() = assertEquals("(|abc", type("|abc", '('))
    @Test fun typingOverTheClosingOne() = assertEquals("f()|", type("f(|)", ')'))
    @Test fun aLifetimeIsNotAQuote() = assertEquals("&'|", type("&|", '\''))
    @Test fun newlineKeepsTheIndent() = assertEquals("    a;\n    |", type("    a;|", '\n'))
    @Test fun newlineOpensABlock() = assertEquals("fn f() {\n    |\n}", type("fn f() {|}", '\n'))
    @Test fun aClosingBraceMovesLeft() = assertEquals("{\n}|", type("{\n    |", '}'))
    @Test fun deletingAPair() = assertEquals("f|", back("f(|)"))
    @Test fun deletingAnIndent() { assertEquals("    |x", back("        |x")); assertEquals("a |", back("a  |")) }
    @Test fun commentingAndBack() { val o = v("a\n    b|\nc"); val c = Editing.comment(o); assertEquals("a\n    // b\nc", c.text); assertEquals("a\n    b\nc", Editing.comment(c).text) }
    private fun picks(s: String) = v(s).let { Editing.complete(it.text, it.selection.start).map { p -> p.show } }
    @Test fun completesMethodsByType() { assertTrue("push" in picks("let mut v = vec![1];\nv.pu|")); assertFalse("push_str" in picks("let mut v = vec![1];\nv.pu|")); assertTrue("push_str" in picks("let mut s = String::new();\ns.pu|")) }
    @Test fun completesOwnFieldsAndMethods() { val p = picks("struct Cap { width: u32 }\nimpl Cap { fn wide(&self) -> bool { true }\n fn f(&self) { self.wi|"); assertTrue(p.toString(), "width" in p && "wide" in p) }
    @Test fun silentInTextAndComments() { assertEquals(emptyList<String>(), picks("// pri|")); assertEquals(emptyList<String>(), picks("let s = \"pri|")) }
    @Test fun acceptingReplacesTheWord() { val o = v("let mut v = vec![1];\nv.pu|"); val p = Editing.complete(o.text, o.selection.start).first { it.show == "push" }; assertEquals("let mut v = vec![1];\nv.push(|)", show(Editing.accept(o, p))) }
}

class ShelfTest {
    private val plain = "[package]\nname = \"x\"\n\n[dependencies]\n"
    @Test fun addsWhatIsUsed() { val m = withShelf(plain, "use serde::Serialize;\nlet s = serde_json::to_string(&x);"); assertTrue(m, "serde = {" in m && "serde_json = \"1\"" in m); assertFalse("tokio" in m) }
    @Test fun leavesTheRestAlone() { assertEquals(plain, withShelf(plain, "std::fs::read(p); my_rand::x()")); val has = plain + "rand = \"0.9\"\n"; assertEquals(has, withShelf(has, "rand::random()")) }
    @Test fun makesASectionIfThereIsNone() = assertTrue(withShelf("[package]\nname=\"x\"", "rand::random()").endsWith("[dependencies]\nrand = \"0.9\"\n"))
}

class TestReportTest {
    private fun r(out: String, exit: Int = 101, late: Boolean = false) = Engine.parseTests(Ran(exit, out, "", late, 1))
    @Test fun passesAndFailures() {
        val l = r("running 2 tests\ntest check::a_good_one ... ok\ntest check::a_bad_one ... FAILED\n\nfailures:\n\n---- check::a_bad_one stdout ----\n\nthread 'check::a_bad_one' (12) panicked at x.rs:3:5:\nassertion `left == right` failed\n  left: 1\n right: 2\nnote: run with\n\n\nfailures:\n    check::a_bad_one\n")
        assertEquals(listOf("a good one" to true, "a bad one" to false), l.map { it.name to it.ok }); assertTrue(l[1].why, "left: 1" in l[1].why && "note" !in l[1].why)
    }
    @Test fun printingInsideATest() = assertTrue(r("test check::prints ... hello\nok\n", 0).single().ok)
    @Test fun shouldPanic() = assertTrue(r("test check::boom - should panic ... ok\n", 0).single().ok)
    @Test fun neverEnding() = assertFalse(r("test check::x ... ", -1, true).last().ok)
    @Test fun aCrash() = assertEquals(listOf(false), r("signal 11").map { it.ok })
}

class DiagnosticsTest {
    @Test fun readsRustc() {
        val d = Diagnostics.parse("""noise
{"level":"error","message":"borrow of moved value: `a`","code":{"code":"E0382"},"spans":[{"file_name":"m.rs","line_start":4,"line_end":4,"column_start":5,"column_end":6,"is_primary":true,"label":"here","suggested_replacement":null}],"children":[{"level":"help","message":"clone it","spans":[{"file_name":"m.rs","line_start":3,"line_end":3,"column_start":9,"column_end":9,"is_primary":true,"label":null,"suggested_replacement":".clone()"}]},{"level":"note","message":"moved","spans":[]}],"rendered":"x"}
{"level":"error","message":"aborting due to 1 previous error","code":null,"spans":[],"children":[],"rendered":""}""")
        val e = d.single(); assertEquals("E0382", e.code); assertEquals(4, e.at!!.line); assertEquals(".clone()", e.fixes.single().second!!.fix); assertEquals(listOf("note" to "moved"), e.notes)
    }
}

class LearnerTest {
    private var now = 1_000_000_000_000L
    private val day = 86_400_000L
    private fun learner(f: File = File.createTempFile("learner", ".json").apply { delete(); deleteOnExit() }) = Learner(f) { now }
    @Test fun strengthFadesAndPractiseSlowsIt() {
        val l = learner(); l.answered("move", "a", true); val fresh = l.strength("move"); now += 2 * day; l.tick(); val faded = l.strength("move"); assertTrue(faded < fresh)
        repeat(5) { l.answered("move", "a", true); now += 3 * day }; l.tick(); assertTrue("spaced practice lasts longer", l.skills["move"]!!.half > 8)
    }
    @Test fun crammingBarelyHelps() { val a = learner(); repeat(8) { a.answered("x", "i", true); now += 1000 }; assertTrue("${a.skills["x"]!!.half}", a.skills["x"]!!.half < 7) }
    @Test fun mistakesShortenIt() { val l = learner(); repeat(3) { l.answered("x", "i", true); now += day }; val h = l.skills["x"]!!.half; l.answered("x", "i", false); assertTrue(l.skills["x"]!!.half < h / 2 + .01) }
    @Test fun survivesARestart() { val f = File.createTempFile("learner", ".json"); f.deleteOnExit(); val a = learner(f); a.answered("x", "i", true); a.drafts["t"] = "fn main() {}\n\"é\""; a.pass("t"); a.from = 3; a.save(); val b = learner(f); assertEquals(a.skills["x"], b.skills["x"]); assertEquals(a.drafts["t"], b.drafts["t"]); assertTrue(b.passed["t"] == true); assertEquals(3, b.from) }
    @Test fun aBrokenFileIsNotFatal() { val f = File.createTempFile("learner", ".json"); f.deleteOnExit(); f.writeText("{oops"); assertEquals(0, learner(f).done.size) }
}

class CourseTest {
    private val assets = File("src/main/assets"); private val course = Course { n -> File(assets, n).readText() }
    @Test fun loads() { assertEquals(12, course.chapters.size); assertTrue(course.lessons.size > 60); assertEquals(10, course.builds.size); assertTrue(course.pages.size > 35) }
    @Test fun idsAreUnique() { val ids = course.lessons.flatMap { it.beats }.map { it.id } + course.builds.flatMap { it.stages }.map { it.id }; assertEquals(ids.size, ids.toSet().size) }
    @Test fun buildsHangOnRealChapters() = course.builds.forEach { b -> assertTrue(b.id, course.chapters.any { it.id == b.needs }); assertTrue(b.id, b.think.size >= 3 && b.review.isNotBlank() && b.able.isNotBlank()) }
    private fun first(where: Int): String { val l = Learner(File.createTempFile("learner", ".json").apply { delete() }, { 0L }); l.from = where; return l.next(course)!!.id }
    @Test fun startingPoints() = assertEquals(listOf("gr-1", "gr-2", "sh-1"), listOf(0, 1, 3).map { first(it) })
    @Test fun recallAsksWithoutRepeatingAnIdeaTwiceInARow() {
        var now = 1_000_000_000_000L; val l = Learner(File.createTempFile("learner", ".json").apply { delete() }) { now }
        course.lessons.take(12).forEach { x -> x.beats.filter { it.recallable }.forEach { l.answered(it.skill, it.id, true) }; l.finish(x) }
        assertEquals("nothing right after learning", 0, l.due(course).size); now += 6 * 86_400_000L; l.tick(); val d = l.due(course); assertEquals(10, d.size); assertTrue(d.zipWithNext().all { (a, b) -> a.skill != b.skill })
    }
    @Test fun everyTraceTellsAStory() = File(assets, "traces").listFiles()!!.forEach { f ->
        val src = course.lessons.flatMap { it.beats }.first { it.j.optString("trace") == f.nameWithoutExtension }.j.getString("code"); val t = Trace.parse(src, f.readLines())
        assertTrue(f.name, t.steps.size > 2 && t.steps.last().heap.none { it.live && it.kind != "static" } ); t.steps.forEach { s -> assertTrue("${f.name} line ${s.line}", s.line in 0..src.lines().size) }
    }
}

class KeepTest {
    private fun dir(n: String) = File.createTempFile("keep$n", "").apply { delete(); mkdirs(); deleteOnExit() }
    @Test fun thereAndBack() {
        val a = dir("a"); File(a, "x/src").mkdirs(); File(a, "x/src/main.rs").writeText("né"); File(a, "x/target").mkdirs(); File(a, "x/target/big").writeText("no"); val l = File(a, "l.json").apply { writeText("{}") }
        val z = java.io.ByteArrayOutputStream(); Keep.zip(listOf("learner.json" to l, "bench" to a), z); val b = dir("b"); Keep.unzip(z.toByteArray().inputStream(), b)
        assertEquals("né", File(b, "bench/x/src/main.rs").readText()); assertEquals("{}", File(b, "learner.json").readText()); assertFalse(File(b, "bench/x/target").exists()); a.deleteRecursively(); b.deleteRecursively()
    }
    @Test fun refusesAPathThatClimbsOut() {
        val z = java.io.ByteArrayOutputStream(); java.util.zip.ZipOutputStream(z).use { it.putNextEntry(java.util.zip.ZipEntry("bench/../../evil")); it.write(1); it.closeEntry() }
        val b = dir("c"); assertThrows(java.io.IOException::class.java) { Keep.unzip(z.toByteArray().inputStream(), b) }; assertThrows(java.io.IOException::class.java) { Keep.unzip("hello".byteInputStream(), b) }; b.deleteRecursively()
    }
}

class ProseTest {
    private fun flat(s: String) = Paint.prose(s, Upper).let { a -> a.text to a.spanStyles.size }
    @Test fun codeInsideBold() = assertEquals("No bare bools. Next" to 2, flat("**No bare `bool`s.** Next"))
    @Test fun starsInsideCodeAreCode() = assertEquals("bold **p here, *q too" to 3, flat("**bold `**p` here**, `*q` too").let { it.first to it.second })
    @Test fun looseStarsStay() = assertEquals("2 * 3 = 6" to 0, flat("2 * 3 = 6"))
}
