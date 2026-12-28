//! Runtime that travels with an instrumented program. It owns the global
//! allocator, so it knows exactly which heap blocks are alive, and it holds
//! the address of every named variable, so it can read real memory at each step.
//! Freed blocks are kept (never reused), which keeps looking at them harmless.
#![allow(dead_code, unused, static_mut_refs)]
use std::alloc::{GlobalAlloc, Layout, System};
use std::cell::{Cell, RefCell, UnsafeCell};
use std::fmt::Write as _;
use std::io::Write as _;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering::*};

const MAX_BLOCKS: usize = 16384;
const MAX_STEPS: usize = 500;
const MAX_BYTES: usize = 192 << 20;

#[derive(Clone, Copy)]
struct Blk { a: usize, s: usize, live: bool }
static mut BLK: [Blk; MAX_BLOCKS] = [Blk { a: 0, s: 0, live: false }; MAX_BLOCKS];
static NBLK: AtomicUsize = AtomicUsize::new(0);
static BYTES: AtomicUsize = AtomicUsize::new(0);
static LOCK: AtomicBool = AtomicBool::new(false);
static ON: AtomicBool = AtomicBool::new(false);
static STEPS: AtomicUsize = AtomicUsize::new(0);
static TIDS: AtomicUsize = AtomicUsize::new(0);
static FIDS: AtomicUsize = AtomicUsize::new(1);

thread_local! {
    static QUIET: Cell<u32> = const { Cell::new(0) };
    static TID: Cell<usize> = const { Cell::new(usize::MAX) };
}

fn lock() { while LOCK.compare_exchange_weak(false, true, Acquire, Relaxed).is_err() { std::hint::spin_loop() } }
fn unlock() { LOCK.store(false, Release) }
fn quiet() -> bool { !ON.load(Relaxed) || QUIET.try_with(|q| q.get() > 0).unwrap_or(true) }

pub struct Quiet;
impl Quiet { pub fn new() -> Quiet { let _ = QUIET.try_with(|q| q.set(q.get() + 1)); Quiet } }
impl Drop for Quiet { fn drop(&mut self) { let _ = QUIET.try_with(|q| q.set(q.get() - 1)); } }

pub struct Heap;
#[global_allocator]
static HEAP: Heap = Heap;
unsafe impl GlobalAlloc for Heap {
    unsafe fn alloc(&self, l: Layout) -> *mut u8 {
        let p = System.alloc(l);
        if !quiet() {
            lock();
            let n = NBLK.load(Relaxed);
            if n < MAX_BLOCKS { BLK[n] = Blk { a: p as usize, s: l.size(), live: true }; NBLK.store(n + 1, Relaxed); }
            unlock();
        }
        p
    }
    unsafe fn dealloc(&self, p: *mut u8, l: Layout) {
        let mut known = false;
        lock();
        for i in (0..NBLK.load(Relaxed)).rev() { if BLK[i].a == p as usize { BLK[i].live = false; known = true; break; } }
        unlock();
        // keep the bytes: a slot that was moved out of may still point here
        if known && BYTES.fetch_add(l.size(), Relaxed) < MAX_BYTES { return; }
        System.dealloc(p, l)
    }
}
fn block(a: usize) -> Option<Blk> {
    lock();
    let mut r = None;
    unsafe { for i in (0..NBLK.load(Relaxed)).rev() { let b = BLK[i]; if a >= b.a && a < b.a + b.s.max(1) { r = Some(b); break; } } }
    unlock();
    r
}

