#!/system/bin/sh
# For doc tests rustdoc looks for rustc two folders above its own library, which on Android is
# inside the installed app and can't hold one. Naming the compiler needs an unstable flag.
for a in "$@"; do [ "$a" = --test ] && { export RUSTC_BOOTSTRAP=1; set -- "$@" -Zunstable-options --test-builder "$UREDO/bin/rustc"; break; }; done
exec "$UREDO/tools/rustdoc-bin" "$@"
