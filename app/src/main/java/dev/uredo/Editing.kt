package dev.uredo

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** What the editor does for you between keystrokes. Pure functions, so they can be tested off the device. */
object Editing {
    private val pairs = mapOf('(' to ')', '[' to ']', '{' to '}', '"' to '"')

    fun smart(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
        val a = old.text; val b = new.text; val at = new.selection.start
        if (!new.selection.collapsed || !old.selection.collapsed) return new
        if (b.length == a.length + 1 && at > 0 && at == old.selection.start + 1 && a.regionMatches(0, b, 0, at - 1)) {
            val c = b[at - 1]; val next = b.getOrNull(at)
            if (c == '\n') return newline(b, at)
            if (next == c && c in ")]}\"" && a.getOrNull(at - 1) == c) return TextFieldValue(a, TextRange(at))
            if (c == '}' && b.substring(b.lastIndexOf('\n', at - 2) + 1, at - 1).let { it.isNotEmpty() && it.isBlank() }) {
                val line = b.lastIndexOf('\n', at - 2) + 1; val cut = minOf(4, at - 1 - line)
                return TextFieldValue(b.removeRange(at - 1 - cut, at - 1), TextRange(at - cut))
            }
            pairs[c]?.let { close ->
                val okNext = next == null || next.isWhitespace() || next in ")]};,"
                val okPrev = c != '"' || b.getOrNull(at - 2).let { it == null || !(it.isLetterOrDigit() || it == '"' || it == '\\') }
                if (okNext && okPrev) return TextFieldValue(b.substring(0, at) + close + b.substring(at), TextRange(at))
            }
        }
        if (b.length == a.length - 1 && at == old.selection.start - 1 && a.regionMatches(0, b, 0, at)) {
            val gone = a[at]
            if (pairs[gone] != null && b.getOrNull(at) == pairs[gone]) return TextFieldValue(b.removeRange(at, at + 1), TextRange(at))
            val line = b.lastIndexOf('\n', at - 1) + 1; val lead = b.substring(line, at)
            if (gone == ' ' && lead.isNotEmpty() && lead.isBlank()) { val k = lead.length % 4; return TextFieldValue(b.removeRange(at - k, at), TextRange(at - k)) }
        }
        return new
    }

    private fun newline(b: String, at: Int): TextFieldValue {
        val prev = b.substring(b.lastIndexOf('\n', at - 2) + 1, at - 1); val indent = prev.takeWhile { it == ' ' }
        val open = prev.trimEnd().lastOrNull(); val close = pairs[open].takeIf { open in "([{".toList() }
        if (close == null) return TextFieldValue(b.substring(0, at) + indent + b.substring(at), TextRange(at + indent.length))
        val inner = "$indent    "
        return if (b.getOrNull(at) == close) TextFieldValue(b.substring(0, at) + inner + "\n" + indent + b.substring(at), TextRange(at + inner.length))
        else TextFieldValue(b.substring(0, at) + inner + b.substring(at), TextRange(at + inner.length))
    }

    fun insert(v: TextFieldValue, s: String, caret: Int = s.length) = TextFieldValue(v.text.replaceRange(v.selection.min, v.selection.max, s), TextRange(v.selection.min + caret))
    fun comment(v: TextFieldValue): TextFieldValue {
        val from = v.text.lastIndexOf('\n', v.selection.min - 1) + 1; val to = v.text.indexOf('\n', v.selection.max).let { if (it < 0) v.text.length else it }
        val ls = v.text.substring(from, to).lines(); val off = ls.filter { it.isNotBlank() }.all { it.trimStart().startsWith("//") }
        val r = ls.joinToString("\n") { l -> if (l.isBlank()) l else { val i = l.takeWhile { it == ' ' }; if (off) i + l.trimStart().removePrefix("//").removePrefix(" ") else "$i// ${l.trimStart()}" } }
        return TextFieldValue(v.text.replaceRange(from, to, r), TextRange((v.selection.max + r.length - (to - from)).coerceIn(0, v.text.length + r.length - (to - from))))
    }

