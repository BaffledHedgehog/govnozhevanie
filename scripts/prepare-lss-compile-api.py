"""Expose the pinned installed LSS APIs to compile-only optional mixins, offline."""
from pathlib import Path
import json
import runpy
import zipfile

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / 'server/mods/lod-server-support-fabric-0.24.0+26.3.jar'
API = ROOT / '.tools/compile-libs'
COMMON = 'META-INF/jars/common-0.24.0.jar'


def main():
    copier = runpy.run_path(str(ROOT / 'scripts/prepare-packetevents-compile-api.py'))['copy_exact']
    API.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(JAR) as archive:
        metadata = json.loads(archive.read('fabric.mod.json'))
        if metadata['id'] != 'lss' or metadata['version'] != '0.24.0':
            raise RuntimeError('Optional LSS bridge requires the pinned 0.24.0 API')
        copier(archive.read(COMMON), 'lss-common-0.24.0.jar')
    copier(JAR.read_bytes(), JAR.name)


if __name__ == '__main__':
    main()
