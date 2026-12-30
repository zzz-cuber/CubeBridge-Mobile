# SPDX-License-Identifier: GPL-3.0-only
"""Optional offline Android view tests, with no phone or BLE permissions.
Use Python 3.10+, JDK 17+ and --lab pointing at an offline Robolectric 4.16.1 cache.
The cache has jars/ (JUnit4, Robolectric and dependencies), sdks/ (instrumented
Android 8, 10, 12, 15, 16 jars) and android-all-15-robolectric-13954326.jar.
No jars or device data are distributed here.
"""
import argparse, os, re, subprocess, tempfile
from pathlib import Path

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--lab',type=Path,required=True)
parser.add_argument('--sdks',default='26,29,31,35,36')
parser.add_argument('--exports',type=Path,metavar='KOTLIN_CACHE',
                    help='also compile the app and test its native document export (requires cached, pinned Kotlin jars)')
parser.add_argument('--android-jar',type=Path,help='Android API 35 android.jar for compiling G2M')
args=parser.parse_args()
root=Path(__file__).resolve().parents[2]
lab=args.lab.resolve()
bin=Path(os.environ['JAVA_HOME'])/'bin'
source=root/'src/cn/cubebridge/mobile'
api=lab/'android-all-15-robolectric-13954326.jar'
assert api.is_file() and (lab/'jars').is_dir() and (lab/'sdks').is_dir()
opens='java.lang java.lang.reflect java.io java.net java.security java.text java.util java.util.concurrent java.nio sun.nio.ch jdk.internal.access jdk.internal.misc jdk.internal.reflect sun.security.x509 sun.security.util'.split()
with tempfile.TemporaryDirectory(prefix='cb-native-') as tmp:
    dest=Path(tmp)
    cp=os.pathsep.join(map(str,[dest,lab/'jars/*',api]))
    targets=['cn.cubebridge.mobile.NativePanelTest']
    if args.exports:
        import hashlib
        kc=args.exports.resolve()
        android=(args.android_jar or (kc.parent/'android.jar')).resolve()
        assert android.is_file(), 'Provide --android-jar path/to/android.jar'
        jars=[]
        for row in (root/'g2m/dependencies.txt').read_text('utf-8-sig').splitlines():
            digest,name=row.split()
            path=kc/Path(name).name
            if hashlib.sha256(path.read_bytes()).hexdigest()!=digest:raise ValueError(name)
            jars.append(path)
        std=kc/'kotlin-stdlib-2.0.21.jar'
        library=dest/'g2m.jar'
        subprocess.run([bin/'java','-Xmx470m','-cp',os.pathsep.join(map(str,jars)),
            'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-no-jdk','-jvm-target','17',
            '-classpath',os.pathsep.join(map(str,[android,std,kc/'annotations-13.0.jar'])),
            '-d',library,*sorted((root/'g2m').glob('*.kt'))],cwd=dest,check=True)
        cp+=os.pathsep+os.pathsep.join(map(str,[library,std]))
        stub=dest/'R.java'
        stub.write_text('package cn.cubebridge.mobile; final class R {static class drawable{static final int status=1;}}','utf8')
        src=[*sorted(source.rglob('*.java')),stub,*sorted(Path(__file__).resolve().parent.glob('*Test.java'))]
        targets.append('cn.cubebridge.mobile.PacketExportTest')
    else:
        # Use only the label method. No service or radio operation is involved.
        stub=dest/'RelayService.java'
        name=next(l.strip() for l in (source/'RelayService.java').read_text('utf8').splitlines()
                  if l.strip().startswith('static String name(String brand)'))
        stub.write_text('package cn.cubebridge.mobile; final class RelayService { '+name+' }','utf8')
        src=[*sorted((source/'screen').glob('*.java')),stub,Path(__file__).with_name('NativePanelTest.java').resolve()]
    subprocess.run([bin/'javac','-J-Dfile.encoding=UTF-8','-J-Duser.language=en','-J-Duser.country=US','--release','17','-encoding','UTF-8',
                    '-cp',cp,'-d',dest,*src],cwd=dest,check=True)
    cmd=[bin/'java','-Xmx810m','-Dfile.encoding=UTF-8','-Duser.country=US','-Duser.language=en',
         '-Djava.awt.headless=true','-Drobolectric.offline=true','-Drobolectric.dependency.dir='+str(lab/'sdks'),
         '-Drobolectric.enabledSdks='+args.sdks,*['--add-opens=java.base/'+s+'=ALL-UNNAMED' for s in opens],
         '-cp',cp,'org.junit.runner.JUnitCore',*targets]
    res=subprocess.run(cmd,cwd=dest,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=400)
    log=res.stdout.decode('utf8','replace').replace('\r\n','\n')
    print(log)
    if res.returncode!=0 or not re.search(r'OK \([1-9]\d* tests?\)',log):
        raise SystemExit(res.returncode or 2)
