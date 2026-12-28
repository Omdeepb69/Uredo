#!/system/bin/sh
# cargo-clippy looks for its driver next to itself, which Android's renamed files break.
[ "$1" = clippy ] && shift
c="$*"; case " $c " in *" -- "*) export CLIPPY_ARGS="$(echo "${c#*-- }" | sed 's/ /__CLIPPY_HACKERY__/g')__CLIPPY_HACKERY__"; set -- ${c%%-- *};; *) export CLIPPY_ARGS="";; esac
export RUSTC_WORKSPACE_WRAPPER="$UREDO/tools/clippy"
exec "$UREDO/bin/cargo" check "$@"
