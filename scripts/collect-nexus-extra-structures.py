#!/usr/bin/env python3
"""Survey paginated worldgen datapacks and prepare pinned additional structure sources.

Archives are bounded ZIP data, never executable code. A prepared candidate is not
a claim of native compatibility. Existing source IDs and shared upstream URLs are
excluded before preparation; exact archive hashes and failures remain recorded.
"""
from __future__ import annotations

import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
UA = "GovnoshevanieNexusStructureResearch/1.0 (bounded data-only survey)"
API = "https://api.modrinth.com/v2"
MAX_FILE = 10_000_000
MAX_ENTRIES = 20_000
RELATED = re.compile(r"structure|dungeon|village|ruin|building|tower|temple|castle|ship|monument|settlement|house|outpost|fortress|city|crypt|tomb|well|camp|shrine|stronghold", re.I)
CONTROL = re.compile(r"\b(?:remove|remover|disable|disabler|optimizer|locate command|structure finder|no structures)\b", re.I)


def write_json(path: Path, value) -> None:
    temp = path.with_suffix(path.suffix + ".tmp")
    temp.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temp.replace(path)


def fetch(url: str, bound: int) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(request, timeout=30) as response:
        value = response.read(bound + 1)
    if len(value) > bound:
        raise ValueError(f"response exceeds {bound} bytes")
    return value


def api(path: str):
    return json.loads(fetch(API + path, 12_000_000))


def identity(value: str) -> str:
    return value.removeprefix("modrinth:").lower()


