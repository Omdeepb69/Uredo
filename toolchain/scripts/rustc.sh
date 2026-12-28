#!/system/bin/sh
case " $* " in *" --sysroot"*) ;; *) set -- --sysroot "$UREDO/sysroot" "$@";; esac
exec "$UREDO/tools/rustc" -C linker="$UREDO/tools/ld" -C linker-flavor=ld.lld "$@"
