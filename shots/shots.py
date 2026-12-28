import subprocess as sp,time,re,pathlib,sys
O=pathlib.Path('shots/out');O.mkdir(parents=True,exist_ok=True)
def a(*c,t=90,inp=None):
    try: return sp.run(['adb',*c],capture_output=True,timeout=t,input=inp).stdout
    except sp.TimeoutExpired: print('timeout',c); return b''
def sh(c,**k): return a('shell',c,**k).decode(errors='replace')
def snap(n): (O/f'{n}.png').write_bytes(a('exec-out','screencap','-p')); print('snap',n,flush=True)
def dump():
    for _ in range(4):
        sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1'); x=sh('cat /sdcard/u.xml; rm -f /sdcard/u.xml')
        if '<node' in x: return x
        time.sleep(1)
    return ''
def find(t,x=None):
    for m in re.finditer(r'<node[^>]*?>',x or dump()):
        g=m[0]; s=re.search(r' text="([^"]*)"',g); d=re.search(r'content-desc="([^"]*)"',g); b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',g)
        if b and any(v and (v[1]==t or v[1].startswith(t) and len(t)>5) for v in (s,d)):
            q=list(map(int,b.groups())); return (q[0]+q[2])//2,(q[1]+q[3])//2
def tap(t,wait=1.2,tries=6):
    for _ in range(tries):
        p=find(t)
        if p: sh(f'input tap {p[0]} {p[1]}'); time.sleep(wait); return True
        time.sleep(1)
    print('NOT FOUND',t,flush=True); return False
def until(t,s=60):
    e=time.time()+s
    while time.time()<e:
        if t in dump(): return True
        time.sleep(1)
    print('NEVER',t,flush=True); return False
def go(g,wait=2.5): sh(f"am start -n dev.uredo/.DebugActivity -e go '{g}'"); time.sleep(wait)
def put(f,s): a('shell',f"run-as dev.uredo sh -c 'cat > files/bench/{f}'",inp=s.encode())
def stop(): sh('am force-stop dev.uredo')
def up(px,ms=500): sh(f'input swipe 540 1700 540 {1700-px} {ms}'); time.sleep(1.2)
def night(d): sh('cmd uimode night '+('yes' if d else 'no')); time.sleep(1)
# a clean status bar, gesture navigation
sh('cmd overlay enable com.android.internal.systemui.navbar.gestural'); sh('settings put global sysui_demo_allowed 1')
def demo():
    for c in ('enter','clock -e hhmm 1000','network -e wifi hide -e mobile hide','battery -e level 100 -e plugged false','notifications -e visible false','status -e bluetooth hide'): sh('am broadcast -a com.android.systemui.demo -e command '+c)
night(False); demo()
r=a('install','-r',str(next(pathlib.Path('dist').glob('*x86_64*.apk'))),t=300); print(r.decode()); assert b'Success' in r
sh('settings put global airplane_mode_on 1; cmd connectivity airplane-mode enable')
sh('am start -n dev.uredo/.MainActivity'); until('The compiler is ready',120); time.sleep(4); snap('welcome-light')
night(True); time.sleep(4); snap('welcome-dark'); night(False)
go('know:17',4); snap('leaf-light'); up(900); snap('leaf-light2'); night(True); snap('leaf-dark'); night(False)
go('recall'); snap('recall-light'); up(900); snap('recall-light2')
go('atlas'); snap('atlas-light')
go('gr-1'); tap('Run',5); snap('lesson-light')
go('ow-3'); snap('ow3-0'); 
for i in range(1,5): up(1100); snap(f'ow3-{i}')
go('bo-4')
for i in range(3): up(900); snap(f'bo4-{i}')
go('tr-3')
for i in range(5): up(900); snap(f'tr3-{i}')
go('bo-1'); up(700); snap('bo1-1'); up(700); snap('bo1-2')
go('build:ember'); snap('build')
LENS='''fn main() {
    let mut fungi = vec![String::from("rust")];
    let first = &fungi[0];
    println!("{first}");
    fungi.push(String::from("smut"));
    let moved = fungi;
    println!("{moved:?}");
}
'''
stop(); put('scratch/src/main.rs',LENS); night(True); go('bench',3); tap('Tools'); tap('Lens',1); 
x=dump()
if 'Looking inside' not in x and 'Step ' not in x: 
    p=find('Watch this file'); p and sh(f'input tap {p[0]} {p[1]}')
