//! LD_PRELOADed into a program being profiled. A timer that runs on CPU time
//! interrupts it, and each time the call stack is appended to $UREDO_PROF.
//! Android gives apps no `perf`, so this is the whole profiler.
#![no_std]
#![crate_type = "cdylib"]
use core::ffi::{c_char, c_int, c_void};
use core::sync::atomic::{AtomicI32, Ordering::Relaxed};
unsafe extern "C" {
    fn getenv(n: *const c_char) -> *const c_char;
    fn open(p: *const c_char, f: c_int, ...) -> c_int;
    fn read(fd: c_int, b: *mut u8, n: usize) -> isize;
    fn write(fd: c_int, b: *const u8, n: usize) -> isize;
    fn close(fd: c_int) -> c_int;
    fn getpid() -> c_int;
    fn sigaction(s: c_int, a: *const Action, o: *mut Action) -> c_int;
    fn setitimer(w: c_int, n: *const [[i64; 2]; 2], o: *mut c_void) -> c_int;
    fn process_vm_readv(p: c_int, l: *const [usize; 2], ln: usize, r: *const [usize; 2], rn: usize, f: usize) -> isize;
}
// bionic's LP64 layout
#[repr(C)] struct Action { flags: c_int, handler: usize, mask: u64, restorer: usize }
static FD: AtomicI32 = AtomicI32::new(-1);

/// Reads our own memory without trusting the address: a bad one is an error, not a crash.
unsafe fn peek(at: u64) -> Option<[u64; 2]> { unsafe {
    let mut v = [0u64; 2];
    (process_vm_readv(getpid(), &[(&raw mut v) as usize, 16], 1, &[at as usize, 16], 1, 0) == 16).then_some(v)
} }

unsafe extern "C" fn tick(_: c_int, _: *mut c_void, ctx: *const u8) { unsafe {
    let reg = |o: usize| ctx.add(o).cast::<u64>().read();
    #[cfg(target_arch = "aarch64")] let (pc, mut fp, sp) = (reg(440), reg(416), reg(432));
    #[cfg(target_arch = "x86_64")] let (pc, mut fp, sp) = (reg(168), reg(120), reg(160));
    let mut s = [0u64; 48]; s[1] = pc; let mut n = 1;
    while n < 46 && fp & 7 == 0 && fp >= sp && fp - sp < 8 << 20 {
        let Some([next, ret]) = peek(fp) else { break };
        if ret == 0 { break }
        n += 1; s[n] = ret;
        if next <= fp { break }
        fp = next;
    }
    s[0] = n as u64;
    write(FD.load(Relaxed), s.as_ptr().cast(), (n + 1) * 8);
} }

extern "C" fn start() { unsafe {
    let p = getenv(c"UREDO_PROF".as_ptr());
    if p.is_null() { return }
    let fd = open(p, 0o2002101, 0o600);           // WRONLY|CREAT|APPEND|CLOEXEC
    if fd < 0 { return }
    // the memory map comes first, ended by a zero, so addresses can be named afterwards
    let m = open(c"/proc/self/maps".as_ptr(), 0x80000); let mut b = [0u8; 4096];
    loop { let n = read(m, b.as_mut_ptr(), 4096); if n <= 0 { break } write(fd, b.as_ptr(), n as usize); }
    close(m); write(fd, [0u8; 1].as_ptr(), 1);
    FD.store(fd, Relaxed);
    let a = Action { flags: 0x10000004, handler: tick as *const () as usize, mask: 0, restorer: 0 };   // SA_SIGINFO|SA_RESTART
    sigaction(27, &a, core::ptr::null_mut());
    setitimer(2, &[[0, 1000]; 2], core::ptr::null_mut());
} }
#[used] #[unsafe(link_section = ".init_array")] static INIT: extern "C" fn() = start;
#[panic_handler] fn panic(_: &core::panic::PanicInfo) -> ! { loop {} }
// It must stay hidden: exported from a preloaded library it would replace the real one in every process, and no panic could unwind.
core::arch::global_asm!(".globl rust_eh_personality", ".hidden rust_eh_personality", "rust_eh_personality:", "ret");