def source_id(pid: str) -> str:
    return "modrinth-" + pid.lower() + "-" + hashlib.sha256(pid.encode("ascii")).hexdigest()[:8]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pages", type=int, default=15)
    parser.add_argument("--max-probes", type=int, default=600)
    parser.add_argument("--target-prepared", type=int, default=250)
    parser.add_argument("--max-download-bytes", type=int, default=150_000_000)
    parser.add_argument("--all-categories", action="store_true",
                        help="search structure descriptions outside the worldgen category as well")
    options = parser.parse_args()
    if not 1 <= options.pages <= 30 or not 1 <= options.max_probes <= 1500:
        parser.error("pages must be 1..30 and probes 1..1500")
    directory = ROOT / ".tools/nexus-source-research/batch-extra-structures"
    directory.mkdir(parents=True, exist_ok=True)
    receipt = ROOT / "research/nexus-import/extra-structure-source-verified.json"
    receipt.parent.mkdir(parents=True, exist_ok=True)
    state = json.loads(receipt.read_text(encoding="utf-8")) if receipt.is_file() else {
        "schema_version": 1, "projects": [], "rejected": [], "queries": [], "download_bytes": 0}
    covered = set()
    for location, key in [("research/nexus-import/selected-projects.json", "projects"),
                          ("research/nexus-import/supplemental-projects.json", "projects"),
                          ("research/nexus-import/standalone-structure-candidates.json", "projects"),
                          ("server/config/govnoshevanie2/nexus-import/catalog.json", "sources")]:
        path = ROOT / location
        if not path.is_file():
            continue
        value = json.loads(path.read_text(encoding="utf-8"))
        for row in value.get(key, []):
            for name in ("canonical_id", "modrinth_id", "project_id", "modrinth_project_id", "canonical_source_id"):
                if row.get(name):
                    covered.add(identity(row[name]))
            match = re.search(r"/data/([A-Za-z0-9]{8})/", row.get("upstream_artifact_url", "") or row.get("artifact_url", ""))
            if match:
                covered.add(identity(match.group(1)))
    covered.update(identity(row["project_id"]) for row in state["projects"] + state["rejected"]
                   if not row.get("retryable"))
    upstream = {row.get("source_url", "").rstrip("/").lower() for row in state["projects"] if row.get("source_url")}
    catalog = directory / "catalog.json"

    def checkpoint(status: str) -> None:
        state["status"] = status
        state["counts"] = {"prepared_projects": sum(row.get("prepared", False) for row in state["projects"]),
                           "positive_archives": len(state["projects"]), "rejected_probes": len(state["rejected"]),
                           "download_bytes": state["download_bytes"]}
        write_json(receipt, state)
        print(json.dumps(state["counts"]), flush=True)

    candidates = {}
    filters = [["project_type:datapack"]]
    if not options.all_categories:
        filters.append(["categories:worldgen"])
    facets = json.dumps(filters, separators=(",", ":"))
    terms = ("structures", "village", "dungeon", "ruins", "castle", "city", "fortress", "temple") if options.all_categories else ("",)
    for term in terms:
        for sort in ("newest", "downloads"):
            for page in range(options.pages):
                query = urllib.parse.urlencode({"query": term, "facets": facets, "limit": 100,
                                               "offset": page * 100, "index": sort})
                result = api("/search?" + query)
                state["queries"].append({"query": term, "worldgen_category_only": not options.all_categories,
                                         "sort": sort, "offset": page * 100,
                                         "returned": len(result["hits"]), "total": result.get("total_hits")})
                for row in result["hits"]:
                    pid = row["project_id"]
                    text = row["title"] + " " + row.get("description", "")
                    if identity(pid) not in covered and RELATED.search(text) and not CONTROL.search(text):
                        candidates[pid] = row
                if len(result["hits"]) < 100:
                    break
                time.sleep(.2)
    checkpoint("surveying")
    probed = 0
    for pid, candidate in sorted(candidates.items(), key=lambda item: (-item[1].get("downloads", 0), item[0])):
        if probed >= options.max_probes or state["counts"]["prepared_projects"] >= options.target_prepared:
            break
        if options.max_download_bytes - state["download_bytes"] < 1024:
            break
        probed += 1
        row = {"project_id": pid, "title": candidate["title"], "author": candidate.get("author"),
               "url": "https://modrinth.com/datapack/" + candidate["slug"]}
        try:
            versions = api("/project/" + pid + "/version")
            if not versions:
                raise ValueError("no published artifact")
            version = versions[0]
            files = version.get("files", [])
            file = next((entry for entry in files if entry.get("primary")), files[0] if files else {})
            size = file.get("size", 0)
            if not 0 < size <= MAX_FILE:
                raise ValueError("compressed artifact exceeds individual transfer bound")
            if state["download_bytes"] + size > options.max_download_bytes:
                row["retryable"] = True
                raise ValueError("compressed artifact exceeds remaining transfer budget")
            blob = fetch(file["url"], MAX_FILE)
            state["download_bytes"] += len(blob)
            digest = hashlib.sha256(blob).hexdigest()
            for algorithm in ("sha256", "sha512"):
                expected = file.get("hashes", {}).get(algorithm)
                if expected and hashlib.new(algorithm, blob).hexdigest() != expected:
                    raise ValueError("upstream artifact hash mismatch")
            row["artifact"] = {"url": file["url"], "bytes": len(blob), "sha256": digest,
                               "version_id": version["id"], "version": version.get("version_number")}
            with zipfile.ZipFile(io.BytesIO(blob)) as archive:
                if len(archive.infolist()) > MAX_ENTRIES:
                    raise ValueError("archive exceeds member budget")
                roots = [member.filename for member in archive.infolist()
                         if re.fullmatch(r"data/[^/]+/worldgen/structure/.+\.json", member.filename)]
            if not roots:
                raise ValueError("no declarative structure root in archive")
            project = api("/project/" + pid)
            license_info = project.get("license") or {"id": "unknown"}
            row["license"] = license_info
            row["source_url"] = project.get("source_url")
            url_key = (row["source_url"] or "").rstrip("/").lower()
            if url_key and url_key in upstream:
                raise ValueError("shared source repository already represented in this batch")
            row["structure_root_paths"] = roots
            stable_id = source_id(pid)
            with tempfile.TemporaryDirectory(prefix="structure-import-", dir=directory) as temp:
                path = Path(temp) / "source.zip"
                path.write_bytes(blob)
                run = subprocess.run([sys.executable, str(ROOT / "scripts/import-nexus-source-packs.py"),
                    "--archive", str(path), "--source-id", stable_id, "--url", row["url"],
                    "--license", license_info.get("id") or "unknown", "--revision", version["id"],
                    "--title", row["title"], "--output", str(catalog)], capture_output=True, text=True, cwd=ROOT)
            row["prepared"] = run.returncode == 0
            if not row["prepared"]:
                row["preparation_error"] = run.stderr[-1200:]
            else:
                index = json.loads(catalog.read_text(encoding="utf-8"))
                entry = next(item for item in index["sources"] if item["id"] == stable_id)
                entry.update({"canonical_id": pid, "assigned_role": "structure", "author": row["author"],
                              "source_url": row["source_url"], "license_details": license_info,
                              "local_only": True, "upstream_artifact_url": file["url"],
                              "archive_bytes": len(blob), "evidence_count": len(roots)})
                write_json(catalog, index)
                row["source_id"] = stable_id
            if url_key:
                upstream.add(url_key)
            state["projects"].append(row)
        except Exception as error:
            row["rejection"] = str(error)[:700]
            state["rejected"].append(row)
        covered.add(identity(pid))
        if probed % 10 == 0:
            checkpoint("surveying")
        time.sleep(.2)
    checkpoint("complete")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
