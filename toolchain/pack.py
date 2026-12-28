#!/usr/bin/env python3
"""Join the app built by Gradle with a staged toolchain into one signed APK.

  pack.py <arch> <stagedir> <app.apk> <out.apk> [--fast]

The key is toolchain/uredo.jks with its password in toolchain/uredo.pass. Both are made on the first
run, and neither belongs in git. UREDO_UNSIGNED=1 leaves the signing to someone else.
"""
import sys,zipfile,pathlib,subprocess,os,shutil,hashlib,secrets
arch,stage,app,out=sys.argv[1],*map(pathlib.Path,sys.argv[2:5]); fast='--fast' in sys.argv
abi={'aarch64':'arm64-v8a','x86_64':'x86_64'}[arch]; H=pathlib.Path(__file__).resolve().parent
bt=max((pathlib.Path(os.environ.get('ANDROID_HOME',pathlib.Path.home()/'Android/Sdk'))/'build-tools').iterdir())
files=[(f'lib/{abi}/{p.name}',p,zipfile.ZIP_DEFLATED) for p in sorted((stage/'lib').iterdir())]+[('assets/sysroot.tar.xz',stage/'sysroot.tar.xz',zipfile.ZIP_STORED),('assets/links.txt',stage/'links.txt',zipfile.ZIP_DEFLATED)]
sig=hashlib.sha256(''.join(f'{n}{p.stat().st_size}{p.stat().st_mtime_ns}' for n,p,_ in files).encode()+bytes([fast])).hexdigest()
base=stage/'base.zip'; mark=stage/'base.sig'
if not base.exists() or not mark.exists() or mark.read_text()!=sig:
    with zipfile.ZipFile(base,'w') as z:
        for n,p,m in files: z.write(p,n,m,compresslevel=1 if fast else 9)
    mark.write_text(sig)
tmp=out.with_suffix('.tmp'); shutil.copy(base,tmp)
with zipfile.ZipFile(app) as a, zipfile.ZipFile(tmp,'a') as z:
    for i in a.infolist():
        if i.filename.startswith('META-INF/') and i.filename.endswith(('.SF','.RSA','.MF')): continue
        if i.filename.startswith('lib/') and abi not in i.filename: continue
        z.writestr(i,a.read(i),i.compress_type)
subprocess.run([bt/'zipalign','-f','-P','16','4',tmp,out],check=True); tmp.unlink()
if os.environ.get('UREDO_UNSIGNED'): print(out,'unsigned'); sys.exit()
ks,pw=H/'uredo.jks',H/'uredo.pass'
if not ks.exists():
    pw.touch(0o600); pw.write_text(secrets.token_urlsafe(24))
    subprocess.run(['keytool','-genkeypair','-keystore',ks,'-storepass:file',pw,'-keypass:file',pw,'-alias','uredo','-keyalg','RSA','-keysize','3072','-validity','20000','-dname','CN=Uredo'],check=True,capture_output=True)
subprocess.run([bt/'apksigner','sign','--ks',ks,'--ks-pass',f'file:{pw}','--ks-key-alias','uredo','--v1-signing-enabled','false',out],check=True)
pathlib.Path(str(out)+'.idsig').unlink(missing_ok=True); print(out,out.stat().st_size//2**20,'MB')
