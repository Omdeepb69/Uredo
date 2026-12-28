package dev.uredo

import android.content.Context
import android.system.Os
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.tukaani.xz.XZInputStream
import java.io.*
import java.util.concurrent.TimeUnit

/** One message from rustc, with everything the teacher needs to retell it. */
data class Span(val file: String, val line: Int, val col: Int, val endLine: Int, val endCol: Int, val label: String?, val primary: Boolean, val fix: String?)
data class Diag(val level: String, val code: String?, val message: String, val spans: List<Span>, val notes: List<Pair<String, String>>, val fixes: List<Pair<String, Span?>>, val rendered: String) {
    val isError get() = level.startsWith("error")
    val at get() = spans.firstOrNull { it.primary } ?: spans.firstOrNull()
}
data class Built(val ok: Boolean, val diags: List<Diag>, val binary: File?, val millis: Long, val raw: String = "") {
    val errors get() = diags.filter { it.isError }
}
data class Ran(val exit: Int, val out: String, val err: String, val timedOut: Boolean, val millis: Long)
data class Check(val name: String, val ok: Boolean, val why: String)

/**
 * Runs the real Rust toolchain that ships inside the APK.
 *
 * Executables live in the native library directory, the only place Android lets an app exec from.
 * [root] is a tree of links to them, laid out the way rustc and cargo expect. Programs the learner
 * builds land in app storage, which may not be exec'd, so they are started through the system loader.
 */
class Engine(private val ctx: Context) {
    val root = File(ctx.filesDir, "rust")
    val home = File(ctx.filesDir, "home").apply { mkdirs() }
    val work = File(ctx.cacheDir, "work").apply { mkdirs() }
    private val libs = ctx.applicationInfo.nativeLibraryDir
    private val stamp = File(root, "stamp")
    private val want get() = "$libs ${ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime}"

    val bundled get() = File(libs, "librustc_exe.so").exists()
    val ready get() = stamp.exists() && stamp.readText() == want

    fun install(progress: (Float) -> Unit) {
        if (ready) return
        val std = File(root, "sysroot/.done")
        val size = ctx.assets.openFd("sysroot.tar.xz").use { it.length }
        if (!std.exists() || std.readText() != "$size") {
            root.deleteRecursively(); root.mkdirs()
            val counted = object : FilterInputStream(ctx.assets.open("sysroot.tar.xz")) {
                var n = 0L
                override fun read(b: ByteArray, o: Int, l: Int) = super.read(b, o, l).also { if (it > 0) { n += it; progress(n / size.toFloat()) } }
            }
            BufferedInputStream(XZInputStream(BufferedInputStream(counted, 1 shl 16)), 1 shl 16).use { untar(it, File(root, "sysroot")) }
            std.writeText("$size")
        }
        ctx.assets.open("links.txt").bufferedReader().forEachLine { l ->
            val (name, target) = l.split(' ')
            val f = File(root, name); f.parentFile!!.mkdirs(); f.delete()
            Os.symlink("$libs/$target", f.path)
        }
        ctx.assets.open("lens_rt.rs").use { i -> File(root, "lens_rt.rs").outputStream().use { i.copyTo(it) } }
        val cargo = File(home, ".cargo").apply { mkdirs() }
        File(cargo, "config.toml").writeText(
            "[source.crates-io]\nreplace-with = \"shelf\"\n[source.shelf]\ndirectory = \"$root/sysroot/shelf\"\n[net]\noffline = true\n[term]\nprogress.when = \"never\"\n")
        stamp.writeText(want)
    }

    private fun untar(i: InputStream, to: File) {
        val h = ByteArray(512); val din = DataInputStream(i); var longName: String? = null
        while (true) {
            try { din.readFully(h) } catch (_: EOFException) { break }
            if (h[0].toInt() == 0) break
            fun str(o: Int, n: Int) = String(h, o, n).substringBefore('\u0000')
            var name = longName ?: (str(345, 155).let { if (it.isEmpty()) "" else "$it/" } + str(0, 100)); longName = null
            val size = str(124, 12).trim().ifEmpty { "0" }.toLong(8)
            val pad = ((512 - size % 512) % 512).toInt()
            when (h[156].toInt().toChar()) {
                'L' -> { val b = ByteArray(size.toInt()); din.readFully(b); longName = String(b).trimEnd('\u0000') }
                '5' -> File(to, name).mkdirs()
                '0', '\u0000' -> {
                    val f = File(to, name.removePrefix("./")); check(f.canonicalPath.startsWith(to.canonicalPath)); f.parentFile!!.mkdirs()
                    f.outputStream().buffered(1 shl 16).use { o -> val b = ByteArray(1 shl 16); var left = size; while (left > 0) { val n = din.read(b, 0, minOf(left, b.size.toLong()).toInt()); if (n < 0) throw EOFException(); o.write(b, 0, n); left -= n } }
                }
                else -> din.skipBytes(size.toInt())
            }
            var p = pad; while (p > 0) p -= din.skipBytes(p)
        }
    }

