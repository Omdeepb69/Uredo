package dev.uredo

import android.app.Application
import android.os.Bundle
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import java.io.File

sealed class Screen { object Leaf : Screen(); object Recall : Screen(); object Bench : Screen(); object Atlas : Screen()
    data class Lesson(val id: String) : Screen(); data class Task(val id: String) : Screen(); data class Build(val id: String) : Screen(); object Drill : Screen(); object Notices : Screen() }

/** Everything that outlives a screen. */
class Uredo(val ctx: Application) {
    val engine = Engine(ctx); val course = Course(ctx); val learner = Learner(File(ctx.filesDir, "learner.json")); val bench = Bench(this)
    val stack = mutableStateListOf<Screen>(Screen.Leaf); var installed by mutableStateOf<Float?>(if (engine.ready) null else 0f); var fault by mutableStateOf<String?>(null)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main); var hide: () -> Unit = {}
    fun go(s: Screen) { stack += s }
    fun swap(s: Screen) { stack[stack.lastIndex] = s }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun home() { stack.clear(); stack += Screen.Leaf; learner.tick() }
    fun tab(s: Screen) { hide(); stack.clear(); stack += Screen.Leaf; if (s != Screen.Leaf) stack += s; learner.tick() }
    fun hideKeys() = hide()
    fun toast(s: String) = Toast.makeText(ctx, s.replace("`", ""), Toast.LENGTH_LONG).show()
    fun beat(id: String): Beat? = course.beats[id] ?: course.builds.flatMap { it.stages }.firstOrNull { it.id == id }
    fun toBench(src: String) { bench.scratch(src); go(Screen.Bench) }
    fun install() { scope.launch { fault = null; runCatching { withContext(Dispatchers.IO) { var last = 0f; engine.install { p -> if (p - last > .01f) { last = p; scope.launch { if (installed != null) installed = p } } } } }.onFailure { fault = it.message ?: it.toString() }.onSuccess { installed = null } } }
    private val snippet = File(engine.work, "snippet")
    suspend fun runSnippet(src: String): Pair<Boolean, String> { val b = engine.build(src, snippet, "snippet")
        if (b.binary == null) return false to (b.errors.firstOrNull()?.rendered ?: b.raw.ifEmpty { "rustc did not start" })
        val r = engine.exec(engine.runCommand(b.binary), snippet, seconds = 10); return (r.exit == 0 && !r.timedOut) to (r.out + (if (r.err.isNotBlank()) "\n${r.err}" else "") + if (r.timedOut) "\n(stopped after 10 seconds)" else "").trim() }
}
class App : Application() { val uredo by lazy { Uredo(this) } }

class MainActivity : ComponentActivity() {
    override fun onCreate(s: Bundle?) { super.onCreate(s); val app = (application as App).uredo; if (app.installed != null) app.install()
        setContent { Leaf(app.learner.night) { val c = side
            LaunchedEffect(c.dark, app.stack.last()) { val st = if (c.dark || app.stack.last() == Screen.Bench) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0); enableEdgeToEdge(st, st) }
            val f = LocalFocusManager.current; val k = LocalSoftwareKeyboardController.current; app.hide = { f.clearFocus(); k?.hide() }
            CompositionLocalProvider(LocalDensity provides LocalDensity.current.let { Density(it.density, it.fontScale.coerceAtMost(1.6f)) }) { Root(app) } } } }
    override fun onStop() { super.onStop(); (application as App).uredo.run { learner.save(); bench.save() } }
}

@Composable fun Root(app: Uredo) { val c = side; val here = app.stack.last(); val tabbed = here == Screen.Leaf || here == Screen.Recall || here == Screen.Atlas || here == Screen.Bench
    BackHandler(app.stack.size > 1) { app.back() }
    Box(Modifier.fillMaxSize().background(c.ground)) {
        if (!app.learner.opened) { Welcome(app); return@Box }
        // The camera and the navigation buttons can sit at the sides; the screens themselves deal with top and bottom.
        Column(Modifier.fillMaxSize().background(if (here == Screen.Bench) Under.ground else c.ground).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            AnimatedContent(here, Modifier.weight(1f), transitionSpec = { val into = targetState is Screen.Lesson || targetState is Screen.Task || targetState is Screen.Build || targetState == Screen.Drill
                if (into) (fadeIn(tween(260)) + slideInVertically(tween(320, easing = LinearOutSlowInEasing)) { it / 9 }) togetherWith fadeOut(tween(160)) else fadeIn(tween(240)) togetherWith (fadeOut(tween(160))) }, label = "screen") { s -> when (s) {
                Screen.Leaf -> LeafScreen(app); Screen.Recall -> RecallScreen(app); Screen.Atlas -> AtlasScreen(app); Screen.Bench -> BenchScreen(app); Screen.Drill -> DrillScreen(app); Screen.Notices -> NoticesScreen(app)
                is Screen.Lesson -> app.course.lesson[s.id]?.let { LessonScreen(app, it) }; is Screen.Task -> app.beat(s.id)?.let { TaskScreen(app, it) }; is Screen.Build -> app.course.builds.firstOrNull { it.id == s.id }?.let { BuildScreen(app, it) } } }
            if (tabbed && !WindowInsets.isImeVisible2()) CompositionLocalProvider(LocalSide provides if (here == Screen.Bench) Under else c) { val c = side; Row(Modifier.fillMaxWidth().background(c.raised).navigationBarsPadding().height(56.dp)) { listOf("Leaf" to Screen.Leaf, "Recall" to Screen.Recall, "Bench" to Screen.Bench, "Atlas" to Screen.Atlas).forEach { (n, s) -> val on = s == here
                Box(Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { app.tab(s) }.semantics { selected = on }.drawBehind { if (on) drawCircle(c.spore, 3.5.dp.toPx(), Offset(size.width / 2, size.height - 9.dp.toPx())) }, Alignment.Center) { BasicText(n, style = androidx.compose.ui.text.TextStyle(fontFamily = Type.word(if (on) .72f else .22f), fontSize = 18.sp, color = if (on) c.ink else c.quiet)) } } } }
        }
        app.fault?.let { Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(c.raised).padding(20.dp).navigationBarsPadding()) { Prose("**The Rust toolchain could not be unpacked.** $it"); Prose("It needs about 150 MB of free storage. Free some up and try again.", body(15.sp, c.quiet)); Plate("Try again") { app.install() } } }
    }
}
@Composable fun WindowInsets.Companion.isImeVisible2() = ime.getBottom(LocalDensity.current) > 0