    data class Pick(val show: String, val insert: String, val caret: Int, val back: Int)
    private fun m(s: String) = s.split(' ').map { if (it.endsWith("()")) it to it.length else if (it.endsWith("(")) "$it)" to it.length else it to it.length }
    private val iter = m("map( filter( collect() enumerate() zip( fold( sum() any( all( find( position( take( skip( rev() chain( flat_map( filter_map( peekable() cloned() copied() for_each( count() max() min() max_by_key( min_by_key( last() next() inspect( take_while( skip_while( step_by( windows( partition(")
    private val byType = mapOf(
        "Vec" to m("push( len() iter() iter_mut() into_iter() pop() get( get_mut( insert( remove( is_empty() contains( extend( sort() sort_by_key( sort_by( dedup() retain( first() last() clear() drain( truncate( swap( join( windows( chunks( split_at( capacity() reserve( to_vec() reverse() binary_search( concat()"),
        "String" to m("push_str( len() as_str() push( chars() trim() is_empty() split( split_whitespace() lines() contains( starts_with( ends_with( replace( to_uppercase() to_lowercase() parse::<>() bytes() as_bytes() find( char_indices() pop() clear() insert( clone() to_string() strip_prefix( split_once( into_bytes() repeat( capacity()"),
        "HashMap" to m("insert( get( get_mut( entry( contains_key( remove( iter() iter_mut() keys() values() values_mut() len() is_empty() retain( into_iter() clear()"),
        "Option" to m("unwrap_or( map( is_some() is_none() and_then( ok_or( unwrap_or_else( unwrap_or_default() as_ref() as_mut() take() replace( filter( expect( unwrap() cloned() copied() get_or_insert_with( insert( zip( or( or_else( ok_or_else( as_deref() is_some_and("),
        "Result" to m("unwrap_or( map( map_err( is_ok() is_err() and_then( ok() err() unwrap_or_else( unwrap_or_default() expect( unwrap() or_else( as_ref()"),
        "Rc" to m("clone() borrow() borrow_mut() as_ref()"), "RefCell" to m("borrow() borrow_mut() try_borrow() try_borrow_mut() into_inner() replace("),
        "Mutex" to m("lock().unwrap() try_lock() into_inner()"), "num" to m("abs() pow( min( max( clamp( to_string() checked_add( wrapping_add( saturating_sub( checked_sub( checked_mul( rem_euclid( is_positive() count_ones() abs_diff( sqrt() powi( round() floor() ceil()"),
        "iter" to iter,
    )
    private val statics = mapOf("String" to m("new() from( with_capacity( from_utf8( from_utf8_lossy("), "Vec" to m("new() with_capacity( from("), "HashMap" to m("new() from( with_capacity("), "HashSet" to m("new() from("), "Box" to m("new( pin("), "Rc" to m("new( clone(& ptr_eq( strong_count(& downgrade(& try_unwrap("), "Arc" to m("new( clone(& strong_count(&"),
        "RefCell" to m("new("), "Cell" to m("new("), "Mutex" to m("new("), "Some" to m(""), "std" to m("collections:: fmt io fs env thread sync:: rc:: cell:: time:: error::Error process mem:: net::"), "thread" to m("spawn(move|| scope(|s| sleep("), "mpsc" to m("channel() sync_channel("), "mem" to m("swap( replace( take( size_of::<>() drop("),
        "i32" to m("MAX MIN from_str_radix("), "u32" to m("MAX from_str_radix("), "u64" to m("MAX"), "usize" to m("MAX"), "f64" to m("MAX MIN consts::PI INFINITY NAN EPSILON"), "fs" to m("read_to_string( write( File::open( create_dir_all( read_dir("), "io" to m("stdin() stdout() Result Error Write Read BufRead BufReader::new("), "env" to m("args() var("), "Duration" to m("from_millis( from_secs("), "Instant" to m("now()"), "collections" to m("HashMap HashSet BTreeMap VecDeque BinaryHeap"))
    private val snippets = listOf("fn" to "fn name() {\n    \n}|3", "for" to "for item in  {\n    \n}|12", "match" to "match value {\n    _ => {}\n}|6", "impl" to "impl Name {\n    \n}|5", "struct" to "struct Name {\n    \n}|7", "enum" to "enum Name {\n    \n}|5", "println" to "println!(\"{}\", );|16", "main" to "fn main() {\n    \n}|16", "test" to "#[test]\nfn name() {\n    assert_eq!(, );\n}|11", "vec" to "vec![]|5", "derive" to "#[derive(Debug, Clone)]|22", "if" to "if  {\n    \n}|3", "assert" to "assert_eq!(, );|11", "format" to "format!(\"{}\", )|14", "eprintln" to "eprintln!(\"\");|11", "while" to "while  {\n    \n}|6", "let" to "let |4", "mod" to "mod tests {\n    use super::*;\n\n    \n}|37")