    fun env(): Map<String, String> {
        val tgt = if (libs.contains("x86")) "X86_64" else "AARCH64"
        val data = File(ctx.applicationInfo.dataDir).canonicalPath
        return mapOf(
            "UREDO" to root.path, "UREDO_DATA" to data, "HOME" to home.path, "CARGO_HOME" to "$home/.cargo", "TMPDIR" to ctx.cacheDir.path,
            "PATH" to "$root/bin:/system/bin", "LD_LIBRARY_PATH" to "$root/lib", "RUSTC" to "$root/bin/rustc", "RUSTDOC" to "$root/tools/rustdoc",
            "RUSTFMT" to "$root/bin/rustfmt", "CARGO_TARGET_${tgt}_LINUX_ANDROID_RUNNER" to "$root/tools/run", "RUSTDOCFLAGS" to "--sysroot $root/sysroot",
            "CARGO_NET_OFFLINE" to "true", "CARGO_INCREMENTAL" to "0", "CARGO_PROFILE_DEV_DEBUG" to "line-tables-only", "RUST_BACKTRACE" to "0", "UREDO_EXEC" to "/system/bin/linker64", "TERM" to "xterm-256color",
        )
    }

    fun process(cmd: List<String>, dir: File, extra: Map<String, String> = emptyMap(), merge: Boolean = false): Process =
        ProcessBuilder(cmd).directory(dir).redirectErrorStream(merge).apply { environment().putAll(env()); environment().putAll(extra) }.start()

    private fun gulp(s: InputStream, cap: Int = 400_000): StringBuilder {
        val sb = StringBuilder()
        val r = s.bufferedReader(); val b = CharArray(8192)
        try { while (true) { val n = r.read(b); if (n < 0) break; synchronized(sb) { if (sb.length < cap) sb.append(b, 0, n) } } } catch (_: IOException) {}
        return sb
    }

