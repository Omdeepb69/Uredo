#!/system/bin/sh
# rustc hands us bare ld arguments; add what the NDK's clang driver would add.
[ "$1" = -flavor ] && shift 2
S=$UREDO/sysroot/link
for a in "$@"; do case "$a" in -shared|--shared) exec "$UREDO/tools/ld.lld" -z max-page-size=16384 -L"$S" -L/system/lib64 "$S/crtbegin_so.o" "$@" "$S/libunwind.a" "$S/libclang_rt.builtins.a" -lc -lm -ldl "$S/crtend_so.o";; esac; done
exec "$UREDO/tools/ld.lld" -dynamic-linker /system/bin/linker64 -z max-page-size=16384 -L"$S" -L/system/lib64 "$S/crtbegin_dynamic.o" "$@" "$S/libunwind.a" "$S/libclang_rt.builtins.a" -lc -lm -ldl "$S/crtend_android.o"
