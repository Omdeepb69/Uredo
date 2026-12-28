"""Pick the files the app needs out of the downloaded packages.

  stage.py <arch> <debdir> <outdir>

outdir/lib/      everything that must be executable; becomes lib/<abi>/ in the APK
outdir/sysroot/  std, link objects; becomes assets/sysroot.tar.xz
outdir/links.txt names the binaries expect -> names Android lets us install
"""
import subprocess,sys,pathlib,shutil,re,io,tarfile,lzma
arch,debs,out=sys.argv[1],pathlib.Path(sys.argv[2]),pathlib.Path(sys.argv[3])
T={'aarch64':'aarch64-linux-android','x86_64':'x86_64-linux-android'}[arch]
U='./data/data/com.termux/files/usr/'
lib,sr=out/'lib',out/'sysroot'
shutil.rmtree(out,ignore_errors=True); lib.mkdir(parents=True); sr.mkdir()
links={}
def walk(pkg):
    ar=subprocess.Popen(['ar','p',str(debs/(pkg+'.deb')),'data.tar.xz'],stdout=subprocess.PIPE)
    xz=subprocess.Popen(['xz','-dc'],stdin=ar.stdout,stdout=subprocess.PIPE)
    with tarfile.open(fileobj=xz.stdout,mode='r|') as t:
        for m in t:
            if m.isfile() and m.name.startswith(U): yield m.name[len(U):],lambda m=m,t=t:t.extractfile(m)
def save(f,p):
    p.parent.mkdir(parents=True,exist_ok=True)
    with open(p,'wb') as o: shutil.copyfileobj(f(),o,1<<20)
def exe(f,name,alias):
    save(f,lib/name); links[alias]=name
# std: exactly the crates shipped in the std package, plus their metadata
crates=set(); R=f'lib/rustlib/{T}/lib/'
for n,f in walk('rust-std-'+T.replace('_','-')):
    if n.startswith(R) and n.endswith(('.rlib','.so')) and 'rustc_public' not in n:
        b=n[len(R):]
        if n.endswith('.so'): exe(f,b,'lib/'+b); links['sysroot/'+n]=b
        else: save(f,sr/n); crates.add(b[:-5])
for n,f in walk('rust'):
    b=n.rsplit('/',1)[-1]
    if n.startswith(R) and b.endswith('.rmeta') and (b[:-6] in crates or b.startswith('libstd-')): save(f,sr/n)
    elif n.startswith(R) and b.startswith('librustc_driver'): exe(f,b,'lib/'+b)
    elif n.startswith('bin/') and b in ('rustc','cargo','cargo-clippy','cargo-fmt','clippy-driver','rustdoc','rustfmt'):
        exe(f,'lib'+b.replace('-','_')+'_exe.so',('tools/' if b in('rustc','rustdoc','clippy-driver') else 'bin/')+b)
shared={'libllvm':['libLLVM.so'],'libc++':['libc++_shared.so'],'libffi':['libffi.so'],'libandroid-execinfo':['libandroid-execinfo.so'],
 'libiconv':['libiconv.so'],'libxml2':['libxml2.so'],'zlib':['libz.so'],'zstd':['libzstd.so'],'openssl':['libssl.so','libcrypto.so']}
for pkg,want in shared.items():
    for n,f in walk(pkg):
        b=n.rsplit('/',1)[-1]
        stem=re.sub(r'\.so.*','.so',b)
        if n.startswith('lib/') and n.count('/')==1 and stem in want:
            p=lib/('libu_'+stem[3:]); save(f,p)
            so=re.search(r'SONAME.*\[(.*)\]',subprocess.run(['readelf','-d',p],capture_output=True,text=True).stdout)
            links['lib/'+(so[1] if so else b)]=p.name
for n,f in walk('lld'):
    if n=='bin/lld': exe(f,'liblld_exe.so','tools/ld.lld')
for n,f in walk('ndk-sysroot'):
    b=n.rsplit('/',1)[-1]
    if n.count('/')==1 and b in('crtbegin_dynamic.o','crtend_android.o','crtbegin_so.o','crtend_so.o','crt_pad_segment.o','libunwind.a'): save(f,sr/'link'/b)
for n,f in walk('libcompiler-rt'):
    if n.endswith(f'libclang_rt.builtins-{arch}-android.a'): save(f,sr/'link/libclang_rt.builtins.a')
(out/'links.txt').write_text(''.join(f'{a} {b}\n' for a,b in sorted(links.items())))
print((out/'links.txt').read_text()); subprocess.run(f'du -sh {out}/*; ls -la {sr}/link',shell=True)
