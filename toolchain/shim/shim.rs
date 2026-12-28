//! LD_PRELOADed into cargo. Android forbids exec of files in app storage, so an
//! exec of such a file is turned into an exec of the system loader with the file
//! as its first argument. Files that may be exec'd are left alone.
#![no_std]
#![crate_type = "cdylib"]
use core::ffi::{c_char, c_int, c_long};
type P = *const c_char;
unsafe extern "C" {
    static environ: *const P;
    fn syscall(n: c_long, ...) -> c_long;
    fn realpath(p: P, out: *mut c_char) -> *mut c_char;
    fn open(p: P, f: c_int, ...) -> c_int;
    fn read(fd: c_int, b: *mut u8, n: usize) -> isize;
    fn close(fd: c_int) -> c_int;
    fn getenv(n: P) -> P;
    fn strlen(p: P) -> usize;
    fn strncmp(a: P, b: P, n: usize) -> c_int;
}
#[cfg(target_arch = "aarch64")] const EXECVE: c_long = 221;
#[cfg(target_arch = "x86_64")] const EXECVE: c_long = 59;

unsafe fn go(path: P, argv: *const P, env: *const P) -> c_int { unsafe {
    let root = getenv(c"UREDO_DATA".as_ptr());
    let mut real = [0 as c_char; 4096];
    if !root.is_null() && !realpath(path, real.as_mut_ptr()).is_null() && strncmp(real.as_ptr(), root, strlen(root)) == 0 {
        let fd = open(real.as_ptr(), 0x80000);
        let mut m = [0u8; 4];
        let n = if fd >= 0 { read(fd, m.as_mut_ptr(), 4) } else { 0 };
        if fd >= 0 { close(fd); }
        if n == 4 && m == *b"\x7fELF" {
            let mut a: [P; 2048] = [core::ptr::null(); 2048];
            a[0] = c"linker64".as_ptr();
            a[1] = real.as_ptr();
            let mut i = 1;
            while !(*argv.add(i)).is_null() && i < 2045 { a[i + 1] = *argv.add(i); i += 1; }
            return syscall(EXECVE, c"/system/bin/linker64".as_ptr(), a.as_ptr(), env) as c_int;
        }
    }
    syscall(EXECVE, path, argv, env) as c_int
} }
#[unsafe(no_mangle)] pub unsafe extern "C" fn execve(p: P, a: *const P, e: *const P) -> c_int { unsafe { go(p, a, e) } }
#[unsafe(no_mangle)] pub unsafe extern "C" fn execv(p: P, a: *const P) -> c_int { unsafe { go(p, a, environ) } }
#[unsafe(no_mangle)] pub unsafe extern "C" fn execvp(p: P, a: *const P) -> c_int { unsafe {
    let n = strlen(p);
    let has = |s: P, n: usize| (0..n).any(|i| *s.add(i) as u8 == b'/');
    if has(p, n) { return go(p, a, environ); }
    let mut path = getenv(c"PATH".as_ptr());
    let mut r = -1;
    while !path.is_null() && *path != 0 {
        let mut b = [0 as c_char; 4096]; let mut k = 0;
        while *path != 0 && *path as u8 != b':' { if k < 3000 { b[k] = *path; k += 1; } path = path.add(1); }
        if *path as u8 == b':' { path = path.add(1); }
        b[k] = b'/' as c_char; k += 1;
        for i in 0..n.min(1000) { b[k + i] = *p.add(i); }
        r = go(b.as_ptr(), a, environ);
    }
    r
} }
#[panic_handler] fn panic(_: &core::panic::PanicInfo) -> ! { loop {} }
// core is built to unwind and names this symbol; nothing here ever unwinds
// It must stay hidden: exported from a preloaded library it would replace the real one in every process, and no panic could unwind.
core::arch::global_asm!(".globl rust_eh_personality", ".hidden rust_eh_personality", "rust_eh_personality:", "ret");
