#!/usr/bin/env python3
"""Run the serial, nonpublishing native codec audit for a local source catalog."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CATALOG = ROOT / ".tools/nexus-source-research/batch-v5/catalog.json"
DEFAULT_ACCEPTED = ROOT / ".tools/nexus-source-research/native-accepted-v5"
TESTED_JAR = ROOT / "build/libs/govnoshevanie2-0.1.0.jar"
VALIDATOR_SOURCES = (
    "scripts/java/NexusImportedCatalogAudit.java",
    "scripts/check-content-edges.py",
    "scripts/check-nexus-catalog-audit.py",
    "src/main/java/dev/govnoshevanie2/NexusImportFormats.java",
    "src/main/java/dev/govnoshevanie2/NexusImportBlockTags.java",
    "src/main/java/dev/govnoshevanie2/NexusImportProviderChecks.java",
    "src/main/java/dev/govnoshevanie2/NexusImportMaterials.java",
    "src/main/java/dev/govnoshevanie2/NexusImportedSources.java",
    "src/main/java/dev/govnoshevanie2/NexusImportedStructures.java",
    "src/main/java/dev/govnoshevanie2/NexusTemplates.java",
    "src/main/java/dev/govnoshevanie2/NexusCompiler.java",
    "src/main/java/dev/govnoshevanie2/NexusRegistries.java",
    "src/main/java/dev/govnoshevanie2/NexusJson.java",
    "src/main/java/dev/govnoshevanie2/NexusProfile.java",
    "src/main/java/dev/govnoshevanie2/NexusSourceSelection.java",
)


def sha256_file(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def validator_sha256() -> str:
    digest = hashlib.sha256()
    for relative in VALIDATOR_SOURCES:
        path = ROOT / relative
        if not path.is_file():
            raise FileNotFoundError(f"validator source is missing: {relative}")
        data = path.read_bytes()
        digest.update(relative.encode("utf-8"));digest.update(b"\0")
        digest.update(len(data).to_bytes(8, "big"));digest.update(data)
    return digest.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog", type=Path, default=DEFAULT_CATALOG)
    parser.add_argument("--accepted-output", type=Path, default=DEFAULT_ACCEPTED)
    parser.add_argument("--timeout", type=int, default=1800,
                        help="inner server-report deadline in seconds; the harness then requests a graceful server stop")
    parser.add_argument("--material-analogs", action="store_true",
                        help="opt in to explicit per-source NexusImportMaterials proposals for typed block states")
    options = parser.parse_args()
    if not 60 <= options.timeout <= 21600:
        parser.error("--timeout must be between 60 and 21600 seconds")
    catalog=options.catalog.resolve();accepted=options.accepted_output.resolve()
    if not catalog.is_file():parser.error(f"catalog does not exist: {catalog}")
    if not TESTED_JAR.is_file():parser.error(f"tested mod jar does not exist: {TESTED_JAR}")
    data=json.loads(catalog.read_text(encoding="utf-8"))
    if data.get("schema")!=1 or not isinstance(data.get("sources"),list):parser.error("catalog must use schema 1")
    if len(data["sources"])>10000:parser.error("catalog exceeds 10000 source projects")
    env=os.environ.copy();env["GV2_NEXUS_AUDIT_CATALOG"]=str(catalog)
    env["GV2_NEXUS_AUDIT_ACCEPTED_CATALOG"]=str(accepted)
    env["GV2_NEXUS_AUDIT_MATERIAL_ANALOGS"]="true" if options.material_analogs else "false"
    env["GV2_NEXUS_AUDIT_WAIT_SECONDS"]=str(options.timeout)
    try:
        tested_mod_sha=sha256_file(TESTED_JAR)
        audit_validator_sha=validator_sha256()
    except OSError as exc:
        parser.error(str(exc))
    env["GV2_NEXUS_AUDIT_TESTED_MOD_SHA256"]=tested_mod_sha
    env["GV2_NEXUS_AUDIT_VALIDATOR_SHA256"]=audit_validator_sha
    report=ROOT/".tools/ronin-check/content-edge-nexus-catalog-audit.json"
    if report.exists():report.unlink()
    command=[sys.executable,str(ROOT/"scripts/check-content-edges.py"),"nexus-catalog-audit"]
    run=subprocess.run(command,cwd=ROOT,env=env,check=False)
    result=json.loads(report.read_text(encoding="utf-8")) if report.is_file() else {"status":"FAIL","error":"native audit produced no report"}
    summary={"status":result.get("status","FAIL"),"source_count":result.get("source_count",0),
             "codec_accepted_source_count":result.get("codec_accepted_source_count",0),
             "codec_accepted_feature_count":result.get("codec_accepted_feature_count",0),
             "codec_accepted_structure_count":result.get("codec_accepted_structure_count",0),
             "assigned_role_accepted_source_count":result.get("assigned_role_accepted_source_count",0),
             "material_analogs_enabled":result.get("material_analogs_enabled",False),
             "published_server_registries":result.get("published_server_registries"),
             "tested_mod_sha256":result.get("tested_mod_sha256",tested_mod_sha),
             "audit_validator_sha256":result.get("audit_validator_sha256",audit_validator_sha),
             "checkpoint_directory":str(accepted/"checkpoints"),
             "accepted_catalog":str(accepted/"catalog.json"),"report":str(report)}
    target=ROOT/"validation/nexus-catalog-audit.json"
    target.write_text(json.dumps({"summary":summary,"details":result},indent=2)+"\n",encoding="utf-8")
    print(json.dumps(summary,indent=2))
    return 0 if run.returncode==0 and result.get("status")=="PASS" else 1


if __name__=="__main__":
    raise SystemExit(main())
