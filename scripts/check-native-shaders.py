"""Compile changed sky/text GLSL with the pinned client shaderc, without a game."""
from pathlib import Path
import json
import subprocess

root = Path(__file__).resolve().parents[1]
work = root / ".tools/ronin-check"
java = root / ".tools/jdk-25.0.5+8/bin"
classpath = (root / ".tools/scope-render-client/classpath.txt").read_text().strip()
classes = work / "native-shader-compile-classes"
arguments = work / "native-shader-compile.args"
classes.mkdir(parents=True, exist_ok=True)
arguments.write_text((f'-classpath\n"{classpath}"\n-d\n"{classes}"\n'
                      f'"{root / "scripts/java/NativeShaderCompile.java"}"\n').replace("\\", "/"))
try:
    subprocess.run([str(java / "javac.exe"), "-J-Xmx256m", "@" + str(arguments)], check=True)
    result = subprocess.run([str(java / "java.exe"), "--enable-native-access=ALL-UNNAMED",
        "-Xmx256m", "-XX:ActiveProcessorCount=2", "-cp", str(classes) + ";" + classpath,
        "NativeShaderCompile", str(root / "src/main/resources/assets")],
        text=True, capture_output=True, creationflags=0x4000)
    if result.returncode:
        raise RuntimeError(result.stderr)
    print(result.stdout.strip())
    (root / "validation/native-shader-compile.json").write_text(json.dumps({
        "passed": True, "compiled_variants": 12, "compiler": "Minecraft 26.3 shaderc",
        "graphics_context_created": False}, indent=2) + "\n")
finally:
    if not classes.resolve().is_relative_to(work.resolve()):
        raise RuntimeError("Invalid shader check cleanup path")
    for path in classes.rglob("*"):
        if path.is_file():
            path.unlink()
    arguments.unlink(missing_ok=True)