// ── writing values ─────────────────────────────────────────────────────────
pub struct W { s: String, heap: Vec<(usize, String)>, depth: u32, budget: u32 }
impl W {
    fn new() -> W { W { s: String::new(), heap: vec![], depth: 0, budget: 160 } }
    fn comma(&mut self) { if !self.s.ends_with(['[', '{', ':']) && !self.s.is_empty() { self.s.push(','); } }
    pub fn open(&mut self, k: &str, n: &str) { let _ = write!(self.s, "{{\"k\":\"{k}\",\"n\":"); esc(&mut self.s, n); self.s.push_str(",\"f\":["); }
    pub fn close(&mut self) { self.s.push_str("]}"); }
    pub fn field<T>(&mut self, n: &str, v: &T) {
        self.comma();
        self.s.push_str("{\"n\":"); esc(&mut self.s, n);
        let _ = write!(self.s, ",\"a\":{},\"s\":{},\"v\":", v as *const T as usize, std::mem::size_of::<T>());
        self.value(v);
        self.s.push('}');
    }
    fn value<T>(&mut self, v: &T) {
        if self.depth > 7 || self.budget == 0 { self.s.push_str("{\"k\":\"?\",\"v\":\"…\"}"); return; }
        self.depth += 1; self.budget -= 1;
        v.look(self);
        self.depth -= 1;
    }
    fn scalar(&mut self, v: &str) { self.s.push_str("{\"k\":\"i\",\"v\":"); esc(&mut self.s, v); self.s.push('}'); }
    fn own(&mut self, n: &str, to: usize, extra: &str) { let _ = write!(self.s, "{{\"k\":\"own\",\"n\":\"{n}\",\"to\":{to}{extra}}}"); }
    fn block(&mut self, a: usize, kind: &str, f: impl FnOnce(&mut W)) {
        if self.heap.iter().any(|h| h.0 == a) { return; }
        let Some(b) = block(a) else { return };
        if b.a != a { return; }
        let i = self.heap.len();
        self.heap.push((a, String::new()));
        let keep = std::mem::take(&mut self.s);
        f(self);
        let body = std::mem::replace(&mut self.s, keep);
        self.heap[i].1 = format!("{{\"a\":{},\"s\":{},\"live\":{},\"y\":\"{kind}\",\"v\":{body}}}", b.a, b.s, b.live as u8);
    }
    fn elems<T>(&mut self, p: *const T, n: usize) {
        self.s.push_str("{\"k\":\"arr\",\"f\":[");
        for i in 0..n.min(24) { unsafe { self.field(&i.to_string(), &*p.add(i)) } }
        let _ = write!(self.s, "],\"len\":{n}}}");
    }
}
fn esc(o: &mut String, s: &str) {
    o.push('"');
    for c in s.chars().take(400) { match c { '"' => o.push_str("\\\""), '\\' => o.push_str("\\\\"), '\n' => o.push_str("\\n"), c if (c as u32) < 32 => { let _ = write!(o, "\\u{:04x}", c as u32); } c => o.push(c) } }
    o.push('"');
}

pub trait Look { fn look(&self, w: &mut W); }
impl<T> Look for T {
    default fn look(&self, w: &mut W) {
        let t = short(std::any::type_name::<T>());
        w.s.push_str("{\"k\":\"?\",\"v\":"); esc(&mut w.s, &t); w.s.push('}');
    }
}
pub fn short(t: &str) -> String {
    let mut o = String::new(); let mut seg = String::new();
    for c in t.chars() {
        if c.is_alphanumeric() || c == '_' { seg.push(c) }
        else if c == ':' { seg.clear() }
        else { o.push_str(&seg); seg.clear(); o.push(c) }
    }
    o.push_str(&seg); o
}
macro_rules! scalars { ($($t:ty)*) => { $(impl Look for $t { fn look(&self, w: &mut W) { let s = format!("{:?}", self); w.scalar(&s) } })* } }
scalars!(i8 i16 i32 i64 i128 isize u8 u16 u32 u64 u128 usize f32 f64 bool char);
impl Look for () { fn look(&self, w: &mut W) { w.scalar("()") } }
scalars!(std::time::Duration std::cmp::Ordering);
impl Look for String { fn look(&self, w: &mut W) {
    let (p, l, c) = (self.as_ptr() as usize, self.len(), self.capacity());
    w.own("String", if c == 0 { 0 } else { p }, &format!(",\"len\":{l},\"cap\":{c}"));
    if c > 0 { w.block(p, "str", |w| { w.s.push_str("{\"k\":\"text\",\"v\":"); esc(&mut w.s, self); w.s.push('}'); }) }
} }
impl<T> Look for Vec<T> { fn look(&self, w: &mut W) {
    let (p, l, c) = (self.as_ptr() as usize, self.len(), self.capacity());
    let c = if std::mem::size_of::<T>() == 0 { 0 } else { c };
    w.own("Vec", if c == 0 { 0 } else { p }, &format!(",\"len\":{l},\"cap\":{c}"));
    if c > 0 { w.block(p, "buf", |w| w.elems(self.as_ptr(), l)) }
} }
trait Peek { fn peek(&self, w: &mut W); }
impl<T: ?Sized> Peek for T { default fn peek(&self, w: &mut W) { let t = short(std::any::type_name::<T>()); w.s.push_str("{\"k\":\"?\",\"v\":"); esc(&mut w.s, &t); w.s.push('}'); } }
impl<T> Peek for T { fn peek(&self, w: &mut W) { w.value(self) } }
impl Peek for str { fn peek(&self, w: &mut W) { w.s.push_str("{\"k\":\"text\",\"v\":"); esc(&mut w.s, self); w.s.push('}'); } }
impl<T> Peek for [T] { fn peek(&self, w: &mut W) { w.elems(self.as_ptr(), self.len()) } }
trait Fat { fn fat(&self) -> String; }
impl<T: ?Sized> Fat for T { default fn fat(&self) -> String { String::new() } }
impl Fat for str { fn fat(&self) -> String { format!(",\"len\":{},\"bytes\":{}", self.len(), self.len()) } }
impl<T> Fat for [T] { fn fat(&self) -> String { format!(",\"len\":{},\"bytes\":{}", self.len(), std::mem::size_of_val(self)) } }