    private fun kind(type: String): String? = type.trim().removePrefix("&").removePrefix("mut ").trim().let { t -> when {
        t.startsWith("Vec") || t.startsWith("[") -> "Vec"; t.startsWith("String") || t.startsWith("str") -> "String"; t.contains("HashMap") || t.contains("BTreeMap") -> "HashMap"
        t.startsWith("Option") -> "Option"; t.startsWith("Result") || t.startsWith("io::Result") -> "Result"; t.startsWith("Rc") || t.startsWith("Arc<Mutex") && false -> "Rc"; t.contains("Mutex") -> "Mutex"; t.startsWith("RefCell") -> "RefCell"
        t.matches(Regex("[iuf](8|16|32|64|128|size)\\b.*")) -> "num"; else -> null } }
    private fun guess(src: String, name: String): Pair<String?, String?> {
        Regex("\\b$name\\s*:\\s*([^,)=;\\n]+)").find(src)?.groupValues?.get(1)?.let { t -> return kind(t) to t.trim().trimStart('&').removePrefix("mut ").takeWhile { it.isLetterOrDigit() || it == '_' } }
        val e = Regex("let\\s+(?:mut\\s+)?$name\\s*=\\s*([^;\\n]+)").findAll(src).lastOrNull()?.groupValues?.get(1)?.trim() ?: return null to null
        return when { e.startsWith("vec!") || e.startsWith("Vec::") || e.startsWith("[") || e.endsWith("collect::<Vec<_>>()") -> "Vec"; e.startsWith("\"") || e.startsWith("String::") || e.startsWith("format!") || e.endsWith(".to_string()") -> "String"; e.contains("HashMap::") -> "HashMap"; e.startsWith("Some(") || e.endsWith(".pop()") || e.contains(".get(") -> "Option"; e.startsWith("Rc::") -> "Rc"; e.contains("Mutex::new") -> "Mutex"; e.startsWith("RefCell::") -> "RefCell"; e.endsWith("iter()") || e.endsWith("chars()") -> "iter"; e.contains(".parse") -> "Result"; e.matches(Regex("-?\\d[\\d_.]*")) -> "num"; else -> null } to Regex("^([A-Z]\\w*)").find(e)?.groupValues?.get(1)
    }

