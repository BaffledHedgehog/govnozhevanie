#!/usr/bin/env python3
"""Enrich artifact-verified extra feature sources and import their pinned archives."""
from __future__ import annotations
import argparse, hashlib, json, subprocess, sys, time, urllib.request
from pathlib import Path

API = "https://api.modrinth.com/v2"
UA = "GovnoshevanieNexusSourceResearch/1.0 (feature source metadata)"

def get_json(url: str):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=40) as response:
        return json.loads(response.read(4 * 1024 * 1024).decode("utf-8"))

def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--workspace", type=Path, default=Path(__file__).resolve().parents[1])
    ap.add_argument("--ledger", type=Path, default=Path("research/nexus-import/extra-feature-source-verified.json"))
    ap.add_argument("--catalog", type=Path, default=Path(".tools/nexus-source-research/batch-extra/catalog.json"))
    ap.add_argument("--pause", type=float, default=.25)
    a = ap.parse_args()
    root = a.workspace.resolve()
    ledger_path = root / a.ledger
    catalog_path = root / a.catalog
    ledger = json.loads(ledger_path.read_text(encoding="utf-8"))
    records = ledger.get("projects", [])
    catalog_path.parent.mkdir(parents=True, exist_ok=True)
    results = []
    for i, record in enumerate(records, 1):
        pid = record["modrinth_id"]
        try:
            project = get_json(f"{API}/project/{pid}")
            time.sleep(a.pause)
            members = get_json(f"{API}/project/{pid}/members")
        except Exception as exc:
            results.append({"modrinth_id": pid, "status": "metadata-rejected", "reason": f"{type(exc).__name__}: {exc}"})
            print(json.dumps({"index": i, "total": len(records), "id": pid, "status": "metadata-rejected"}), flush=True)
            continue
        lic = project.get("license") or {}
        license_id = str(lic.get("id") or "LicenseRef-Unknown")
        source_url = project.get("source_url") or record.get("source_url")
        authors = []
        if isinstance(members, list):
            authors = [{"username": m.get("user", {}).get("username"), "role": m.get("role")}
                       for m in members if isinstance(m, dict) and isinstance(m.get("user"), dict)]
        canon = "modrinth:" + pid.lower()
        source_id = f"modrinth-{pid.lower()}-{hashlib.sha256(canon.encode()).hexdigest()[:8]}"
        archive = root / record["artifact"]["local_path"]
        if not archive.is_file() or hashlib.sha256(archive.read_bytes()).hexdigest() != record["artifact"]["sha256"]:
            results.append({"modrinth_id": pid, "status": "archive-pin-mismatch"})
            continue
        license_text = license_id
        cmd = [sys.executable, str(root / "scripts/import-nexus-source-packs.py"),
               "--archive", str(archive), "--source-id", source_id,
               "--url", project.get("url") or record["project_url"],
               "--license", license_text, "--revision", record["artifact"]["version_id"],
               "--title", project.get("title") or record["title"], "--output", str(catalog_path)]
        run = subprocess.run(cmd, cwd=root, text=True, capture_output=True)
        if run.returncode:
            results.append({"modrinth_id": pid, "source_id": source_id, "status": "import-rejected",
                            "reason": (run.stderr or run.stdout)[-2000:]})
            print(json.dumps({"index": i, "total": len(records), "id": pid, "status": "import-rejected"}), flush=True)
            continue
        parsed = json.loads(run.stdout)
        record.update({"canonical_source_id": canon, "source_id": source_id,
                       "project_url": project.get("url") or record["project_url"],
                       "source_url": source_url, "license_id": license_id,
                       "license_details": f"{license_id}; {lic.get('name') or 'name not provided by Modrinth'}",
                       "license_name": lic.get("name"), "authors": authors,
                       "project_description": project.get("description"),
                       "local_only": license_id == "LicenseRef-All-Rights-Reserved"})
        catalog = json.loads(catalog_path.read_text(encoding="utf-8"))
        entry = next(s for s in catalog["sources"] if s["id"] == source_id)
        entry.update({"canonical_source_id": canon, "modrinth_project_id": pid,
                      "source_code_url": source_url, "authors": authors,
                      "assigned_role": "feature",
                      "license_details": f"{license_id}; {lic.get('name') or 'name not provided by Modrinth'}",
                      "artifact_version_id": record["artifact"]["version_id"],
                      "artifact_url": record["artifact"]["download_url"],
                      "artifact_sha256": record["artifact"]["sha256"],
                      "artifact_bytes": record["artifact"]["size_bytes"],
                      "local_only": license_id == "LicenseRef-All-Rights-Reserved"})
        catalog_path.write_text(json.dumps(catalog, ensure_ascii=False, sort_keys=True, indent=2) + "\n", encoding="utf-8")
        results.append({"modrinth_id": pid, "source_id": source_id, "status": "imported",
                        "features": parsed.get("features", 0), "structures": parsed.get("structures", 0),
                        "license": license_id})
        if i % 20 == 0:
            ledger["projects"] = records
            ledger["prepared_counts"] = {"attempted": i, "imported": sum(x.get("status") == "imported" for x in results),
                                         "rejected": sum(x.get("status") != "imported" for x in results)}
            ledger["preparation_results"] = results
            ledger_path.write_text(json.dumps(ledger, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"index": i, "total": len(records), "id": pid, "status": results[-1]["status"]}), flush=True)
    ledger["projects"] = records
    ledger["prepared_counts"] = {"attempted": len(records), "imported": sum(x.get("status") == "imported" for x in results),
                                 "rejected": sum(x.get("status") != "imported" for x in results)}
    ledger["preparation_results"] = results
    ledger_path.write_text(json.dumps(ledger, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(ledger["prepared_counts"]))
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
