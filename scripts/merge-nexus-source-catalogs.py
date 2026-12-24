#!/usr/bin/env python3
"""Merge only native-prepared local Nexus catalogs, retaining exact asset bytes."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
from urllib.parse import urlparse


def sha256(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def upstream_identity(row: dict) -> str:
    for field in ("upstream_artifact_url", "artifact_url"):
        parts = urlparse(row.get(field, "")).path.split("/")
        if len(parts) > 3 and parts[1] == "data" and re.fullmatch(r"[A-Za-z0-9]{8}", parts[2]):
            return "modrinth:" + parts[2]
    for field in ("modrinth_project_id", "modrinth_id", "canonical_id", "canonical_source_id"):
        raw = row.get(field, "").removeprefix("modrinth:")
        if re.fullmatch(r"[A-Za-z0-9]{8}", raw):
            return "modrinth:" + raw
    return row.get("canonical_id") or row.get("canonical_source_id") or row.get("url") or row["id"]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("catalogs", nargs="+", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    options = parser.parse_args()
    output = options.output.resolve()
    if output.name != "catalog.json":
        parser.error("output must be a catalog.json path")
    rows: dict[str, tuple[dict, Path]] = {}
    projects: set[str] = set()
    inputs: list[dict] = []
    version = None
    for location in options.catalogs:
        catalog = location.resolve()
        value = json.loads(catalog.read_text(encoding="utf-8"))
        current = value.get("native_data_version")
        if value.get("schema") != 1 or not isinstance(current, int) or current <= 0:
            parser.error(f"not a native-prepared catalog: {catalog}")
        if version is not None and version != current:
            parser.error("catalogs have different Minecraft data versions")
        version = current
        for row in value["sources"]:
            identity = upstream_identity(row)
            source_id, filename = row["id"], row["asset"]
            if source_id in rows or identity in projects:
                parser.error(f"duplicate source project: {identity}")
            if not re.fullmatch(r"[a-z0-9][a-z0-9_.-]{0,127}\.json", filename):
                parser.error(f"invalid payload filename: {filename}")
            asset = catalog.parent / filename
            if asset.is_symlink() or not asset.is_file() or asset.stat().st_size > 16_000_000:
                parser.error(f"missing, linked or oversized payload: {asset}")
            if sha256(asset) != row["sha256"]:
                parser.error(f"payload hash mismatch: {asset}")
            payload = json.loads(asset.read_text(encoding="utf-8"))
            if payload.get("schema") != 1 or payload.get("id") != source_id:
                parser.error(f"payload identity mismatch: {asset}")
            if len(payload.get("features", [])) != row["features"] or len(payload.get("structures", [])) != row["structures"]:
                parser.error(f"payload count mismatch: {asset}")
            if row["features"] + row["structures"] <= 0:
                parser.error(f"source contains no native accepted content: {source_id}")
            rows[source_id] = (row, asset)
            projects.add(identity)
        inputs.append({"catalog_sha256": sha256(catalog), "source_count": len(value["sources"])})
    if len(rows) > 10000:
        parser.error("merged catalog exceeds 10,000 projects")
    if not rows:
        parser.error("refusing to install an empty source library")
    feature_projects = sum(row["features"] > 0 for row, _ in rows.values())
    structure_projects = sum(row["structures"] > 0 for row, _ in rows.values())
    result = {"schema": 1, "native_data_version": version, "sources": [row for row, _ in sorted(rows.values(), key=lambda pair: pair[0]["id"])],
              "merged_from": inputs, "source_count": len(rows)}
    encoded = (json.dumps(result, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
    if len(encoded) > 4_000_000:
        parser.error("merged index exceeds runtime byte limit")
    output.parent.mkdir(parents=True, exist_ok=True)
    for row, asset in rows.values():
        destination = output.parent / row["asset"]
        if destination.resolve() != asset.resolve():
            if destination.is_symlink():
                parser.error(f"refusing linked output payload: {destination}")
            temporary = destination.with_suffix(".json.tmp")
            shutil.copyfile(asset, temporary)
            if sha256(temporary) != row["sha256"]:
                raise RuntimeError(f"copied payload hash mismatch: {destination}")
            temporary.replace(destination)
    temporary = output.with_suffix(".json.tmp")
    temporary.write_bytes(encoded)
    temporary.replace(output)
    print(json.dumps({"status": "merged_native_catalog", "source_count": len(rows),
                      "feature_projects": feature_projects, "structure_projects": structure_projects,
                      "target_500_plus_500_distinct_met": len(rows) >= 1000 and feature_projects >= 500 and structure_projects >= 500,
                      "features": sum(row["features"] for row, _ in rows.values()),
                      "structures": sum(row["structures"] for row, _ in rows.values()), "native_data_version": version,
                      "output": str(output)}, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
