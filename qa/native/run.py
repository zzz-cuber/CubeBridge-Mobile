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
         '-cp',cp,'org.junit.runner.JUnitCore','cn.cubebridge.mobile.NativePanelTest']
    res=subprocess.run(cmd,cwd=dest,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=400)
    log=res.stdout.decode('utf8','replace').replace('\r\n','\n')
    print(log)
    if res.returncode!=0 or not re.search(r'OK \([1-9]\d* tests?\)',log):
        raise SystemExit(res.returncode or 2)
