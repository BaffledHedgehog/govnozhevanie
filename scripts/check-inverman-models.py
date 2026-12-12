"""Verify native Enderman UV and half-scale geometry projections."""
from pathlib import Path
import subprocess, sys
root=Path(__file__).resolve().parents[1]
work=root/'.tools/laser-bloom-regression'
cp=(root/'.tools/scope-render-client/classpath.txt').read_text(encoding='utf-8').strip()
classes=work/'native-inverman-uv-classes';classes.mkdir(exist_ok=True)
java=root/'.tools/jdk-25.0.5+8/bin'
subprocess.run([str(java/'javac.exe'),'-J-Xmx256m','-cp',cp,'-d',str(classes),str(root/'scripts/java/InvermanModelUvCheck.java')],check=True)
command=[str(java/'java.exe'),'-Xmx256m','-XX:ActiveProcessorCount=2','-cp',str(classes)+';'+cp,'InvermanModelUvCheck',str(root/'src/main/resources/assets/govnoshevanie2/models/item')]
if '--write' in sys.argv:command.append('--write')
result=subprocess.run(command,capture_output=True,text=True)
print(result.stdout.strip())
if result.returncode:print(result.stderr[-2000:]);raise SystemExit(result.returncode)
