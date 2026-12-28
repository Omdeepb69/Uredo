#!/bin/bash
# Vendor a small, deliberate set of crates for offline use. usage: shelf.sh <outdir>
set -e; O=$1; W=$(mktemp -d "${TMPDIR:-/tmp}/shelf.XXXX"); mkdir -p $W/src; echo 'fn main(){}' > $W/src/main.rs
cat > $W/Cargo.toml <<X
[package]
name = "shelf"
version = "0.0.0"
edition = "2024"
[dependencies]
anyhow = "1"
thiserror = "2"
serde = { version = "1", features = ["derive"] }
serde_json = "1"
itertools = "0.14"
rand = "0.9"
regex = "1"
rayon = "1"
tokio = { version = "1", features = ["full"] }
clap = { version = "4", features = ["derive"] }
X
# shelf.lock pins the versions that notices.txt lists. Delete it to take newer ones, then update both.
L=$(cd "$(dirname "$0")" && pwd)/shelf.lock; [ -f $L ] && { cp $L $W/Cargo.lock; K=--locked; }
rm -rf $O; (cd $W && cargo vendor --quiet $K $O >/dev/null)
[ -f $L ] || cp $W/Cargo.lock $L
python3 - $O <<'P'
import sys,pathlib,json,shutil
O=pathlib.Path(sys.argv[1]); n=0
for d in sorted(O.iterdir()):
    foreign=d.name.startswith(('windows','wasi','winapi','wit-bindgen','wasip','js-sys','web-','r-efi','hermit','redox','anstyle-wincon'))
    if foreign:   # cargo wants their manifests to resolve; nothing here ever compiles them
        for f in list(d.iterdir()):
            if f.name=='Cargo.toml' or f.name=='.cargo-checksum.json': continue
            shutil.rmtree(f) if f.is_dir() else f.unlink()
        (d/'src').mkdir(); (d/'src/lib.rs').write_text('')
        t=(d/'Cargo.toml').read_text()
        import re; (d/'build.rs').write_text('fn main(){}') if re.search(r'^build = "build.rs"',t,re.M) else None
    else:
        for x in ('tests','benches','examples','.github','docs','ci','ci-tools','fuzz','testdata','CHANGELOG.md'):
            f=d/x
            if f.is_dir(): shutil.rmtree(f)
            elif f.exists(): f.unlink()
    c=d/'.cargo-checksum.json'; j=json.loads(c.read_text()); j['files']={}; c.write_text(json.dumps(j)); n+=1
print(n,'crates')
P
rm -rf $W; du -sh $O