    fun complete(src: String, at: Int): List<Pick> {
        var s = at; while (s > 0 && (src[s - 1].isLetterOrDigit() || src[s - 1] == '_')) s--
        val word = src.substring(s, at); val lead = src.substring(0, s)
        val lineSoFar = src.substring(src.lastIndexOf('\n', at - 1) + 1, at); if (lineSoFar.contains("//") || lineSoFar.count { it == '"' } % 2 == 1) return emptyList()
        fun from(l: List<Pair<String, Int>>) = l.filter { it.first.isNotEmpty() && it.first.startsWith(word) && it.first != word }.map { (t, c) -> Pick(t.removeSuffix("()").removeSuffix("()").trimEnd('(', ')').ifEmpty { t }, t, c, word.length) }
        if (lead.endsWith(".") && !lead.endsWith("..")) {
            val recv = Regex("([A-Za-z_]\\w*)(\\([^()]*\\))?\\.$").find(lead); val name = recv?.groupValues?.get(1) ?: ""
            if (recv != null && recv.groupValues[2].isNotEmpty() && name in setOf("iter", "into_iter", "iter_mut", "chars", "lines", "map", "filter", "enumerate", "zip", "rev", "take", "skip", "split", "split_whitespace", "bytes", "keys", "values", "chain")) return from(iter).take(14)
            if (recv != null && recv.groupValues[2].isNotEmpty() && name in setOf("get", "pop", "first", "last", "next", "find", "checked_add")) return from(byType["Option"]!!).take(14)
            val (k, own) = if (name == "self") null to Regex("impl(?:<[^>]*>)?\\s+(?:\\w+(?:<[^>]*>)?\\s+for\\s+)?(\\w+)").findAll(lead).lastOrNull()?.groupValues?.get(1) else guess(src, name)
            val mine = ArrayList<Pair<String, Int>>()
            if (own != null) { Regex("struct\\s+$own[^{;]*\\{([^}]*)\\}").find(src)?.groupValues?.get(1)?.let { b -> Regex("(?:pub\\s+)?(\\w+)\\s*:").findAll(b).forEach { mine += it.groupValues[1] to it.groupValues[1].length } }
                Regex("impl(?:<[^>]*>)?\\s+(?:\\w+(?:<[^>]*>)?\\s+for\\s+)?$own\\b").findAll(src).forEach { i -> Regex("fn\\s+(\\w+)\\s*(?:<[^>]*>)?\\(\\s*&?(?:mut\\s+)?self(\\s*,)?").findAll(src.substring(i.range.first, minOf(src.length, src.indexOf("\n}", i.range.first).let { if (it < 0) src.length else it }))).forEach { f -> val n = f.groupValues[1]; mine += "$n()" to n.length + if (f.groupValues[2].isEmpty()) 2 else 1 } } }
            return from(mine + (byType[k] ?: if (own != null) emptyList() else (byType["Vec"]!!.take(6) + byType["String"]!!.take(6) + iter.take(6) + byType["Option"]!!.take(5)).distinct())).distinctBy { it.show }.take(16)
        }
        if (lead.endsWith("::")) { val t = Regex("(\\w+)::$").find(lead)?.groupValues?.get(1) ?: return emptyList()
            val mine = Regex("enum\\s+$t[^{]*\\{([\\s\\S]*?)\\n?\\}").find(src)?.groupValues?.get(1)?.let { b -> Regex("(?:^|,|\\n)\\s*([A-Z]\\w*)(\\()?").findAll(b).map { val n = it.groupValues[1]; if (it.groupValues[2].isEmpty()) n to n.length else "$n()" to n.length + 1 }.toList() } ?: emptyList()
            val fns = Regex("impl(?:<[^>]*>)?\\s+$t\\b").findAll(src).flatMap { i -> Regex("fn\\s+(\\w+)\\s*\\((?!\\s*&?(?:mut\\s+)?self)(\\))?").findAll(src.substring(i.range.first, minOf(src.length, src.indexOf("\n}", i.range.first).let { if (it < 0) src.length else it }))) }.map { val n = it.groupValues[1]; "$n()" to n.length + if (it.groupValues[2].isEmpty()) 1 else 2 }.toList()
            return from(mine + fns + (statics[t] ?: emptyList())).take(14) }
        if (word.isEmpty()) return emptyList()
        val sn = snippets.filter { it.first.startsWith(word) }.map { (k, t) -> val (b, c) = t.split('|').let { it[0] to it[1].toInt() }; val ind = lineSoFar.takeWhile { it == ' ' }; Pick("$k …", b.replace("\n", "\n$ind"), c, word.length) }
        val known = Paint.keys + listOf("String", "Vec", "Option", "Result", "Some", "None", "Ok", "Err", "HashMap", "Box", "Self", "mut", "usize", "i32", "u32", "u64", "i64", "u8", "f64", "bool", "char", "str", "Debug", "Clone", "Copy", "PartialEq", "Default", "Iterator", "Display")
        val here = Regex("[A-Za-z_]\\w{2,}").findAll(src).filter { it.range.first != s }.map { it.value }.toList().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return (sn + (here + known).distinct().filter { it.startsWith(word) && it != word }.map { Pick(it, it, it.length, word.length) }).distinctBy { it.show }.take(14)
    }
    fun accept(v: TextFieldValue, p: Pick): TextFieldValue { val at = v.selection.start; val s = at - p.back; return TextFieldValue(v.text.replaceRange(s, at, p.insert), TextRange(s + p.caret.coerceAtMost(p.insert.length))) }
}
