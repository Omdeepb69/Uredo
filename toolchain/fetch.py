"""Download the Android-hosted Rust toolchain (Termux builds) and verify every file by SHA-256."""
import re,sys,hashlib,urllib.request,pathlib,subprocess
arch=sys.argv[1]; out=pathlib.Path(sys.argv[2]); out.mkdir(parents=True,exist_ok=True)
std={'aarch64':'rust-std-aarch64-linux-android','x86_64':'rust-std-x86-64-linux-android'}[arch]
want=sys.argv[3:] or ['rust',std,'lld','libllvm','libcompiler-rt','ndk-sysroot','libc++','libffi','libxml2','ncurses','zlib','zstd','libiconv','liblzma','libandroid-execinfo','libandroid-glob','openssl']
R='https://packages.termux.dev/apt/termux-main/'
idx=urllib.request.urlopen(R+f'dists/stable/main/binary-{arch}/Packages').read()
rel=urllib.request.urlopen(R+'dists/stable/Release').read().decode()
assert hashlib.sha256(idx).hexdigest() in rel,'index hash not in Release'
idx=idx.decode()
pin=(pathlib.Path(__file__).parent/'RUST_VERSION').read_text().strip()
now=re.search(r'^Package: rust$.*?^Version: ([\d.]+)',idx,re.M|re.S)[1]
if now!=pin: sys.exit(f'Termux now ships Rust {now}, and this app was proved with {pin}.\nTo move: put {now} in toolchain/RUST_VERSION, use the same rustc here, and correct the version in notices.txt and Others.kt.\nThe build then checks the whole course again.')
for b in idx.split('\n\n'):
    f=dict(re.findall(r'^([\w-]+): (.*)$',b,re.M))
    if f.get('Package') in want:
        p=out/(f['Package']+'.deb')
        if not(p.exists() and hashlib.sha256(p.read_bytes()).hexdigest()==f['SHA256']):
            subprocess.run(['curl','-sSfL','--retry','5','-o',p,R+f['Filename']],check=True)
        assert hashlib.sha256(p.read_bytes()).hexdigest()==f['SHA256'],p
        print('ok',f['Package'],f['Version'],p.stat().st_size//1024,'KB',flush=True)
