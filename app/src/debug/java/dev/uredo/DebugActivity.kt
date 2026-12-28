package dev.uredo

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.*
import java.io.File

/**
 * Only in debug builds. Opens the app at a given place, or proves the course on this very device:
 *   am start -n dev.uredo/.DebugActivity -e go bo-3
 *   am start -n dev.uredo/.DebugActivity -e prove 0/1     results land in files/prove.txt
 */
class DebugActivity : Activity() {
    override fun onCreate(s: Bundle?) { super.onCreate(s); val app = (application as App).uredo; app.learner.opened = true
        intent.getStringExtra("prove")?.let { prove(app, it.substringBefore('/').toInt(), it.substringAfter('/').toInt()) }
        intent.getStringExtra("go")?.let { g -> when { g == "bench" -> app.tab(Screen.Bench); g == "recall" -> app.tab(Screen.Recall); g == "atlas" -> app.tab(Screen.Atlas); g == "leaf" -> app.home(); g == "fresh" -> { app.learner.restore("{}"); app.home() }; g == "notices" -> app.go(Screen.Notices)
            g == "drill" -> { app.home(); app.go(Screen.Drill) }; g.startsWith("night:") -> { app.learner.night = g.drop(6).toInt(); app.learner.save() }; g.startsWith("build:") -> { app.home(); app.go(Screen.Build(g.drop(6))) }; g.contains('.') -> { app.home(); app.go(Screen.Task(g)) }
            g.startsWith("know:") -> { app.course.lessons.take(g.drop(5).toInt()).forEachIndexed { i, l -> l.beats.filter { it.recallable }.forEach { b -> repeat(1 + (i * 7 + b.id.length) % 3) { app.learner.answered(b.skill, b.id, (i + b.id.hashCode()) % 5 != 0) } }; app.learner.finish(l) }; app.home() }
            else -> app.course.lesson[g]?.let { app.home(); app.go(Screen.Lesson(g)) } } }
        startActivity(Intent(this, MainActivity::class.java)); finish() }

    private fun prove(app: Uredo, k: Int, n: Int) = app.scope.launch(Dispatchers.Default) { val log = File(app.ctx.filesDir, "prove$k.txt").apply { writeText("") }; val dir = File(app.engine.work, "prove$k")
        val all = (app.course.lessons.flatMap { it.beats } + app.course.builds.flatMap { it.stages }).filter { it.solution.isNotEmpty() }; var bad = 0
        while (app.installed != null) delay(200)
        all.filterIndexed { i, _ -> i % n == k }.forEach { b -> val t = System.nanoTime()
            val (built, checks) = if (b.tests.isNotEmpty()) app.engine.checks(b.solution, b.tests, dir) else { val r = app.engine.build(b.solution, dir); val x = r.binary?.let { app.engine.exec(app.engine.runCommand(it), dir, stdin = b.j.optString("stdin"), seconds = 10) }; r to listOf(Check("output", x?.out?.trim() == b.out.trim(), x.toString())) }
            val ok = checks.isNotEmpty() && checks.all { it.ok }; if (!ok) bad++
            log.appendText("${if (ok) "ok  " else "FAIL"} ${b.id} ${(System.nanoTime() - t) / 1_000_000} ms${if (ok) "" else "\n" + (built.errors.firstOrNull()?.rendered ?: built.raw) + checks.filter { !it.ok }.joinToString("\n") { "${it.name}: ${it.why}" }.take(1500)}\n") }
        // The preloaded shim must not get in the way of panics, in rustc or in tests.
        if (k == 0) { val p = File(dir, "cargo").apply { deleteRecursively() }; File(p, "src").mkdirs(); File(p, "Cargo.toml").writeText("[package]\nname = \"probe\"\nversion = \"0.1.0\"\nedition = \"2024\"\n"); val lib = File(p, "src/lib.rs"); val pre = mapOf("LD_PRELOAD" to "${app.engine.root}/lib/libshim.so")
            suspend fun probe(name: String, src: String, good: (Ran) -> Boolean) { lib.writeText(src); val r = app.engine.exec(listOf("${app.engine.root}/bin/cargo", "test"), p, pre, seconds = 90); val ok = good(r); if (!ok) bad++; log.appendText("${if (ok) "ok  " else "FAIL"} cargo: $name${if (ok) "" else "\n${r.exit}\n${r.out}\n${r.err}"}\n") }
            probe("a compile error ends cleanly", "pub fn f() -> i32 { \"a\" }") { it.exit != 0 && "E0308" in it.err && "fatal runtime" !in it.err }
            probe("panics unwind", "/// ```\n/// assert_eq!(probe::f(), 4);\n/// ```\npub fn f() -> i32 { 4 }\n#[test] #[should_panic] fn a() { panic!() }\n#[test] fn b() { assert!(std::panic::catch_unwind(|| panic!()).is_err()) }") { it.exit == 0 && "2 passed" in it.out && "1 passed" in it.out }
            probe("a failing test is reported", "#[test] fn a() { assert_eq!(1, 2) }\n#[test] fn b() {}") { it.exit != 0 && "1 passed; 1 failed" in it.out } }
        log.appendText("END $bad failed\n") }
}