impl<T: ?Sized> Look for Box<T> { fn look(&self, w: &mut W) {
    let p = &**self as *const T as *const u8 as usize;
    let sz = std::mem::size_of_val(&**self);
    w.own("Box", if sz == 0 { 0 } else { p }, &(**self).fat());
    if sz > 0 { w.block(p, "box", |w| (**self).peek(w)) }
} }
macro_rules! rcs { ($($n:literal $m:ident :: $t:ident)*) => { $(impl<T: ?Sized> Look for std::$m::$t<T> { fn look(&self, w: &mut W) {
    let p = std::$m::$t::as_ptr(self) as *const u8 as usize;
    let al = std::mem::align_of_val(&**self).max(8);
    let base = p - 16usize.next_multiple_of(al);
    let (s, k) = (std::$m::$t::strong_count(self), std::$m::$t::weak_count(self));
    w.own($n, base, &format!(",\"strong\":{s},\"weak\":{k}"));
    w.block(base, "rc", |w| { w.open("s", "counted"); w.field("strong", &s); w.field("weak", &k); w.comma();
        let _ = write!(w.s, "{{\"n\":\"value\",\"a\":{p},\"s\":{},\"v\":", std::mem::size_of_val(&**self)); (**self).peek(w); w.s.push('}'); w.close(); })
} })* } }
rcs!("Rc" rc::Rc "Arc" sync::Arc);
impl<T: ?Sized> Look for std::rc::Weak<T> { fn look(&self, w: &mut W) { let _ = write!(w.s, "{{\"k\":\"p\",\"w\":1,\"to\":{}}}", (self.as_ptr() as *const u8 as usize).wrapping_sub(16)); } }
fn refer<T: ?Sized>(t: &T, m: u8, w: &mut W) {
    let p = t as *const T as *const u8 as usize;
    let _ = write!(w.s, "{{\"k\":\"p\",\"m\":{m},\"to\":{p}{},\"v\":", t.fat());
    if w.depth > 3 { w.s.push_str("null") } else { w.depth += 1; let h = w.heap.len(); t.peek(w); w.depth -= 1; }
    w.s.push('}');
}
impl<T: ?Sized> Look for &T { fn look(&self, w: &mut W) { refer(*self, 0, w) } }
impl<T: ?Sized> Look for &mut T { fn look(&self, w: &mut W) { refer(&**self, 1, w) } }
impl<T> Look for *const T { fn look(&self, w: &mut W) { let _ = write!(w.s, "{{\"k\":\"p\",\"raw\":1,\"to\":{}}}", *self as usize); } }
impl<T> Look for *mut T { fn look(&self, w: &mut W) { let _ = write!(w.s, "{{\"k\":\"p\",\"raw\":1,\"m\":1,\"to\":{}}}", *self as usize); } }
impl<T> Look for Option<T> { fn look(&self, w: &mut W) { match self { Some(v) => { w.open("e", "Some"); w.field("0", v); w.close() } None => { w.open("e", "None"); w.close() } } } }
impl<T, E> Look for Result<T, E> { fn look(&self, w: &mut W) { match self { Ok(v) => { w.open("e", "Ok"); w.field("0", v); w.close() } Err(v) => { w.open("e", "Err"); w.field("0", v); w.close() } } } }
impl<T, const N: usize> Look for [T; N] { fn look(&self, w: &mut W) { w.elems(self.as_ptr(), N) } }
macro_rules! tup { ($($n:ident $i:tt),*) => { impl<$($n),*> Look for ($($n,)*) { fn look(&self, w: &mut W) { w.open("s", ""); $(w.field(stringify!($i), &self.$i);)* w.close() } } } }
tup!(A 0); tup!(A 0, B 1); tup!(A 0, B 1, C 2); tup!(A 0, B 1, C 2, D 3);
impl<T> Look for Cell<T> { fn look(&self, w: &mut W) { w.open("s", "Cell"); unsafe { w.field("value", &*self.as_ptr()) } w.close() } }
impl<T> Look for RefCell<T> { fn look(&self, w: &mut W) {
    let st = if self.try_borrow_mut().is_ok() { "free" } else if self.try_borrow().is_ok() { "shared" } else { "exclusive" };
    w.open("s", "RefCell"); w.s.push_str("{\"n\":\"borrow\",\"a\":0,\"s\":8,\"v\":"); w.scalar(st); w.s.push('}');
    unsafe { w.field("value", &*self.as_ptr()) } w.close()
} }
impl<T> Look for std::sync::Mutex<T> { fn look(&self, w: &mut W) {
    w.open("s", "Mutex");
    match self.try_lock() {
        Ok(g) => { w.s.push_str("{\"n\":\"lock\",\"a\":0,\"s\":4,\"v\":"); w.scalar("open"); w.s.push('}'); w.field("value", &*g) }
        Err(_) => { w.s.push_str("{\"n\":\"lock\",\"a\":0,\"s\":4,\"v\":"); w.scalar("held"); w.s.push('}'); }
    } w.close()
} }
macro_rules! atomics { ($($t:ident)*) => { $(impl Look for std::sync::atomic::$t { fn look(&self, w: &mut W) { let s = format!("{:?}", self.load(SeqCst)); w.scalar(&s) } })* } }
atomics!(AtomicUsize AtomicBool AtomicU32 AtomicI32 AtomicU64 AtomicI64);
fn entries<K, V>(w: &mut W, n: &str, it: impl Iterator<Item = (K, V)>) where K: std::ops::Deref, V: std::ops::Deref, K::Target: Sized, V::Target: Sized {
    w.open("map", n);
    for (i, (k, v)) in it.take(16).enumerate() { w.field(&format!("k{i}"), &*k); w.field(&format!("v{i}"), &*v); }
    w.close()
}
impl<K, V, S> Look for std::collections::HashMap<K, V, S> { fn look(&self, w: &mut W) { entries(w, "HashMap", self.iter()) } }
impl<K, V> Look for std::collections::BTreeMap<K, V> { fn look(&self, w: &mut W) { entries(w, "BTreeMap", self.iter()) } }
impl<T> Look for std::collections::VecDeque<T> { fn look(&self, w: &mut W) { w.open("s", "VecDeque"); for (i, v) in self.iter().take(16).enumerate() { w.field(&i.to_string(), v) } w.close() } }
impl<T, S> Look for std::collections::HashSet<T, S> { fn look(&self, w: &mut W) { w.open("s", "HashSet"); for (i, v) in self.iter().take(16).enumerate() { w.field(&i.to_string(), v) } w.close() } }

