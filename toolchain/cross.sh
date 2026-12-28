#!/bin/bash
# Cross-compile the lens and the exec shim. usage: cross.sh <arch> <stagedir> <stubdir>
set -e; A=$1; S=$2; B=$3/$A; H=$(cd "$(dirname "$0")" && pwd); T=$A-linux-android; mkdir -p $B
LLD=$(find $(rustc --print sysroot) -name rust-lld | head -1)
# libc/libm/libdl stubs: only names matter to the linker
for l in libc libm libdl; do
  { echo '#![no_std]
#![no_main]
core::arch::global_asm!("'; readelf -W --dyn-syms $3/$l.real.so | sed 's,<OS specific>: 10,FUNC,;s,<processor specific>: [0-9]*,FUNC,' | awk '$7!="UND" && $5!="LOCAL" && NR>3{split($8,a,"@"); if(a[1] ~ /^[A-Za-z_][A-Za-z0-9_]*$/ && !s[a[1]]++) printf ".globl %s\n.type %s,%s\n%s:\n",a[1],a[1],($4=="OBJECT"?"@object":"@function"),a[1]}' | sed 's/@/%/'; echo '.byte 0"); #[panic_handler] fn p(_:&core::panic::PanicInfo)->!{loop{}}'; } > $B/$l.rs
  rustc --edition 2021 --target $T --crate-type lib --emit=obj -C panic=abort -o $B/$l.o $B/$l.rs
  $LLD -flavor gnu -shared -soname $l.so -o $B/$l.so $B/$l.o
done
cat > $B/ld <<X
#!/bin/bash
[ "\$1" = -flavor ] && shift 2
C="$S/sysroot/link"; O="\$C/crtbegin_dynamic.o"; Z="\$C/crtend_android.o"; D="-dynamic-linker /system/bin/linker64"
for a in "\$@"; do [ "\$a" = -shared ] && { O="\$C/crtbegin_so.o"; Z="\$C/crtend_so.o"; D=; }; done
exec $LLD -flavor gnu \$D -z max-page-size=16384 -L$B -L"\$C" "\$O" "\${@/-llog/}" "\$C/libunwind.a" "\$C/libclang_rt.builtins.a" -lc -lm -ldl "\$Z"
X
chmod +x $B/ld
V=$(echo CARGO_TARGET_${T//-/_}_LINKER | tr a-z A-Z); F=$(echo CARGO_TARGET_${T//-/_}_RUSTFLAGS | tr a-z A-Z)
(cd $H/../lens && env $V=$B/ld $F="-C linker-flavor=ld.lld" cargo build -q --release --target $T --target-dir $B/tgt && cp $B/tgt/$T/release/lens $S/lib/liblens_exe.so)
rustc --edition 2024 --target $T -C opt-level=s -C panic=abort -C strip=symbols -C linker=$B/ld -C linker-flavor=ld.lld -o $S/lib/libu_shim.so $H/shim/shim.rs
rustc --edition 2024 --target $T -C opt-level=s -C panic=abort -C strip=symbols -C linker=$B/ld -C linker-flavor=ld.lld -o $S/lib/libu_prof.so $H/shim/prof.rs
for s in ld rustc rustdoc clippy cargo-clippy run; do cp $H/scripts/$s.sh $S/lib/libs_${s//-/_}.so; done
{ grep -v 'liblens_exe\|libs_\|cargo-clippy\|tools/rustdoc\|libu_shim\|libu_prof' $S/links.txt; echo "bin/lens liblens_exe.so
bin/rustc libs_rustc.so
bin/cargo-clippy libs_cargo_clippy.so
tools/clippy libs_clippy.so
tools/ld libs_ld.so
tools/run libs_run.so
tools/rustdoc libs_rustdoc.so
tools/rustdoc-bin librustdoc_exe.so
lib/libshim.so libu_shim.so
lib/libprof.so libu_prof.so"; } | sort > $S/l2 && mv $S/l2 $S/links.txt
rm -f $S/lib/libcargo_clippy_exe.so
for l in shim prof; do readelf -W --dyn-syms $S/lib/libu_$l.so | grep -v UND | grep -q rust_eh_personality && { echo "libu_$l.so exports rust_eh_personality"; exit 1; }; done
echo "$A ok"; ls -la $S/lib/liblens_exe.so $S/lib/libu_shim.so; readelf -d $S/lib/liblens_exe.so | grep NEEDED