until('Step ',40); time.sleep(1); snap('lens-0')
for i in range(1,14):
    x=dump(); m=re.search(r'content-desc="([^"]*)"[^>]*clickable="true"',x)
    p=find('Next step',x) or (980,1895)
    if i==1: (O/'lens.xml').write_text(x)
    sh(f'input tap {p[0]} {p[1]}'); time.sleep(1.1); snap(f'lens-{i}')
ERR=LENS.replace('    println!("{first}");\n','').replace('    let moved','    println!("{first}");\n    let moved')
stop(); put('scratch/src/main.rs',ERR); go('bench',3); tap('Run',1); until('E0502',60); time.sleep(1); snap('error')
sh("run-as dev.uredo mkdir -p files/bench/spores/src"); put('spores/Cargo.toml','[package]\nname = "spores"\nversion = "0.1.0"\nedition = "2024"\n\n[dependencies]\n')
put('spores/src/main.rs','''/// How many spores land after some days.
fn spores(days: u32) -> u64 {
    2u64.pow(days)
}

fn main() {
    println!("{}", spores(12));
}

#[test]
fn one_on_day_zero() {
    assert_eq!(spores(0), 1);
}

#[test]
fn doubles_every_day() {
    assert_eq!(spores(5), 2 * spores(4));
}
''')
stop(); go('bench',3); tap('scratch'); tap('spores',2); tap('Terminal'); (O/'term.xml').write_text(dump()); p=find('spores $'); 
if p: sh(f'input tap {p[0]} {p[1]}'); time.sleep(1.5); sh("input text 'cargo%stest'"); sh('input keyevent 66'); time.sleep(12); sh('input keyevent 4'); time.sleep(1.5)
snap('terminal')
HOT='''/// How long until n reaches 1.
fn steps(mut n: u64) -> u32 {
    let mut s = 0;
    while n != 1 {
        n = if n % 2 == 0 { n / 2 } else { 3 * n + 1 };
        s += 1;
    }
    s
}

fn main() {
    let best = (1..3_000_000u64).max_by_key(|&n| steps(n));
    println!("{best:?}");
}
'''
stop(); put('scratch/src/main.rs',HOT); go('bench',3); tap('Tools'); up(500); x=dump(); (O/'tools.xml').write_text(x); tap('Profile',1); until('Where the time went',90); time.sleep(1); snap('profile')
# tablet
night(False); sh('wm size 2560x1600; wm density 300'); stop(); time.sleep(2); demo(); go('leaf',4); snap('tablet-leaf')
stop(); put('scratch/src/main.rs',LENS); night(True); go('bench',4); tap('Tools'); p=find('Watch this file'); p and sh(f'input tap {p[0]} {p[1]}'); until('Step ',40)
for i in range(7):
    p=find('Next step'); p and sh(f'input tap {p[0]} {p[1]}'); time.sleep(.9)
snap('tablet-lens')
sh('wm size reset; wm density reset')
print(a('logcat','-d','-b','crash').decode()[-3000:])
# the course on this device, with a build made on a fresh machine
sh("am start -n dev.uredo/.DebugActivity -e prove 0/1"); e=time.time()+600; t=''
while time.time()<e and 'END' not in t: time.sleep(5); t=sh('run-as dev.uredo cat files/prove0.txt')
(O/'prove.txt').write_text(t); print(t.count('\nok')+t.startswith('ok'),'ok',t.count('FAIL'),'fail',t[-60:])
