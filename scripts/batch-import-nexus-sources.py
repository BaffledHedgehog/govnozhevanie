#!/usr/bin/env python3
"""Prepare a bounded local Nexus source candidate catalog from pinned ledgers.

Archives are downloaded one at a time, hash checked before use, passed only as
ZIP data to import-nexus-source-packs.py, and removed immediately afterward.
Candidate preparation is not a native codec acceptance claim.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import urllib.request
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
FEATURE_LEDGER = ROOT / "research/nexus-import/feature-candidates.json"
STRUCTURE_LEDGER = ROOT / "research/nexus-import/structure-import-shortlist.json"
STRUCTURE_VERIFIED = ROOT / "research/nexus-import/structure-source-verified.json"
SELECTED_MANIFEST = ROOT / "research/nexus-import/selected-projects.json"
IMPORTER = ROOT / "scripts/import-nexus-source-packs.py"
DEFAULT_OUTPUT = ROOT / ".tools/nexus-source-research/batch-v5/catalog.json"
IMPORTER_SCHEMA = 5
PERMISSIVE_LICENSES = {"MIT", "Apache-2.0", "CC0", "CC0-1.0"}
MAX_ARCHIVE_BYTES = 10_000_000
MAX_ENTRIES = 20_000
HASH_RE = re.compile(r"^[0-9a-f]{64}$")


def canonical_source_id(canonical_id: str) -> str:
    match = re.fullmatch(r"(?:modrinth:)?([A-Za-z0-9]{8})", canonical_id)
    if not match:
        raise ValueError(f"unsupported canonical project ID: {canonical_id}")
    short_hash=hashlib.sha256(canonical_id.encode("ascii")).hexdigest()[:8]
    return "modrinth-" + match.group(1).lower() + "-" + short_hash


def read_candidates(manifest_path: Path = SELECTED_MANIFEST) -> tuple[list[dict], dict]:
    features = json.loads(FEATURE_LEDGER.read_text(encoding="utf-8"))
    structures = json.loads(STRUCTURE_VERIFIED.read_text(encoding="utf-8"))
    feature_rows: dict[str, list[dict]] = {}
    for row in features.get("feature_candidates", []):
        canonical = row.get("canonical_id", "")
        canonical = canonical if canonical.startswith("modrinth:") else "modrinth:" + canonical
        feature_rows.setdefault(canonical, []).append(row)
    structure_rows = {row.get("canonical_id", ""): row for row in structures.get("source_projects", [])}
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if manifest.get("schema_version") != 1 or not isinstance(manifest.get("projects"), list):
        raise ValueError("selected-projects manifest must use schema_version 1 with a projects array")
    result: list[dict] = []
    seen: set[str] = set()
    for row in manifest["projects"]:
        canonical = row.get("canonical_id", "")
        canonical = canonical if canonical.startswith("modrinth:") else "modrinth:" + canonical
        if canonical in seen:
            raise ValueError(f"duplicate canonical project in selection: {canonical}")
        seen.add(canonical)
        role = row.get("assigned_role")
        if role not in ("feature", "structure"):
            raise ValueError(f"invalid selected role for {canonical}: {role}")
        artifact = row.get("artifact") or {}
        ledger_row = None
        if role == "feature":
            matches = feature_rows.get(canonical, [])
            ledger_row = next((x for x in matches if (x.get("version_or_artifact_pin") or {}).get("sha256") == artifact.get("sha256")
                               and (x.get("version_or_artifact_pin") or {}).get("version_id") == artifact.get("version_id")), None)
        else:
            candidate = structure_rows.get(canonical)
            pin = (candidate or {}).get("artifact_pin") or {}
            if candidate and pin.get("sha256") == artifact.get("sha256") and candidate.get("pinned_version_id") == artifact.get("version_id"):
                ledger_row = candidate
        if ledger_row is None:
            raise ValueError(f"selected artifact does not match the pinned research ledger: {canonical}")
        license_value = row.get("license", "")
        license_id = license_value.get("id", "") if isinstance(license_value, dict) else license_value
        if not isinstance(license_id, str) or not license_id.strip():
            raise ValueError(f"selected source has no recorded license label: {canonical}")
        if role == "feature" and isinstance(ledger_row.get("license"), str) and ledger_row.get("license") != license_id:
            raise ValueError(f"feature license disagrees with source ledger: {canonical}")
        if role == "structure" and isinstance(ledger_row.get("license"), dict):
            ledger_license = ledger_row["license"].get("id", "")
            if ledger_license and ledger_license != license_id:
                raise ValueError(f"structure license disagrees with source ledger: {canonical}")
        counts = row.get("evidence_counts") or {}
        evidence_count = sum(value for key, value in counts.items() if isinstance(value, int))
        result.append({
            "canonical_id": canonical, "title": row.get("title", ""), "project_url": row.get("url", ""),
            "artifact_url": artifact.get("url", ""), "artifact_sha256": artifact.get("sha256", ""),
            "artifact_bytes": artifact.get("bytes"), "revision": artifact.get("version_id", ""),
            "version_name": artifact.get("version", ""), "license": license_id,
            "license_details": license_value, "source_url": row.get("source_url"),
            "kind": role, "evidence_count": evidence_count, "local_only": True,
        })
    counts = {role: sum(row["kind"] == role for row in result) for role in ("feature", "structure")}
    if len(result) != 1000 or counts != {"feature": 500, "structure": 500}:
        raise ValueError(f"selected-projects must prove exactly 500 disjoint feature and 500 structure projects; got {counts}")
    if len(seen) != len(result):
        raise ValueError("selected project roles are not disjoint")
    source_ids: dict[str, str] = {}
    for candidate in result:
        candidate["source_id"] = canonical_source_id(candidate["canonical_id"])
        previous=source_ids.get(candidate["source_id"])
        if previous is not None and previous!=candidate["canonical_id"]:
            raise ValueError(f"stable source ID collision between {previous} and {candidate['canonical_id']}")
        source_ids[candidate["source_id"]]=candidate["canonical_id"]
    return result, manifest


def read_supplemental_candidates(manifest_path: Path) -> tuple[list[dict], dict]:
    """Load explicitly unassigned reserve projects without relaxing primary quotas."""
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if manifest.get("schema_version") != 1 or not isinstance(manifest.get("projects"), list):
        raise ValueError("supplemental manifest must use schema_version 1 with a projects array")
    primary = json.loads(SELECTED_MANIFEST.read_text(encoding="utf-8"))
    primary_ids = set()
    for row in primary.get("projects", []):
        raw = row.get("canonical_id", "")
        primary_ids.add((raw if raw.startswith("modrinth:") else "modrinth:" + raw).lower())
    result: list[dict] = []
    seen: set[str] = set()
    for row in manifest["projects"]:
        research_canonical = row.get("canonical_id", "")
        modrinth_id = row.get("modrinth_id", "")
        if not isinstance(modrinth_id, str) or not re.fullmatch(r"[A-Za-z0-9]{8}", modrinth_id):
            raise ValueError(f"supplemental project has invalid Modrinth ID: {research_canonical}")
        canonical = "modrinth:" + modrinth_id
        if not isinstance(research_canonical, str) or research_canonical.lower() != canonical.lower():
            raise ValueError(f"supplemental canonical ID does not match Modrinth ID: {research_canonical}")
        canonical_key = canonical.lower()
        if canonical_key in primary_ids:
            raise ValueError(f"supplemental project duplicates primary selection: {canonical}")
        if canonical_key in seen:
            raise ValueError(f"duplicate supplemental canonical project: {canonical}")
        seen.add(canonical_key)
        if row.get("assigned_role") != "unassigned-reserve":
            raise ValueError(f"supplemental project is not an unassigned reserve: {canonical}")
        roles = row.get("roles")
        pins = row.get("artifact_pins") or {}
        if not isinstance(roles, list) or not roles or any(role not in ("feature", "structure") for role in roles):
            raise ValueError(f"supplemental project has no supported source roles: {canonical}")
        # A feature-first provisional assignment preserves inspected native feature
        # sources for audit; structure-only candidates remain structures.
        role = "feature" if "feature" in roles else "structure"
        pin = pins.get(role)
        if not isinstance(pin, dict):
            raise ValueError(f"supplemental source has no {role} artifact pin: {canonical}")
        artifact_url = pin.get("url", "")
        path_parts = [part for part in urlparse(artifact_url).path.split("/") if part]
        try:
            data_index = path_parts.index("data")
        except ValueError:
            raise ValueError(f"supplemental artifact URL lacks Modrinth data ID: {canonical}") from None
        if data_index + 1 >= len(path_parts) or path_parts[data_index + 1] != modrinth_id:
            raise ValueError(f"supplemental artifact URL project ID differs from pinned Modrinth ID: {canonical}")
        license_value = row.get("license") or row.get("license_id", "")
        license_id = license_value.get("id", "") if isinstance(license_value, dict) else license_value
        if not isinstance(license_id, str) or not license_id.strip():
            raise ValueError(f"supplemental source has no recorded license label: {canonical}")
        evidence = row.get("evidence") or []
        evidence_count = 0
        for item in evidence:
            counts = item.get("evidence_counts") or {}
            evidence_count += sum(value for value in counts.values() if isinstance(value, int))
        result.append({
            "canonical_id": canonical, "research_canonical_id": research_canonical,
            "modrinth_id": modrinth_id, "title": row.get("title", ""),
            "project_url": row.get("url", ""), "artifact_url": artifact_url,
            "artifact_sha256": pin.get("sha256", ""), "artifact_bytes": pin.get("bytes"),
            "revision": pin.get("version_id", ""), "version_name": pin.get("version", ""),
            "license": license_id, "license_details": license_value,
            "source_url": row.get("source_url"), "kind": role,
            "evidence_count": evidence_count, "local_only": True,
        })
    if not result:
        raise ValueError("supplemental manifest contains no reserve candidates")
    result_ids = [candidate["canonical_id"].lower() for candidate in result]
    if len(result_ids) != len(set(result_ids)):
        raise ValueError("supplemental manifest contains duplicate normalized project IDs")
    return result, manifest


def validate_candidate(candidate: dict) -> tuple[bool, str]:
    if not candidate["license"]:
        return False, "source license label is missing"
    if not candidate["revision"] or not candidate["artifact_url"]:
        return False, "ledger has no immutable artifact revision or URL"
    if not HASH_RE.fullmatch(candidate["artifact_sha256"]):
        return False, "ledger has no exact SHA-256 receipt"
    declared = candidate.get("artifact_bytes")
    if declared is not None and (not isinstance(declared, int) or declared < 0 or declared > MAX_ARCHIVE_BYTES):
        return False, f"archive exceeds {MAX_ARCHIVE_BYTES} byte per-artifact bound"
    try:
        candidate["source_id"] = canonical_source_id(candidate["canonical_id"])
    except ValueError as exc:
        return False, str(exc)
    return True, ""


def download_verified(candidate: dict, directory: Path, byte_budget: dict[str, int]) -> Path:
    target = directory / "source.zip"
    request = urllib.request.Request(candidate["artifact_url"], headers={"User-Agent": "Govnoshevanie2-NexusResearch/1"})
    digest = hashlib.sha256()
    size = 0
    with urllib.request.urlopen(request, timeout=30) as response, target.open("wb") as output:
        declared = response.headers.get("Content-Length")
        if declared is not None and int(declared) > MAX_ARCHIVE_BYTES:
            raise ValueError(f"HTTP content length exceeds {MAX_ARCHIVE_BYTES} bytes")
        while True:
            remaining=byte_budget["limit"]-byte_budget["used"]
            if remaining<=0:
                raise ValueError(f"invocation download budget reaches {byte_budget['limit']} bytes")
            chunk = response.read(min(64 * 1024,remaining))
            if not chunk:
                break
            byte_budget["used"] += len(chunk)
            size += len(chunk)
            if size > MAX_ARCHIVE_BYTES:
                raise ValueError(f"download exceeds {MAX_ARCHIVE_BYTES} byte per-artifact bound")
            digest.update(chunk)
            output.write(chunk)
            if candidate.get("artifact_bytes") is not None and size==candidate["artifact_bytes"]:
                break
    if candidate.get("artifact_bytes") is not None and size != candidate["artifact_bytes"]:
        raise ValueError(f"download length {size} differs from pinned length {candidate['artifact_bytes']}")
    if digest.hexdigest() != candidate["artifact_sha256"]:
        raise ValueError("download SHA-256 differs from pinned research receipt")
    return target


def remove_zero_content_asset(output: Path, source_id: str) -> None:
    """Undo the child import for a source with no feature or structure assets."""
    root=output.parent.resolve()
    index=json.loads(output.read_text(encoding="utf-8"))
    keep=[]
    for row in index.get("sources",[]):
        if row.get("id")!=source_id:
            keep.append(row);continue
        asset_name=row.get("asset")
        if asset_name==source_id+".json":
            asset_path=root/asset_name
            if asset_path.parent==root and asset_path.is_file() and not asset_path.is_symlink():
                asset_path.unlink()
    index["sources"]=keep
    output.write_text(json.dumps(index,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=None)
    parser.add_argument("--max-sources", type=int, default=1000)
    parser.add_argument("--max-total-download-bytes", type=int, default=1_300_000_000,
                        help="current-generation cumulative bytes across resumptions, including failed attempts")
    parser.add_argument("--prior-download-bytes", type=int, default=0,
                        help="actual bytes transferred by earlier catalog generations")
    parser.add_argument("--max-aggregate-download-bytes", type=int, default=2_600_000_000,
                        help="hard cap for prior-generation bytes plus this generation's transfers")
    parser.add_argument("--timeout", type=int, default=180)
    parser.add_argument("--manifest", type=Path, default=None,
                        help="primary exact 500/500 selection manifest (default)")
    parser.add_argument("--supplemental-manifest", type=Path, default=None,
                        help="explicit unassigned reserve manifest; validates disjointness against the primary selection")
    parser.add_argument("--dry-run", action="store_true", help="validate the exact disjoint selection and hashes without downloading")
    parser.add_argument("--allow-local-only", action="store_true",
                        help="allow exact source licenses beyond MIT/Apache/CC0 for ignored local research outputs")
    parser.add_argument("--retry-rejected", action="store_true",
                        help="retry previously rejected projects; by default each rejection is recorded and skipped")
    options = parser.parse_args()
    if options.manifest is not None and options.supplemental_manifest is not None:
        parser.error("--manifest and --supplemental-manifest are mutually exclusive")
    supplemental_mode = options.supplemental_manifest is not None
    manifest_path = (options.supplemental_manifest if supplemental_mode else
                     options.manifest if options.manifest is not None else SELECTED_MANIFEST)
    output = (options.output or (ROOT / ".tools/nexus-source-research/batch-supplemental/catalog.json"
                                 if supplemental_mode else DEFAULT_OUTPUT)).resolve()
    if (options.max_sources < 1 or options.max_total_download_bytes < 1 or options.timeout < 1
            or options.prior_download_bytes < 0 or options.max_aggregate_download_bytes < 1):
        parser.error("limits must be positive")
    if options.prior_download_bytes > options.max_aggregate_download_bytes:
        parser.error("prior download bytes exceed aggregate download cap")
    output.parent.mkdir(parents=True, exist_ok=True)
    receipt_path = output.parent / "batch-import-receipts.json"
    receipts = json.loads(receipt_path.read_text(encoding="utf-8")) if receipt_path.is_file() else {"schema": 2, "sources": {}}
    if receipts.get("schema") != 2 or not isinstance(receipts.get("sources"), dict):
        parser.error("receipt file has unsupported schema")
    try:
        candidates, manifest = (read_supplemental_candidates(manifest_path.resolve()) if supplemental_mode
                                else read_candidates(manifest_path.resolve()))
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        parser.error(str(exc))
    invalid=[f"{candidate.get('canonical_id')}: {reason}" for candidate in candidates
             for valid,reason in [validate_candidate(candidate)] if not valid]
    if invalid:
        parser.error("selected manifest has sources outside the bounded importer: "+"; ".join(invalid[:8]))
    stable_ids=[candidate["source_id"] for candidate in candidates]
    if len(stable_ids)!=len(set(stable_ids)):
        parser.error("selected manifest has stable source ID collisions")
    if not options.allow_local_only and any(c["license"] not in PERMISSIVE_LICENSES for c in candidates):
        parser.error("selection contains non-allowlisted license labels; use --allow-local-only for private ignored outputs")
    catalog = json.loads(output.read_text(encoding="utf-8")) if output.is_file() else {"schema": 1, "sources": []}
    if catalog.get("schema") != 1 or not isinstance(catalog.get("sources"), list):
        parser.error("output catalog has unsupported schema")
    catalog_rows = {}
    for row in catalog["sources"]:
        source_id=row.get("id")
        if not isinstance(source_id,str) or not source_id or source_id in catalog_rows:
            parser.error(f"output catalog has an invalid or duplicate source ID: {source_id!r}")
        catalog_rows[source_id]=row
    catalog_ids = set(catalog_rows)
    resumed = receipts["sources"]
    candidate_by_id={candidate["source_id"]:candidate for candidate in candidates}
    for source_id, receipt in resumed.items():
        candidate=candidate_by_id.get(source_id)
        if candidate is not None and receipt.get("canonical_id")!=candidate["canonical_id"]:
            parser.error(f"receipt source ID maps to a different canonical project: {source_id}")
    imported = 0
    receipt_bytes=0
    for source_id, receipt in resumed.items():
        used=receipt.get("downloaded_bytes",0) if isinstance(receipt,dict) else None
        if not isinstance(used,int) or used<0:
            parser.error(f"receipt has invalid downloaded_bytes for {source_id}")
        receipt_bytes+=used
    # Legacy rows without receipts can still contribute their complete pinned archive size.
    receipt_keys=set(resumed)
    unreceipted_catalog_bytes=0
    for source_id,row in catalog_rows.items():
        if source_id in receipt_keys:continue
        used=row.get("archive_bytes",0)
        if not isinstance(used,int) or used<0:parser.error(f"catalog has invalid archive_bytes for {source_id}")
        unreceipted_catalog_bytes+=used
    cumulative_before=receipt_bytes+unreceipted_catalog_bytes
    if cumulative_before>options.max_total_download_bytes:
        parser.error(f"recorded current-generation transfers exceed byte budget: {cumulative_before}")
    aggregate_before=options.prior_download_bytes+cumulative_before
    if aggregate_before>options.max_aggregate_download_bytes:
        parser.error(f"prior plus recorded transfers exceed aggregate byte budget: {aggregate_before}")
    byte_budget={"used":cumulative_before,"limit":options.max_total_download_bytes}
    attempted = 0
    skipped_resumed=0
    skipped_rejected=0
    rejected_this_run=0
    if options.dry_run:
        selected_bytes = sum(c.get("artifact_bytes") or 0 for c in candidates)
        role_counts = {role: sum(c["kind"] == role for c in candidates) for role in ("feature", "structure")}
        print(json.dumps({"status":"selection_validated_no_download","selected_count":len(candidates),
                          "selection_mode":"supplemental-reserve" if supplemental_mode else "primary-500-each",
                          "feature_count":role_counts["feature"],"structure_count":role_counts["structure"],
                          "unique_canonical_ids":len({c['canonical_id'].lower() for c in candidates}),
                          "declared_archive_bytes":selected_bytes,"single_archive_limit":MAX_ARCHIVE_BYTES,
                          "cumulative_recorded_download_bytes":cumulative_before,
                          "current_generation_download_budget":options.max_total_download_bytes,
                          "prior_generation_download_bytes":options.prior_download_bytes,
                          "aggregate_downloaded_bytes":aggregate_before,
                          "aggregate_download_budget":options.max_aggregate_download_bytes,
                          "stable_source_ids_unique":len(stable_ids)==len(set(stable_ids)),
                          "all_archive_sizes_within_bound":all((c.get("artifact_bytes") or 0)<=MAX_ARCHIVE_BYTES for c in candidates),
                          "license_policy":"preserve exact source labels; local-only investigation; no redistribution claim",
                          "ledger_pin_matches":True,"primary_canonical_deduplication_checked":supplemental_mode,
                          "manifest":str(manifest_path.resolve())},indent=2))
        return 0
    for candidate in candidates:
        if attempted >= options.max_sources or byte_budget["used"] >= options.max_total_download_bytes:
            break
        valid, reason = validate_candidate(candidate)
        if not valid:
            continue
        source_id = candidate["source_id"]
        if resumed.get(source_id, {}).get("status")=="rejected" and not options.retry_rejected:
            skipped_rejected+=1
            continue
        if source_id in catalog_ids and resumed.get(source_id, {}).get("artifact_sha256") == candidate["artifact_sha256"] \
                and resumed[source_id].get("importer_schema") == IMPORTER_SCHEMA:
            existing=catalog_rows.get(source_id,{})
            asset_path=(output.parent/existing.get("asset","")).resolve()
            expected_asset_hash=existing.get("sha256")
            if (asset_path.parent==output.parent.resolve() and asset_path.is_file()
                    and expected_asset_hash and hashlib.sha256(asset_path.read_bytes()).hexdigest()==expected_asset_hash
                    and expected_asset_hash==resumed[source_id].get("asset_sha256")
                    and existing.get("importer_schema")==IMPORTER_SCHEMA
                    and existing.get("archive_sha256")==candidate["artifact_sha256"]
                    and existing.get("license")==candidate["license"]
                    and existing.get("url")==candidate["project_url"]
                    and existing.get("revision")==candidate["revision"]):
                try:payload=json.loads(asset_path.read_text(encoding="utf-8"))
                except (OSError,ValueError,json.JSONDecodeError):payload={}
                if payload.get("schema")==1 and payload.get("id")==source_id \
                        and isinstance(payload.get("features"),list) and isinstance(payload.get("structures"),list):
                    skipped_resumed+=1
                    continue
        remaining = options.max_total_download_bytes - byte_budget["used"]
        if candidate.get("artifact_bytes") is not None and candidate["artifact_bytes"] > remaining:
            break
        attempted += 1
        bytes_before=byte_budget["used"]
        receipt = {"canonical_id": candidate["canonical_id"], "revision": candidate["revision"],
                   "artifact_sha256": candidate["artifact_sha256"], "status": "rejected", "kind": candidate["kind"]}
        if supplemental_mode:
            receipt["research_canonical_id"] = candidate["research_canonical_id"]
            receipt["modrinth_id"] = candidate["modrinth_id"]
        try:
            with tempfile.TemporaryDirectory(prefix="nexus-source-", dir=output.parent) as temp:
                archive = download_verified(candidate, Path(temp), byte_budget)
                command = [sys.executable, str(IMPORTER), "--archive", str(archive),
                           "--source-id", source_id, "--url", candidate["project_url"],
                           "--title", candidate["title"], "--license", candidate["license"],
                           "--revision", candidate["revision"], "--output", str(output)]
                child_env=os.environ.copy();child_env["PYTHONIOENCODING"]="utf-8"
                run = subprocess.run(command, cwd=ROOT, env=child_env,capture_output=True, text=True,encoding="utf-8",
                                     timeout=options.timeout, check=False)
                if run.returncode != 0:
                    detail = (run.stderr or run.stdout)[-1200:]
                    raise ValueError(f"offline importer exited {run.returncode}: {detail.strip()}")
                summary = json.loads(run.stdout)
                if summary.get("features",0)==0 and summary.get("structures",0)==0:
                    remove_zero_content_asset(output,source_id)
                    raise ValueError("normalized source has zero feature and zero structure additive evidence")
                index_data=json.loads(output.read_text(encoding="utf-8"))
                for index_row in index_data["sources"]:
                    if index_row["id"]==source_id:
                        index_row.update({"local_only":True,"license_details":candidate["license_details"],
                                          "source_url":candidate["source_url"],"assigned_role":candidate["kind"],
                                          "evidence_count":candidate["evidence_count"],
                                          "upstream_artifact_url":candidate["artifact_url"],
                                          "version_name":candidate["version_name"],
                                          "archive_bytes":candidate["artifact_bytes"]})
                        if supplemental_mode:
                            index_row["research_canonical_id"] = candidate["research_canonical_id"]
                            index_row["modrinth_id"] = candidate["modrinth_id"]
                output.write_text(json.dumps(index_data,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
                receipt.update({"status": "candidate_asset_prepared", "features": summary["features"],
                                "structures": summary["structures"], "rejected_features": summary["rejected_features"],
                                "block_tags": summary.get("block_tags",0),
                                "resource_path_aliases": summary.get("resource_path_aliases",0),
                                "relevant_uncompressed_input_bytes": summary.get("relevant_uncompressed_input_bytes",0),
                                "local_only":True,"license":candidate["license"],"importer_schema":IMPORTER_SCHEMA,
                                "asset_sha256": next(row["sha256"] for row in json.loads(output.read_text(encoding="utf-8"))["sources"]
                                                     if row["id"] == source_id)})
                imported += 1
                catalog_ids.add(source_id)
        except Exception as exc:
            receipt["reason"] = str(exc)[:1200]
        if receipt["status"]=="rejected":rejected_this_run+=1
        receipt["downloaded_bytes"]=byte_budget["used"]-bytes_before
        resumed[source_id] = receipt
        receipt_path.write_text(json.dumps(receipts, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({"progress":"project_complete","attempted":attempted,"source_id":source_id,
                          "canonical_id":candidate["canonical_id"],"status":receipt["status"],
                          "prepared_this_run":imported,"rejected_this_run":rejected_this_run,
                          "downloaded_bytes_this_run":byte_budget["used"]-cumulative_before,
                          "current_generation_downloaded_bytes":byte_budget["used"],
                          "aggregate_downloaded_bytes":options.prior_download_bytes+byte_budget["used"]}),flush=True)
    report = {"schema": 1, "result": "candidate_assets_prepared", "selection_mode":"supplemental-reserve" if supplemental_mode else "primary-500-each",
              "ledger_candidate_count": len(candidates),
              "attempted": attempted,"skipped_resumed":skipped_resumed,"skipped_rejected":skipped_rejected,
              "prepared_this_run": imported,"rejected_this_run":rejected_this_run,
              "downloaded_bytes_this_run": byte_budget["used"]-cumulative_before,
              "current_generation_downloaded_bytes":byte_budget["used"],
              "current_generation_download_budget":options.max_total_download_bytes,
              "prior_generation_download_bytes":options.prior_download_bytes,
              "aggregate_downloaded_bytes":options.prior_download_bytes+byte_budget["used"],
              "aggregate_download_budget":options.max_aggregate_download_bytes,
              "catalog_source_count": len(catalog_ids), "native_codec_accepted_count": None,
              "native_codec_status": "not_run", "catalog": str(output), "receipts": str(receipt_path)}
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