    suspend fun exec(cmd: List<String>, dir: File, extra: Map<String, String> = emptyMap(), stdin: String? = null, seconds: Long = 60): Ran = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        val p = process(cmd, dir, extra)
        try {
            coroutineScope {
                val o = async { gulp(p.inputStream) }; val e = async { gulp(p.errorStream) }
                launch { try { p.outputStream.use { if (stdin != null) it.write(stdin.toByteArray()) } } catch (_: IOException) {} }
                val done = runInterruptible { p.waitFor(seconds, TimeUnit.SECONDS) }
                if (!done) p.destroyForcibly()
                val out = o.await().toString(); val err = e.await().toString()
                Ran(if (done) p.exitValue() else -1, out, err, !done, (System.nanoTime() - t0) / 1_000_000)
            }
        } finally { p.destroyForcibly() }
    }

    fun runCommand(bin: File) = listOf("/system/bin/linker64", bin.canonicalPath)

    /** Compile one file with rustc directly. The quickest path, used by lessons and live checking. */
    suspend fun build(src: String, dir: File, name: String = "main", test: Boolean = false, checkOnly: Boolean = false, release: Boolean = false): Built {
        dir.mkdirs(); val f = File(dir, "$name.rs"); f.writeText(src)
        val out = File(dir, if (checkOnly) "$name.rmeta" else name); if (!checkOnly) out.delete()
        val cmd = mutableListOf("$root/bin/rustc", "--edition=2024", "--error-format=json", "--crate-name=$name", "-Cdebuginfo=0", "-o", out.path)
        if (release) cmd += "-Copt-level=3"
        if (test) cmd += "--test"
        if (checkOnly) cmd += "--emit=metadata"
        cmd += f.path
        val r = exec(cmd, dir)
        val d = Diagnostics.parse(r.err)
        return Built(r.exit == 0, d, out.takeIf { it.exists() && !checkOnly }, r.millis, if (r.exit != 0 && d.none { it.isError }) r.err else "")
    }

    /** Build a cargo project. */
    suspend fun cargo(dir: File, verb: String, release: Boolean = false, args: List<String> = emptyList()): Built {
        val r = exec(listOf("$root/bin/cargo", verb, "--message-format=json") + (if (release) listOf("--release") else emptyList()) + args, dir, mapOf("LD_PRELOAD" to "$root/lib/libshim.so"), seconds = 600)
        return built(r)
    }
    private fun built(r: Ran): Built {
        val d = ArrayList<Diag>(); var bin: File? = null
        r.out.lineSequence().filter { it.startsWith("{") }.forEach { l ->
            val j = runCatching { JSONObject(l) }.getOrNull() ?: return@forEach
            when (j.optString("reason")) {
                "compiler-message" -> Diagnostics.one(j.getJSONObject("message"))?.let(d::add)
                "compiler-artifact" -> j.optString("executable").takeIf { it.isNotEmpty() && it != "null" }?.let { bin = File(it) }
            }
        }
        return Built(r.exit == 0, d.distinctBy { it.rendered }, bin, r.millis, if (r.exit != 0 && d.none { it.isError }) r.err else "")
    }

    /** Which of the project's own lines the time goes to. Samples the real, optimised program about 250 times a second. */
    suspend fun profile(dir: File, seconds: Long = 12): Pair<Built, Result<Profile>?> {
        val target = File(dir, "target/profile").path
        val r = exec(listOf("$root/bin/cargo", "build", "--release", "--message-format=json", "--target-dir", target), dir, mapOf("LD_PRELOAD" to "$root/lib/libshim.so", "RUSTFLAGS" to "-Cforce-frame-pointers=yes", "CARGO_PROFILE_RELEASE_DEBUG" to "line-tables-only", "CARGO_PROFILE_RELEASE_STRIP" to "false"), seconds = 600)
        val b = built(r); if (!b.ok || b.binary == null) return b to null
        return b to runCatching {
            val f = File(work, "samples").apply { delete() }
            val ran = exec(runCommand(b.binary), dir, mapOf("LD_PRELOAD" to "$root/lib/libprof.so", "UREDO_PROF" to f.path), seconds = seconds)
            if (!f.exists()) error("The program could not be sampled.")
            val x = exec(listOf("$root/bin/lens", "prof", b.binary.path, f.path, dir.canonicalPath), dir); f.delete()
            if (x.exit != 0) error(x.err.trim())
            var total = 0; var other = 0; val hot = ArrayList<Hot>()
            x.out.lines().forEach { l -> val p = l.split('\t'); when { p[0] == "total" -> total = p[1].toInt(); p[0] == "other" -> other = p[1].toInt(); p.size == 5 -> hot += Hot(p[2], p[3].toInt(), p[4], p[0].toInt(), p[1].toInt()) } }
            Profile(total, other, hot, ran.millis, ran.timedOut)
        }
    }

    /** The project's code after every macro has done its work. */
    suspend fun expand(dir: File): Ran = exec(listOf("$root/bin/cargo", "rustc", "--quiet", "--profile", "check", "--", "-Zunpretty=expanded"), dir, mapOf("LD_PRELOAD" to "$root/lib/libshim.so", "RUSTC_BOOTSTRAP" to "1"), seconds = 300)

    suspend fun explain(code: String): String = exec(listOf("$root/bin/rustc", "--explain", code), work).out

    suspend fun format(src: String): String? = exec(listOf("$root/bin/rustfmt", "--edition", "2024", "--emit", "stdout"), work, stdin = src).let { if (it.exit == 0 && it.out.isNotBlank()) it.out else null }

    /** Run the learner's program under the lens and hand back what its memory did. */
    suspend fun lens(src: String, stdin: String? = null): Result<Trace> = runCatching {
        val dir = File(work, "lens").apply { mkdirs() }
        val i = File(dir, "in.rs").apply { writeText(src) }; val o = File(dir, "lensed.rs"); val t = File(dir, "trace").apply { delete() }
        val a = exec(listOf("$root/bin/lens", i.path, o.path, "--root", "$root/lens_rt.rs"), dir)
        if (a.exit != 0) error("The lens could not read this file: ${a.err.take(200)}")
        val b = exec(listOf("$root/bin/rustc", "--edition=2024", "-Awarnings", "-Zcrate-attr=feature(specialization)", "-Cdebuginfo=0", "-o", "$dir/lensed", o.path), dir, mapOf("RUSTC_BOOTSTRAP" to "1"))
        if (b.exit != 0) error("This program uses something the lens cannot follow yet. It still runs normally.")
        exec(runCommand(File(dir, "lensed")), dir, mapOf("LENS_OUT" to t.path), stdin, 10)
        if (!t.exists()) error("The program ended before the lens could see anything.")
        Trace.parse(src, t.readLines())
    }

    /** Compile [src] with [tests] attached and report each check by name. */
    suspend fun checks(src: String, tests: String, dir: File): Pair<Built, List<Check>> {
        val b = build("$src\n#[cfg(test)]\nmod check {\n#[allow(unused_imports)] use super::*;\n$tests\n}\n", dir, "exam", test = true)
        if (!b.ok || b.binary == null) return b to emptyList()
        val r = exec(runCommand(b.binary) + listOf("--test-threads=1"), dir, seconds = 15)
        return b to parseTests(r)
    }

    companion object {
        fun parseTests(r: Ran): List<Check> {
            val why = HashMap<String, String>()
            Regex("---- (\\S+) stdout ----\\n([\\s\\S]*?)(?=\\n---- |\\nfailures:|\\z)").findAll(r.out).forEach { m ->
                why[m.groupValues[1]] = m.groupValues[2].lines().filterNot { it.startsWith("note:") || it.isBlank() || it.startsWith("thread '") }.joinToString("\n").trim()
            }
            val l = Regex("^test (\\S+)(?: - should panic)? \\.\\.\\. (.*)$", RegexOption.MULTILINE).findAll(r.out).map { m ->
                val ok = m.groupValues[2].trim().endsWith("ok") || Regex("^test ${Regex.escape(m.groupValues[1])}.*\\n(?:(?!test ).*\\n)*ok$", RegexOption.MULTILINE).containsMatchIn(r.out)
                Check(m.groupValues[1].substringAfter("::").replace('_', ' '), ok, why[m.groupValues[1]] ?: "")
            }.toMutableList()
            if (r.timedOut) l += Check("finishes in time", false, "Still running after 15 seconds. Look for a loop that never ends or a lock that is never released.")
            else if (r.exit != 0 && l.none { !it.ok }) l += Check("runs to the end", false, (r.err + r.out).trim().takeLast(400))
            return l
        }
    }
}