// ── frames ────────────────────────────────────────────────────────────────
struct Var { n: &'static str, p: usize, s: usize, y: String, f: unsafe fn(usize, &mut W), scope: usize }
struct Frame { id: usize, n: &'static str, t: usize, line: usize, vars: Vec<Var>, last: String, heap: Vec<(usize, String)> }
struct Log { frames: Vec<Frame>, file: Option<std::fs::File>, out: String, scope: usize }
static mut LOG: Log = Log { frames: vec![], file: None, out: String::new(), scope: 0 };
static GATE: std::sync::Mutex<()> = std::sync::Mutex::new(());

fn tid() -> usize { TID.try_with(|t| { if t.get() == usize::MAX { t.set(TIDS.fetch_add(1, Relaxed)) } t.get() }).unwrap_or(0) }
fn gate() -> std::sync::MutexGuard<'static, ()> { GATE.lock().unwrap_or_else(|e| e.into_inner()) }

unsafe fn show<T>(p: usize, w: &mut W) { w.value(&*(p as *const T)) }

fn record(ev: &str, line: usize) {
    let _q = Quiet::new();
    let _g = gate();
    snap(ev, line)
}
fn snap(ev: &str, line: usize) { unsafe {
    let n = STEPS.fetch_add(1, Relaxed);
    if n > MAX_STEPS { return }
    let me = tid();
    if LOG.file.is_none() { LOG.file = std::env::var_os("LENS_OUT").and_then(|p| std::fs::File::create(p).ok()); }
    if n == MAX_STEPS { if let Some(f) = &mut LOG.file { let _ = writeln!(f, "{{\"e\":\"cap\"}}"); } return }
    for f in LOG.frames.iter_mut().filter(|f| f.t == me) {
        let mut w = W::new();
        for (i, v) in f.vars.iter().enumerate() {
            if i > 0 { w.s.push(',') }
            let _ = write!(w.s, "{{\"n\":\"{}\",\"a\":{},\"s\":{},\"y\":", v.n, v.p, v.s); esc(&mut w.s, &v.y); w.s.push_str(",\"v\":");
            w.budget = 160;
            (v.f)(v.p, &mut w); w.s.push('}');
        }
        f.last = w.s; f.heap = w.heap;
    }
    let mut o = format!("{{\"e\":\"{ev}\",\"l\":{line},\"t\":{me},\"o\":"); esc(&mut o, &std::mem::take(&mut LOG.out));
    o.push_str(",\"f\":[");
    for (i, f) in LOG.frames.iter().enumerate() { if i > 0 { o.push(',') } let _ = write!(o, "{{\"fn\":\"{}\",\"id\":{},\"t\":{},\"l\":{},\"v\":[{}]}}", f.n, f.id, f.t, f.line, f.last); }
    o.push_str("],\"h\":[");
    let mut seen = vec![];
    for f in LOG.frames.iter().rev() { for (a, s) in &f.heap { if !seen.contains(a) { if !seen.is_empty() { o.push(',') } seen.push(*a); o.push_str(s) } } }
    o.push_str("]}\n");
    if let Some(f) = &mut LOG.file { let _ = f.write_all(o.as_bytes()); }
} }

pub fn at(line: usize) {
    if STEPS.load(Relaxed) > MAX_STEPS { return }
    { let _g = gate(); unsafe { let me = tid(); if let Some(f) = LOG.frames.iter_mut().rev().find(|f| f.t == me) { f.line = line } } }
    record("at", line)
}
pub fn var<T>(n: &'static str, p: *const T) {
    let _q = Quiet::new(); let _g = gate();
    unsafe { let me = tid(); let sc = LOG.scope; if let Some(f) = LOG.frames.iter_mut().rev().find(|f| f.t == me) {
        f.vars.push(Var { n, p: p as usize, s: std::mem::size_of::<T>(), y: short(std::any::type_name::<T>()), f: show::<T>, scope: sc });
    } }
}
pub struct Guard { id: usize, close: usize }
pub fn enter(n: &'static str, line: usize, close: usize) -> Guard {
    let _q = Quiet::new(); let _g = gate();
    let id = FIDS.fetch_add(1, Relaxed);
    unsafe { LOG.frames.push(Frame { id, n, t: tid(), line, vars: vec![], last: String::new(), heap: vec![] }) }
    ON.store(true, Relaxed);
    Guard { id, close }
}
impl Drop for Guard { fn drop(&mut self) {
    let _q = Quiet::new(); let _g = gate();
    snap("ret", self.close);
    unsafe { LOG.frames.retain(|f| f.id != self.id) }
} }
pub struct Scope { n: usize, line: usize, frame: usize }
pub fn scope(line: usize) -> Scope { let _q = Quiet::new(); let _g = gate(); unsafe {
    let me = tid();
    let (n, id) = LOG.frames.iter().rev().find(|f| f.t == me).map(|f| (f.vars.len(), f.id)).unwrap_or((0, 0));
    Scope { n, line, frame: id }
} }
impl Drop for Scope { fn drop(&mut self) {
    let _q = Quiet::new(); let _g = gate();
    unsafe {
        let many = LOG.frames.iter().find(|f| f.id == self.frame).map(|f| f.vars.len() > self.n).unwrap_or(false);
        if many { snap("end", self.line); }
        if let Some(f) = LOG.frames.iter_mut().find(|f| f.id == self.frame) { f.vars.truncate(self.n) }
    }
} }
pub fn print(a: std::fmt::Arguments, nl: bool, err: bool) {
    let _q = Quiet::new();
    let s = if nl { format!("{a}\n") } else { format!("{a}") };
    if err { let _ = std::io::stderr().write_all(s.as_bytes()); } else { let _ = std::io::stdout().write_all(s.as_bytes()); }
    let _g = gate();
    unsafe { LOG.out.push_str(&s) }
}
macro_rules! println { () => { crate::__lens::print(format_args!(""), true, false) }; ($($a:tt)*) => { crate::__lens::print(format_args!($($a)*), true, false) } }
macro_rules! print { ($($a:tt)*) => { crate::__lens::print(format_args!($($a)*), false, false) } }
macro_rules! eprintln { () => { crate::__lens::print(format_args!(""), true, true) }; ($($a:tt)*) => { crate::__lens::print(format_args!($($a)*), true, true) } }
