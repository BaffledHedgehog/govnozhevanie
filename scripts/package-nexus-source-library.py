#!/usr/bin/env python3
"""Package exactly the indexed native Nexus source assets for a server or laptop.

No recursive workspace scan: worlds, credentials, downloaded mods and unrelated
configuration never enter this archive. The native audit remains the authority
for compatibility; this step verifies identity, counts and exact file hashes.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def member(archive: zipfile.ZipFile, name: str, data: bytes) -> None:
    info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
    info.compress_type = zipfile.ZIP_DEFLATED
    info.external_attr = 0o100644 << 16
    archive.writestr(info, data, compresslevel=6)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--catalog", type=Path,
                        default=ROOT / "server/config/govnoshevanie2/nexus-import/catalog.json")
    parser.add_argument("--output", type=Path, default=ROOT / "build/nexus-source-library.zip")
    parser.add_argument("--prefix", choices=("config/govnoshevanie2/nexus-import",
                                             "workspace/server/config/govnoshevanie2/nexus-import"),
                        default="config/govnoshevanie2/nexus-import")
    options = parser.parse_args()
    catalog, output = options.catalog.resolve(), options.output.resolve()
    raw_index = catalog.read_bytes()
    value = json.loads(raw_index)
    if len(raw_index) > 4_000_000 or value.get("schema") != 1 or not isinstance(value.get("native_data_version"), int):
        parser.error("a bounded native-prepared catalog is required")
    rows = value.get("sources")
    if not isinstance(rows, list) or not 1 <= len(rows) <= 10000:
        parser.error("catalog must contain 1..10000 source projects")
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.is_symlink():
        parser.error("output must not be a symlink")
    temporary = output.with_name(output.name + ".partial")
    if temporary.is_symlink():
        parser.error("temporary output must not be a symlink")
    files, source_ids = {}, set()
    for row in rows:
        filename = row.get("asset", "")
        if not re.fullmatch(r"[a-z0-9][a-z0-9_.-]{0,127}\.json", filename):
            parser.error("invalid source asset name")
        if filename in files or row["id"] in source_ids:
            parser.error("duplicate source asset or source ID")
        source_ids.add(row["id"])
        files[filename] = row
    manifest = {"schema": 1, "native_data_version": value["native_data_version"],
                "catalog_sha256": sha256(raw_index), "source_projects": len(rows),
                "feature_projects": sum(row["features"] > 0 for row in rows),
                "structure_projects": sum(row["structures"] > 0 for row in rows),
                "features": sum(row["features"] for row in rows),
                "structures": sum(row["structures"] for row in rows)}
    try:
        with zipfile.ZipFile(temporary, "w") as archive:
            member(archive, options.prefix + "/catalog.json", raw_index)
            for filename, row in sorted(files.items()):
                path = catalog.parent / filename
                if path.is_symlink() or not path.is_file() or path.stat().st_size > 16_000_000:
                    raise ValueError(f"missing, linked or oversized source payload: {filename}")
                data = path.read_bytes()
                if sha256(data) != row["sha256"]:
                    raise ValueError(f"source payload hash mismatch: {filename}")
                payload = json.loads(data)
                if payload.get("schema") != 1 or payload.get("id") != row["id"]:
                    raise ValueError(f"source payload identity mismatch: {filename}")
                if len(payload.get("features", [])) != row["features"] or len(payload.get("structures", [])) != row["structures"]:
                    raise ValueError(f"source payload count mismatch: {filename}")
                if row["features"] + row["structures"] <= 0:
                    raise ValueError(f"empty source project: {filename}")
                member(archive, options.prefix + "/" + filename, data)
            member(archive, options.prefix + "/package-manifest.json",
                   (json.dumps(manifest, sort_keys=True, indent=2) + "\n").encode("utf-8"))
        if sha256(catalog.read_bytes()) != manifest["catalog_sha256"]:
            raise ValueError("source catalog changed during packaging")
        with zipfile.ZipFile(temporary) as archive:
            if archive.testzip() is not None:
                raise ValueError("packaged ZIP checksum validation failed")
        temporary.replace(output)
    finally:
        if temporary.exists():
            temporary.unlink()
    with output.open("rb") as stream:
        manifest.update({"archive": output.name, "bytes": output.stat().st_size,
                         "sha256": hashlib.file_digest(stream, "sha256").hexdigest(),
                         "prefix": options.prefix})
    output.with_suffix(output.suffix + ".json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(manifest))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