object Diagnostics {
    fun parse(text: String) = text.lineSequence().filter { it.startsWith("{") }.mapNotNull { l -> runCatching { one(JSONObject(l)) }.getOrNull() }.toList()
    private inline fun <T> JSONArray?.each(f: (JSONObject) -> T): List<T> = if (this == null) emptyList() else (0 until length()).map { f(getJSONObject(it)) }
    private fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k).ifEmpty { null }
    private fun span(s: JSONObject) = Span(s.optString("file_name"), s.optInt("line_start"), s.optInt("column_start"), s.optInt("line_end"), s.optInt("column_end"), s.str("label"), s.optBoolean("is_primary"), s.str("suggested_replacement"))
    fun one(j: JSONObject): Diag? {
        val level = j.optString("level"); val msg = j.optString("message")
        if (level == "failure-note" || msg.startsWith("aborting due to") || msg.matches(Regex("\\d+ warnings? emitted"))) return null
        val kids = j.optJSONArray("children").each { it }
        return Diag(level, j.optJSONObject("code")?.str("code"), msg, j.optJSONArray("spans").each(::span),
            kids.filter { c -> c.optJSONArray("spans").each(::span).none { it.fix != null } }.map { it.optString("level") to it.optString("message") },
            kids.mapNotNull { c -> val s = c.optJSONArray("spans").each(::span).firstOrNull { it.fix != null }; if (s != null) c.optString("message") to s else null },
            j.optString("rendered"))
    }
}

/** One source line and how often it was found running: [own] as the nearest line of ours, [all] anywhere on the stack. */
data class Hot(val file: String, val line: Int, val name: String, val own: Int, val all: Int)
data class Profile(val total: Int, val other: Int, val hot: List<Hot>, val millis: Long, val cut: Boolean)
