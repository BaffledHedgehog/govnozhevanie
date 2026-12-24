"""Run the native 26.3 Nexus imported-source codec and persistence probe."""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CATALOG = ROOT / ".tools/nexus-source-research/compiled/catalog.json"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG)
    options = parser.parse_args()
    catalog = options.catalog.resolve()
    if not catalog.is_file():
        parser.error(f"import catalogue does not exist: {catalog}")
    data = json.loads(catalog.read_text(encoding="utf-8"))
    if data.get("schema") != 1 or not isinstance(data.get("sources"), list):
        parser.error("catalogue must use schema 1 with a sources array")
    if not data["sources"]:
        parser.error("catalogue must contain at least one pinned source")
    for source in data["sources"]:
        asset = (catalog.parent / source["asset"]).resolve()
        if not asset.is_relative_to(catalog.parent) or not asset.is_file():
            parser.error(f"source payload is missing or escapes catalogue directory: {source.get('id')}")
    env = os.environ.copy()
    env["GV2_NEXUS_SOURCE_CATALOG"] = str(catalog)
    # The frozen 14-source fixture predates native_data_version and has raw
    # structure NBT; it remains an explicit legacy-path regression only.
    env["GV2_NEXUS_LEGACY_SOURCE_IMPORTS"] = "true" if "native_data_version" not in data else "false"
    command = [sys.executable, str(ROOT / "scripts/check-content-edges.py"), "nexus-imported-sources"]
    fixture = ROOT / ".tools/nexus-source-research/compiled/.probe-restore.json"
    report = ROOT / "validation/nexus-source-imports.json"
    generic_report = ROOT / "validation/content-edge-nexus-imported-sources.json"
    phases = {}
    try:
        for phase in ("compile", "restore"):
            env["GV2_NEXUS_IMPORT_PHASE"] = phase
            env["GV2_NEXUS_IMPORT_FIXTURE"] = str(fixture)
            generic_report.unlink(missing_ok=True)
            started=time.time()
            code = subprocess.run(command, cwd=ROOT, env=env, check=False).returncode
            phase_result = json.loads(generic_report.read_text(encoding="utf-8")) if generic_report.is_file() and generic_report.stat().st_mtime>=started else {
                "status": "FAIL", "error": "native runner produced no probe report"}
            if code!=0:
                phase_result={"status":"FAIL","runner_exit_code":code,"error":"native runner failed; this phase did not pass","details":phase_result}
            phases[phase] = phase_result
            if code != 0 or phase_result.get("status") != "PASS":
                break
        status = "PASS" if len(phases) == 2 and all(r.get("status") == "PASS" for r in phases.values()) else "FAIL"
        result = {"status": status, "catalog": str(catalog.relative_to(ROOT)), "phases": phases}
        report.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"status": status, "phases": {k: v.get("status") for k, v in phases.items()},
                          "report": str(report.relative_to(ROOT))}, indent=2))
        return 0 if status == "PASS" else 1
    finally:
        if fixture.exists():
            resolved = fixture.resolve()
            if resolved.parent != fixture.parent.resolve() or not resolved.is_file():
                raise RuntimeError("invalid owned Nexus import restore fixture path")
            fixture.unlink()


if __name__ == "__main__":
    raise SystemExit(main())
