#!/system/bin/sh
# Android will not exec a file from app storage, but its own loader will load one.
p=$1; shift; case "$p" in /*) ;; *) p="$PWD/$p";; esac
exec /system/bin/linker64 "$p" "$@"
