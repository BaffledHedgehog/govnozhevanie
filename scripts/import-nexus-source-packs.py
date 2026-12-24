#!/usr/bin/env python3
"""Convert bounded datapack ZIP resources into Nexus importer catalog JSON.

This script treats archives strictly as data. It never imports or executes code.
It copies JSON definitions for later native codec validation and gzip/base64 NBT
templates into the local ignored `config/govnoshevanie2/nexus-import/catalog.json`.
"""
from __future__ import annotations

import argparse
import base64
import gzip
import hashlib
import io
import json
import re
import sys
import zipfile
from pathlib import Path, PurePosixPath
from nexus_source_feature_refs import FeatureReferenceError, libraryFeatureReferences

MAX_ARCHIVE = 50 * 1024 * 1024
MAX_ENTRIES = 20_000
MAX_JSON = 2 * 1024 * 1024
MAX_NBT = 8 * 1024 * 1024
MAX_TOTAL_OUTPUT = 32 * 1024 * 1024
MAX_RELEVANT_INPUT = 64 * 1024 * 1024
MAX_FEATURES_PER_SOURCE = 64
MAX_UNSUPPORTED_STAGE_REFS = 256
IMPORTER_SCHEMA = 5
GENERATION_STEPS = {
    "raw_generation": 0, "lakes": 1, "local_modifications": 2,
    "underground_structures": 3, "surface_structures": 4,
    "strongholds": 5, "underground_ores": 6,
    "underground_decoration": 7, "fluid_springs": 8,
    "vegetal_decoration": 9, "top_layer_modification": 10,
}
ID_RE = re.compile(r"^[a-z0-9_.-]+(?::[a-z0-9_./-]+)?$")


def fail(message: str) -> "NoReturn":
    raise ValueError(message)


def source_id(path: str) -> str:
    """Use a deterministic escaped source path, independent of ZIP order."""
    return path.lower().replace("\\", "/")


def safe_name(name: str) -> PurePosixPath:
    path = PurePosixPath(name)
    if path.is_absolute() or any(part in ("", ".", "..") for part in path.parts):
        fail(f"unsafe archive member path: {name!r}")
    if "\\" in name or "\x00" in name:
        fail(f"unsafe archive member path: {name!r}")
    return path


def registry_file(path: PurePosixPath) -> tuple[str, str] | None:
    parts = path.parts
    if len(parts) < 4 or parts[0] != "data" or not parts[-1].endswith(".json"):
        return None
    namespace = parts[1]
    if not re.fullmatch(r"[a-z0-9_.-]+", namespace):
        return None
    rest = parts[2:]
    for kind in ("worldgen/placed_feature", "worldgen/configured_feature", "worldgen/feature", "worldgen/structure"):
        prefix = tuple(kind.split("/"))
        if rest[:len(prefix)] != prefix or len(rest) <= len(prefix):
            continue
        resource_path = "/".join(rest[len(prefix):])
        if not resource_path.endswith(".json"):
            continue
        resource_path = resource_path[:-5]
        if kind in ("worldgen/placed_feature", "worldgen/configured_feature", "worldgen/feature"):
            return "feature", f"{namespace}:{resource_path}"
        return "structure", f"{namespace}:{resource_path}"
    return None


def read_bounded(zf: zipfile.ZipFile, info: zipfile.ZipInfo, limit: int) -> bytes:
    if info.file_size > limit:
        fail(f"{info.filename}: uncompressed size {info.file_size} exceeds {limit}")
    data = zf.read(info)
    if len(data) != info.file_size:
        fail(f"{info.filename}: inconsistent extracted length")
    return data


def generation_step(value: object, path: str) -> int:
    if not isinstance(value, str):
        fail(f"{path}: generation step must be a string")
    key = value.lower().removeprefix("minecraft:")
    if key not in GENERATION_STEPS:
        fail(f"{path}: unsupported generation step {value!r}")
    return GENERATION_STEPS[key]


def placed_feature_ids(value: object) -> list[str]:
    """Extract only values in biome feature holder-set positions."""
    if isinstance(value, str):
        return [value]
    if isinstance(value, list):
        return [item for item in value if isinstance(item, str)]
    return []


def inferred_placement(configured: dict) -> tuple[list[dict], int, str]:
    feature_type = configured.get("type", "")
    if isinstance(configured.get("config"), dict):
        feature_type = configured["config"].get("type", feature_type)
    kind = feature_type.rsplit(":", 1)[-1] if isinstance(feature_type, str) else ""
    if "ore" in kind or kind in {"geode", "cave_vines", "pointed_dripstone"}:
        return ([{"type": "minecraft:count", "count": 1},
                 {"type": "minecraft:in_square"},
                 {"type": "minecraft:height_range", "height": {
                     "type": "minecraft:uniform", "min_inclusive": {"above_bottom": 8},
                     "max_inclusive": {"below_top": 8}}},
                 {"type": "minecraft:biome"}],
                GENERATION_STEPS["underground_ores"],
                "inferred bounded underground placement for an orphan ore/underground feature")
    return ([{"type": "minecraft:rarity_filter", "chance": 8},
             {"type": "minecraft:in_square"},
             {"type": "minecraft:heightmap", "heightmap": "WORLD_SURFACE_WG"},
             {"type": "minecraft:biome"}],
            GENERATION_STEPS["vegetal_decoration"],
            "inferred sparse surface/tree/flora placement for a configured-feature orphan")


def reviewed_standalone_templates(adapter: dict) -> list[dict]:
    """Only explicitly reviewed buildings become standalone roots, never all orphan NBT."""
    records = adapter.get("standalone_templates", [])
    if not isinstance(records, list) or len(records) > 16:
        fail("adapter standalone_templates must contain at most 16 reviewed templates")
    seen = set()
    for record in records:
        if not isinstance(record, dict):
            fail("standalone template review must be an object")
        template_id = record.get("id")
        if not isinstance(template_id, str) or ":" not in template_id or not ID_RE.fullmatch(template_id):
            fail("standalone template review requires a namespaced template id")
        if template_id in seen:
            fail(f"duplicate standalone template review: {template_id}")
        seen.add(template_id)
        if record.get("kind") not in {"complete_building", "adapted_building_component"}:
            fail(f"{template_id}: unsupported standalone adaptation kind")
        evidence = record.get("evidence")
        if not isinstance(evidence, str) or not 16 <= len(evidence.strip()) <= 2000:
            fail(f"{template_id}: standalone adaptation requires explicit review evidence")
        if not isinstance(record.get("bake_jigsaws", False), bool):
            fail(f"{template_id}: bake_jigsaws must be boolean")
    return records


def bake_standalone_jigsaws(encoded: str, nbtlib) -> tuple[str, int]:
    """Keep authored final states while explicitly detaching a reviewed building component."""
    raw = gzip.decompress(base64.b64decode(encoded, validate=True))
    template = nbtlib.File.parse(io.BytesIO(raw))
    palettes = template.get("palettes")
    if palettes is None:
        palette = template.get("palette")
        if palette is None:
            fail("reviewed standalone template has no block palette")
        palettes = [palette]
    if not palettes or any(len(palette) != len(palettes[0]) for palette in palettes):
        fail("reviewed standalone template has inconsistent palettes")
    replacements = {}
    baked = 0
    for block in template.get("blocks", []):
        tile = block.get("nbt")
        if tile is None or str(tile.get("id", "")) != "minecraft:jigsaw":
            continue
        final = str(tile.get("final_state", "minecraft:air"))
        # NBT suffixes require a real block-entity adapter, rather than silently losing data.
        match = re.fullmatch(r"([a-z0-9_.-]+:[a-z0-9_./-]+)(?:\[([a-z0-9_=,.-]+)\])?", final)
        if match is None:
            fail(f"unsupported jigsaw final_state in standalone adaptation: {final}")
        properties = {}
        if match.group(2):
            for entry in match.group(2).split(","):
                pair = entry.split("=")
                if len(pair) != 2 or not all(pair) or pair[0] in properties:
                    fail(f"invalid jigsaw final_state properties: {final}")
                properties[pair[0]] = pair[1]
        if final not in replacements:
            index = len(palettes[0])
            for palette in palettes:
                state = nbtlib.Compound({"Name": nbtlib.String(match.group(1))})
                if properties:
                    state["Properties"] = nbtlib.Compound({key: nbtlib.String(value) for key, value in properties.items()})
                palette.append(state)
            replacements[final] = index
        block["state"] = nbtlib.Int(replacements[final])
        del block["nbt"]
        baked += 1
    stream = io.BytesIO()
    template.write(stream)
    data = stream.getvalue()
    if len(data) > MAX_NBT:
        fail("baked standalone template exceeds the NBT input bound")
    return base64.b64encode(gzip.compress(data, mtime=0)).decode("ascii"), baked


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--archive", required=True, type=Path)
    ap.add_argument("--source-id", required=True)
    ap.add_argument("--url", required=True)
    ap.add_argument("--license", required=True)
    ap.add_argument("--revision", required=True, help="immutable release/version or commit")
    ap.add_argument("--title", help="human-readable project title from the pinned ledger")
    ap.add_argument("--adapter-json", type=Path, help="explicit source-specific remap adapter JSON")
    ap.add_argument("--output", type=Path,
                    default=Path(".tools/nexus-source-research/compiled/catalog.json"))
    ap.add_argument("--stage", type=int,
                    help="override source biome-derived generation step for imported features")
    args = ap.parse_args()
    if not re.fullmatch(r"[a-z0-9][a-z0-9_.-]{0,63}", args.source_id):
        fail("--source-id must be a short lowercase stable key")
    if args.stage is not None and (args.stage < 0 or args.stage > 10):
        fail("--stage must be in [0, 10]")
    if not args.archive.is_file() or args.archive.stat().st_size > MAX_ARCHIVE:
        fail("archive is absent or exceeds the 50 MiB compressed input bound")
    archive_hash = hashlib.sha256(args.archive.read_bytes()).hexdigest()
    adapter = {}
    adapter_hash = None
    if args.adapter_json:
        adapter_bytes = args.adapter_json.read_bytes()
        if len(adapter_bytes) > 64 * 1024:
            fail("adapter JSON exceeds 64 KiB")
        adapter_hash = hashlib.sha256(adapter_bytes).hexdigest()
        adapter = json.loads(adapter_bytes.decode("utf-8-sig"))
        if not isinstance(adapter, dict):
            fail("adapter JSON root must be an object")
        pool_remap = adapter.get("pool_remap", {})
        if not isinstance(pool_remap, dict) or not all(isinstance(k, str) and isinstance(v, str) for k, v in pool_remap.items()):
            fail("adapter pool_remap must map string IDs to string IDs")
    else:
        pool_remap = {}
    standalone_reviews = reviewed_standalone_templates(adapter)
    block_remap = adapter.get("block_remap", {})
    if not isinstance(block_remap, dict) or len(block_remap) > 1024 or not all(
            isinstance(key, str) and ":" in key and ID_RE.fullmatch(key)
            and isinstance(value, str) and ":" in value and ID_RE.fullmatch(value)
            for key, value in block_remap.items()):
        fail("adapter block_remap must contain at most 1024 namespaced block-ID pairs")
    if block_remap and (not isinstance(adapter.get("material_remap_evidence"), str)
                        or not 16 <= len(adapter["material_remap_evidence"].strip()) <= 4000):
        fail("adapter block_remap requires material_remap_evidence")
    features: list[dict] = []
    feature_rejections: list[dict] = []
    configured_features: dict[str, dict] = {}
    placed_features: dict[str, dict] = {}
    rejected_placed_features: dict[str, str] = {}
    rejected_configured_features: dict[str, str] = {}
    structure_defs: dict[str, dict] = {}
    pools: dict[str, dict] = {}
    processors: dict[str, dict] = {}
    templates: dict[str, dict] = {}
    template_infos: dict[str, tuple[str, str]] = {}
    source_block_tags: dict[str, dict] = {}
    source_block_tag_paths: dict[str, str] = {}
    block_tag_path_aliases: list[dict] = []
    resource_path_aliases: list[dict] = []
    configured_feature_priorities: dict[str, int] = {}
    source_stage_evidence: dict[str, list[dict]] = {}
    source_stage_warnings: list[dict] = []
    ignored_trailing_empty_source_stages: list[dict] = []
    unsupported_stage_by_feature: dict[str, list[dict]] = {}
    resource_rejections: list[dict] = []
    resource_warnings: list[dict] = []
    rejected_templates: dict[str, str] = {}
    rejected_pools: dict[str, str] = {}
    rejected_processors: dict[str, str] = {}
    try:
        import nbtlib
    except ImportError:
        nbtlib = None
    output_bytes = 0
    relevant_input_bytes = 0

    def account_relevant(size: int, path: str) -> None:
        nonlocal relevant_input_bytes
        relevant_input_bytes += size
        if relevant_input_bytes > MAX_RELEVANT_INPUT:
            fail(f"relevant uncompressed source data exceeds 64 MiB while reading {path}")

    def read_json_resource(zf: zipfile.ZipFile, info: zipfile.ZipInfo, path: str,
                           kind: str, warning_only: bool = False) -> tuple[bytes | None, object | None]:
        try:
            raw = read_bounded(zf, info, MAX_JSON)
        except ValueError as exc:
            (resource_warnings if warning_only else resource_rejections).append(
                {"source_path": path, "kind": kind, "reason": str(exc)[:500]})
            return None, None
        account_relevant(len(raw), path)
        try:
            value = json.loads(raw.decode("utf-8-sig"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            (resource_warnings if warning_only else resource_rejections).append(
                {"source_path": path, "kind": kind, "reason": f"invalid UTF-8/JSON: {exc}"[:500]})
            return None, None
        return raw, value

    with zipfile.ZipFile(args.archive) as zf:
        entries = zf.infolist()
        if len(entries) > MAX_ENTRIES:
            fail(f"archive has more than {MAX_ENTRIES} entries")
        seen: set[str] = set()
        for info in entries:
            if info.is_dir():
                continue
            path = safe_name(info.filename)
            canonical = path.as_posix()
            if canonical in seen:
                fail(f"duplicate archive path: {canonical}")
            seen.add(canonical)
            desc = registry_file(path)
            if (len(path.parts) >= 5 and path.parts[0] == "data" and
                    path.parts[2:4] == ("worldgen", "biome") and path.suffix == ".json"):
                _, value = read_json_resource(zf, info, canonical, "biome_stage_metadata", warning_only=True)
                if value is None:
                    continue
                stages = value.get("features") if isinstance(value, dict) else None
                if isinstance(stages, list):
                    for step, refs in enumerate(stages):
                        if step >= 11:
                            if isinstance(refs, list) and not refs:
                                ignored_trailing_empty_source_stages.append({
                                    "source_path": canonical, "source_index": step,
                                    "reason": "empty source stage beyond native generation-step range"})
                                continue
                            feature_ids = sorted(set(placed_feature_ids(refs))) if isinstance(refs, list) else []
                            warning = {
                                "source_path": canonical, "source_index": step,
                                "reason": "nonempty source stage is beyond native generation-step range; no stage inferred",
                                "feature_ref_count": len(feature_ids),
                                "feature_refs": feature_ids[:MAX_UNSUPPORTED_STAGE_REFS],
                            }
                            if len(feature_ids) > MAX_UNSUPPORTED_STAGE_REFS:
                                warning["feature_refs_truncated"] = True
                            source_stage_warnings.append(warning)
                            for feature_id in feature_ids[:MAX_UNSUPPORTED_STAGE_REFS]:
                                unsupported_stage_by_feature.setdefault(feature_id, []).append({
                                    "source_path": canonical, "source_index": step,
                                    "reason": warning["reason"]})
                            continue
                        if not isinstance(refs, list):
                            resource_warnings.append({"source_path": canonical, "kind": "biome_stage_metadata",
                                                      "source_index": step,
                                                      "reason": "biome feature stage is not an array; no stage inferred"})
                            continue
                        for feature_id in placed_feature_ids(refs):
                            source_stage_evidence.setdefault(feature_id, []).append({
                                "stage": step, "source_path": canonical,
                                "source_kind": "worldgen/biome.features"})
                else:
                    resource_warnings.append({"source_path": canonical, "kind": "biome_stage_metadata",
                                              "reason": "biome features is absent or not an array; no stage inferred"})
            elif (len(path.parts) >= 5 and path.parts[0] == "data" and
                    path.parts[2] in ("forge", "neoforge") and
                    path.parts[3] == "biome_modifier" and path.suffix == ".json"):
                _, value = read_json_resource(zf, info, canonical, "biome_modifier_stage_metadata", warning_only=True)
                if value is None:
                    continue
                kind = value.get("type", "") if isinstance(value, dict) else ""
                if isinstance(kind, str) and kind.rsplit(":", 1)[-1] == "add_features":
                    feature_ids = placed_feature_ids(value.get("features"))
                    if not feature_ids:
                        resource_warnings.append({"source_path": canonical, "kind": "biome_modifier_stage_metadata",
                                                  "reason": "add_features modifier has no string feature IDs; no stage inferred"})
                    try:
                        step = generation_step(value.get("step"), canonical)
                    except ValueError as exc:
                        resource_warnings.append({"source_path": canonical, "kind": "biome_modifier_stage_metadata",
                                                  "reason": str(exc)[:500], "feature_refs": feature_ids[:256],
                                                  "feature_ref_count": len(feature_ids)})
                    else:
                        for feature_id in feature_ids:
                            source_stage_evidence.setdefault(feature_id, []).append({
                                "stage": step, "source_path": canonical,
                                "source_kind": "forge/neoforge add_features biome modifier"})
                elif not isinstance(value, dict):
                    resource_warnings.append({"source_path": canonical, "kind": "biome_modifier_stage_metadata",
                                              "reason": "biome modifier root is not an object; no stage inferred"})
            elif desc and desc[0] == "feature":
                raw, value = read_json_resource(zf, info, canonical, "feature_json")
                if value is None:
                    continue
                if "/worldgen/placed_feature/" in canonical:
                    if not isinstance(value, dict):
                        reason = "placed feature JSON root is not an object"
                        rejected_placed_features[desc[1]] = reason
                        resource_rejections.append({"source_path": canonical, "kind": "placed_feature_json",
                                                    "id": desc[1], "reason": reason})
                        continue
                    placed_features[desc[1]] = {"value": value, "source_path": canonical,
                                                "sha256": hashlib.sha256(raw).hexdigest()}
                else:
                    if not isinstance(value, dict):
                        reason = "configured feature JSON root is not an object"
                        rejected_configured_features[desc[1]] = reason
                        resource_rejections.append({"source_path": canonical, "kind": "configured_feature_json",
                                                    "id": desc[1], "reason": reason})
                        continue
                    priority=2 if "/worldgen/feature/" in canonical else 1
                    old=configured_feature_priorities.get(desc[1],0)
                    record={"value":value,"source_path":canonical,"sha256":hashlib.sha256(raw).hexdigest()}
                    if priority>old:
                        if old:resource_path_aliases.append({"id":desc[1],"ignored_path":configured_features[desc[1]]["source_path"],
                            "selected_path":canonical,"reason":"native worldgen/feature path supersedes legacy configured_feature path"})
                        configured_features[desc[1]]=record;configured_feature_priorities[desc[1]]=priority
                    elif priority<old:
                        resource_path_aliases.append({"id":desc[1],"ignored_path":canonical,
                            "selected_path":configured_features[desc[1]]["source_path"],
                            "reason":"native worldgen/feature path supersedes legacy configured_feature path"})
                    else:
                        fail(f"{canonical}: duplicate configured feature ID {desc[1]} at equal path priority")
            elif desc and desc[0] == "structure":
                raw, value = read_json_resource(zf, info, canonical, "structure_json")
                if value is None:
                    continue
                structure_defs[desc[1]] = {"id": desc[1], "value": value,
                                           "source_path": canonical,
                                           "sha256": hashlib.sha256(raw).hexdigest()}
            elif len(path.parts) >= 5 and path.parts[0] == "data" and path.parts[2:4] == ("worldgen", "template_pool") and path.suffix == ".json":
                pool_id = path.parts[1] + ":" + "/".join(path.parts[4:])[:-5]
                raw, value = read_json_resource(zf, info, canonical, "template_pool_json")
                if value is None:
                    rejected_pools[pool_id] = "pool resource JSON was malformed or exceeded the per-resource bound"
                    continue
                if not isinstance(value, dict):
                    rejected_pools[pool_id] = "pool JSON root is not an object"
                    resource_rejections.append({"source_path": canonical, "kind": "template_pool_json",
                                                "id": pool_id, "reason": rejected_pools[pool_id]})
                    continue
                pools[pool_id] = value
            elif len(path.parts) >= 5 and path.parts[0] == "data" and path.parts[2:4] == ("worldgen", "processor_list") and path.suffix == ".json":
                processor_id = path.parts[1] + ":" + "/".join(path.parts[4:])[:-5]
                raw, value = read_json_resource(zf, info, canonical, "processor_list_json")
                if value is None:
                    rejected_processors[processor_id] = "processor resource JSON was malformed or exceeded the per-resource bound"
                    continue
                processors[processor_id] = value
            elif len(path.parts) >= 5 and path.parts[0] == "data" and path.parts[2] == "tags" and path.parts[3] in ("block", "blocks") and path.suffix == ".json":
                raw = read_bounded(zf, info, MAX_JSON)
                account_relevant(len(raw), canonical)
                try:
                    value = json.loads(raw.decode("utf-8-sig"))
                except (UnicodeDecodeError, json.JSONDecodeError) as exc:
                    fail(f"{canonical}: invalid UTF-8/JSON block tag: {exc}")
                tag_id = path.parts[1] + ":" + "/".join(path.parts[4:])[:-5]
                if not ID_RE.fullmatch(tag_id) or not isinstance(value, dict) or not isinstance(value.get("values"), list):
                    fail(f"{canonical}: malformed source block tag")
                if tag_id in source_block_tags:
                    previous_path=source_block_tag_paths[tag_id]
                    previous_legacy="/tags/blocks/" in previous_path
                    current_legacy="/tags/blocks/" in canonical
                    if previous_legacy and not current_legacy:
                        block_tag_path_aliases.append({"id":tag_id,"ignored_path":previous_path,"selected_path":canonical,
                                                       "reason":"26.3 singular tags/block path supersedes legacy tags/blocks alias"})
                        source_block_tags[tag_id]=value;source_block_tag_paths[tag_id]=canonical
                    elif not previous_legacy and current_legacy:
                        block_tag_path_aliases.append({"id":tag_id,"ignored_path":canonical,"selected_path":previous_path,
                                                       "reason":"26.3 singular tags/block path supersedes legacy tags/blocks alias"})
                    else:
                        fail(f"{canonical}: duplicate source block tag {tag_id}")
                else:
                    source_block_tags[tag_id] = value
                    source_block_tag_paths[tag_id]=canonical
                output_bytes += len(raw)
                if output_bytes > MAX_TOTAL_OUTPUT:
                    fail("normalized output exceeds 32 MiB")
            elif len(path.parts) >= 4 and path.parts[0] == "data" and path.parts[2] in ("structure", "structures") and path.suffix == ".nbt":
                namespace = path.parts[1]
                template_id = namespace + ":" + "/".join(path.parts[3:])[:-4]
                previous=template_infos.get(template_id)
                if previous is not None:
                    previous_legacy="/structures/" in previous[0]
                    current_legacy="/structures/" in canonical
                    if previous_legacy and not current_legacy:
                        resource_path_aliases.append({"id":template_id,"ignored_path":previous[0],"selected_path":canonical,
                            "reason":"native structure path supersedes legacy structures alias"})
                    elif not previous_legacy and current_legacy:
                        resource_path_aliases.append({"id":template_id,"ignored_path":canonical,"selected_path":previous[0],
                            "reason":"native structure path supersedes legacy structures alias"})
                        continue
                    else:
                        resource_rejections.append({"source_path": canonical, "kind": "structure_nbt",
                                                    "id": template_id, "reason": "duplicate structure template ID"})
                        rejected_templates[template_id] = "duplicate structure template ID"
                        continue
                template_infos[template_id] = (canonical, info.filename)
            if output_bytes > MAX_TOTAL_OUTPUT:
                fail("normalized output exceeds 32 MiB")

    template_zip: zipfile.ZipFile | None = None

    def load_template(template_id: str) -> dict | None:
        nonlocal output_bytes
        if template_id in templates:
            return templates[template_id]
        if template_id in rejected_templates:
            return None
        indexed = template_infos.get(template_id)
        if indexed is None:
            return None
        canonical, member_name = indexed
        try:
            if template_zip is None:
                raise RuntimeError("lazy template ZIP reader is not active")
            raw = read_bounded(template_zip, template_zip.getinfo(member_name), MAX_NBT)
            if raw.startswith(b"\x1f\x8b"):
                with gzip.GzipFile(fileobj=io.BytesIO(raw)) as stream:
                    decoded = stream.read(MAX_NBT + 1)
                    if len(decoded) > MAX_NBT or stream.read(1):
                        raise ValueError(f"decompressed NBT exceeds {MAX_NBT}")
                compressed = raw
            else:
                decoded = raw
                compressed = gzip.compress(raw, mtime=0)
            if nbtlib is None:
                raise ValueError("NBT jigsaw closure requires the nbtlib Python package")
            template_nbt = nbtlib.File.parse(io.BytesIO(decoded))
        except Exception as exc:
            rejected_templates[template_id] = str(exc)[:500]
            resource_rejections.append({"source_path": canonical, "kind": "structure_nbt",
                                        "id": template_id, "reason": str(exc)[:500]})
            return None
        account_relevant(len(decoded), canonical)
        jigsaw_pools: list[str] = []
        for block in template_nbt.get("blocks", []):
            tile = block.get("nbt")
            if tile is not None and str(tile.get("id", "")) == "minecraft:jigsaw":
                pool_id = str(tile.get("pool", ""))
                if pool_id and pool_id not in jigsaw_pools:
                    jigsaw_pools.append(pool_id)
        encoded = base64.b64encode(compressed).decode("ascii")
        output_bytes += len(encoded)
        if output_bytes > MAX_TOTAL_OUTPUT:
            fail("normalized output exceeds 32 MiB")
        template = {"template": encoded, "source_path": canonical,
                    "sha256": hashlib.sha256(raw).hexdigest(),
                    "jigsaw_pools": sorted(jigsaw_pools)}
        templates[template_id] = template
        return template

    feature_library = libraryFeatureReferences(
        {key: value["value"] for key, value in configured_features.items()},
        {key: value["value"] for key, value in placed_features.items()})
    invalid_closure = False
    try:
        reachable_configured = set(feature_library.reachable(placed_features.keys()).configured_ids)
    except FeatureReferenceError:
        # A broken source placed root is rejected below. Until the complete closure
        # is known, avoid promoting any configured definition as an apparent orphan.
        reachable_configured = set(configured_features)
        invalid_closure = True
    if not invalid_closure:
        for feature_id, record in sorted(configured_features.items()):
            if feature_id in reachable_configured:
                continue
            placement, fallback_stage, description = inferred_placement(record["value"])
            placed_id = feature_id
            while placed_id in placed_features:
                placed_id += "_nexus_orphan"
            placed_features[placed_id] = {
                "value": {"feature": record["value"], "placement": placement},
                "source_path": record["source_path"], "sha256": record["sha256"],
                "inferred_placement": True, "adapter_description": description,
                "fallback_stage": fallback_stage, "source_configured_id": feature_id,
            }
        feature_library = libraryFeatureReferences(
            {key: value["value"] for key, value in configured_features.items()},
            {key: value["value"] for key, value in placed_features.items()})
    selected_feature_ids = sorted(set(placed_features) | set(rejected_placed_features),
                                  key=lambda item: hashlib.sha256((args.source_id + "/" + item).encode("utf-8")).digest())[:MAX_FEATURES_PER_SOURCE]
    for feature_id in sorted(selected_feature_ids):
        if feature_id in rejected_placed_features:
            feature_rejections.append({"id": feature_id, "reason": rejected_placed_features[feature_id]})
            continue
        record = placed_features[feature_id]
        try:
            placed = feature_library.placed(record["value"])
            if not isinstance(placed, dict):
                fail("source placed-feature root resolved to a bare native ID")
            normalized = json.dumps(placed, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
            if len(normalized.encode("utf-8")) > 256 * 1024:
                fail("fully inlined placed feature exceeds 256 KiB")
            output_bytes += len(normalized.encode("utf-8"))
            stage_evidence = sorted(source_stage_evidence.get(feature_id, []),
                                    key=lambda entry: (entry["stage"], entry["source_path"]))
            stage = args.stage if args.stage is not None else (
                stage_evidence[0]["stage"] if stage_evidence else record.get("fallback_stage", 9))
            entry = {"id": feature_id, "stage": stage, "value": placed,
                     "source_path": record["source_path"], "sha256": record["sha256"]}
            if stage_evidence:
                entry["stage_evidence"] = stage_evidence
            stage_warnings = unsupported_stage_by_feature.get(feature_id)
            if stage_warnings:
                entry["stage_inference_warnings"] = stage_warnings
            if record.get("inferred_placement"):
                entry["inferred_placement"] = True
                entry["adapter_description"] = record["adapter_description"]
                entry["source_configured_id"] = record["source_configured_id"]
            features.append(entry)
        except ValueError as exc:
            feature_rejections.append({"id": feature_id, "source_path": record["source_path"],
                                       "reason": str(exc)[:500]})
        if output_bytes > MAX_TOTAL_OUTPUT:
            fail("normalized output exceeds 32 MiB")
    features.sort(key=lambda x: (x["id"], x["source_path"]))
    structures: list[dict] = []
    template_zip = zipfile.ZipFile(args.archive)
    try:
        for root_id, root in sorted(structure_defs.items()):
            root_value = root.get("value")
            if not isinstance(root_value, dict):
                resource_rejections.append({"source_path": root["source_path"], "kind": "structure_json",
                                            "id": root_id, "reason": "structure definition value is not an object"})
                continue
            root_pool = root_value.get("start_pool")
            pending = [pool_remap.get(root_pool, root_pool)] if isinstance(root_pool, str) else []
            reachable_pools: dict[str, dict] = {}
            reachable_processors: dict[str, dict] = {}
            reachable_templates: dict[str, dict] = {}
            referenced_feature_ids: set[str] = set()
            missing: set[str] = set()
            closure_nodes = 0

            def missing_dependency(kind: str, dependency_id: str) -> None:
                missing.add(f"{kind}:{dependency_id}")

            def queue_pool(dependency_id: str) -> None:
                if len(pending) >= 4096:
                    missing_dependency("closure", "pending_pool_limit")
                    return
                pending.append(dependency_id)

            def visit_element(element: object, depth: int = 0) -> None:
                nonlocal closure_nodes
                closure_nodes += 1
                if depth > 128 or closure_nodes > 4096:
                    missing_dependency("closure", "element_limit")
                    return
                if not isinstance(element, dict):
                    return
                element_type = element.get("element_type", "")
                short_type = element_type.rsplit(":", 1)[-1] if isinstance(element_type, str) else ""
                if short_type in {"single_pool_element", "legacy_single_pool_element"}:
                    location = element.get("location")
                    if isinstance(location, str):
                        template = load_template(location)
                        if template is None:
                            if location in rejected_templates or not location.startswith("minecraft:"):
                                missing_dependency("template", location)
                        else:
                            if location not in reachable_templates and len(reachable_templates) >= 256:
                                missing_dependency("closure", "template_limit")
                            else:
                                reachable_templates[location] = template
                                for ref in template.get("jigsaw_pools", []):
                                    if isinstance(ref, str):
                                        queue_pool(pool_remap.get(ref, ref))
                    processor_id = element.get("processors")
                    if isinstance(processor_id, str) and processor_id != "minecraft:empty":
                        if processor_id in processors:
                            if processor_id not in reachable_processors and len(reachable_processors) >= 128:
                                missing_dependency("closure", "processor_limit")
                            else:
                                reachable_processors[processor_id] = processors[processor_id]
                        elif processor_id in rejected_processors or not processor_id.startswith("minecraft:"):
                            missing_dependency("processor", processor_id)
                elif short_type == "feature_pool_element":
                    feature_id = element.get("feature")
                    if isinstance(feature_id, str):
                        referenced_feature_ids.add(feature_id)
                elif short_type == "list_pool_element":
                    children = element.get("elements", [])
                    if isinstance(children, list):
                        for child in children:
                            visit_element(child.get("element") if isinstance(child, dict) and "element" in child else child,
                                          depth + 1)
                elif short_type in {"empty_pool_element"}:
                    pass
                else:
                    # Preserve unknown element JSON for native validation, but inspect
                    # nested composites so they cannot hide authored dependencies.
                    for key in ("element", "elements"):
                        child = element.get(key)
                        if isinstance(child, list):
                            for item in child:
                                visit_element(item.get("element") if isinstance(item, dict) and "element" in item else item,
                                              depth + 1)
                        elif isinstance(child, dict):
                            visit_element(child.get("element") if "element" in child else child, depth + 1)
                nested_pool = element.get("feature_pool")
                if isinstance(nested_pool, str):
                    queue_pool(pool_remap.get(nested_pool, nested_pool))

            while pending:
                pool_id = pending.pop()
                closure_nodes += 1
                if closure_nodes > 4096:
                    missing_dependency("closure", "node_limit")
                    break
                if pool_id in reachable_pools:
                    continue
                if pool_id == "minecraft:empty":
                    continue
                pool = pools.get(pool_id)
                if pool is None:
                    if pool_id in rejected_pools or pool_id not in ("minecraft:empty", "empty") and not pool_id.startswith("minecraft:"):
                        missing_dependency("pool", pool_id)
                    continue
                if len(reachable_pools) >= 128:
                    missing_dependency("closure", "pool_limit")
                    continue
                reachable_pools[pool_id] = pool
                fallback = pool.get("fallback")
                if isinstance(fallback, str) and fallback not in reachable_pools:
                    queue_pool(pool_remap.get(fallback, fallback))
                for entry in pool.get("elements", []):
                    element = entry.get("element", {}) if isinstance(entry, dict) else {}
                    visit_element(element)
            feature_definitions: dict[str, dict] = {}
            for feature_id in sorted(referenced_feature_ids):
                if feature_id not in placed_features and feature_id not in configured_features:
                    if not feature_id.startswith("minecraft:"):
                        missing_dependency("feature", feature_id)
                    continue
                try:
                    raw_feature = feature_library.placed(
                        feature_id if feature_id in placed_features else {"feature": feature_id, "placement": []})
                except FeatureReferenceError as exc:
                    missing_dependency("feature", feature_id)
                    resource_warnings.append({"source_path": root["source_path"], "kind": "embedded_feature_closure",
                                              "id": feature_id, "reason": str(exc)[:500]})
                    continue
                if isinstance(raw_feature, dict):
                    if feature_id not in feature_definitions and len(feature_definitions) >= 256:
                        missing_dependency("closure", "embedded_feature_limit")
                    else:
                        feature_definitions[feature_id] = raw_feature
            group = {"id": root_id, "value": root_value,
                               "templates": {k: v["template"] for k, v in sorted(reachable_templates.items())},
                               "pools": {k: v for k, v in sorted(reachable_pools.items())},
                               "processors": dict(sorted(reachable_processors.items())),
                               "feature_definitions": dict(sorted(feature_definitions.items())),
                               "pool_remap": {k: v for k, v in sorted(pool_remap.items())},
                               "missing_dependencies": sorted(missing),
                               "source_path": root["source_path"], "sha256": root["sha256"]}
            structures.append(group)
        for review in standalone_reviews:
            template_id = review["id"]
            namespace, path = template_id.split(":", 1)
            root_id = namespace + ":nexus_standalone/" + path
            if root_id in structure_defs:
                fail(f"standalone root collides with authored structure: {root_id}")
            pool_id = root_id
            record = load_template(template_id)
            missing = []
            encoded = None
            baked = 0
            if record is None:
                missing.append("template:" + template_id)
            else:
                encoded = record["template"]
                if review.get("bake_jigsaws", False):
                    try:
                        encoded, baked = bake_standalone_jigsaws(encoded, nbtlib)
                    except (ValueError, KeyError, TypeError) as exc:
                        encoded = None
                        missing.append("standalone_adaptation:" + template_id)
                        resource_rejections.append({"source_path": record["source_path"],
                                                    "kind": "standalone_jigsaw_baking", "id": template_id,
                                                    "reason": str(exc)[:500]})
                elif record["jigsaw_pools"]:
                    missing.append("standalone_adaptation:unbaked_jigsaws:" + template_id)
            structures.append({
                "id": root_id,
                "value": {"type": "minecraft:jigsaw", "biomes": "#minecraft:is_overworld",
                          "step": "surface_structures", "spawn_overrides": {},
                          "terrain_adaptation": "none", "start_pool": pool_id, "size": 0,
                          "start_height": {"absolute": 0}, "project_start_to_heightmap": "WORLD_SURFACE_WG",
                          "max_distance_from_center": 96, "use_expansion_hack": False},
                "templates": {template_id: encoded} if encoded else {},
                "pools": {pool_id: {"fallback": "minecraft:empty", "elements": [{"weight": 1,
                    "element": {"element_type": "minecraft:single_pool_element", "location": template_id,
                                "processors": "minecraft:empty", "projection": "rigid"}}]}},
                "processors": {}, "feature_definitions": {}, "pool_remap": {},
                "missing_dependencies": missing,
                "source_path": record["source_path"] if record else template_id,
                "sha256": record["sha256"] if record else "",
                "standalone_adaptation": {"kind": review["kind"], "evidence": review["evidence"],
                                          "baked_jigsaws": baked},
            })
    finally:
        template_zip.close()
    # Unreviewed loose templates remain outside the structure pool.
    args.output.parent.mkdir(parents=True, exist_ok=True)
    catalog = {"schema": 1, "sources": []}
    if args.output.exists():
        catalog = json.loads(args.output.read_text(encoding="utf-8"))
        if catalog.get("schema") != 1 or not isinstance(catalog.get("sources"), list):
            fail("existing catalog has an unsupported schema")
    asset_name = f"{args.source_id}.json"
    asset_path = args.output.parent / asset_name
    asset = {"schema": 1, "id": args.source_id, "features": features,
             "structures": structures, "block_tags": dict(sorted(source_block_tags.items())),
             "block_tag_path_aliases": block_tag_path_aliases,
             "resource_path_aliases": resource_path_aliases,
             "rejected_features": feature_rejections,
             "resource_rejections": resource_rejections,
             "resource_warnings": resource_warnings,
             "unsupported_source_stages": source_stage_warnings,
             "ignored_trailing_empty_source_stages": ignored_trailing_empty_source_stages}
    if block_remap:
        asset["block_remap"] = block_remap
        asset["material_remap_provenance"] = [{"source": key, "target": value,
            "reason": adapter["material_remap_evidence"], "adapter_sha256": adapter_hash}
            for key, value in sorted(block_remap.items())]
    asset_bytes = json.dumps(asset, ensure_ascii=False, sort_keys=True,
                             separators=(",", ":")).encode("utf-8")
    if len(asset_bytes) > 16_000_000:
        fail(f"normalized source payload exceeds native 16,000,000-byte limit: {len(asset_bytes)}")
    asset_path.write_bytes(asset_bytes)
    asset_hash = hashlib.sha256(asset_bytes).hexdigest()
    source = {"id": args.source_id, "title": args.title or args.archive.stem, "url": args.url,
              "license": args.license, "revision": args.revision,
              "importer_schema": IMPORTER_SCHEMA,
              "sha256": asset_hash, "archive_sha256": archive_hash,
              "asset": asset_name, "features": len(features),
              "structures": len(structures)}
    if adapter_hash:
        source["adapter_sha256"] = adapter_hash
    catalog["sources"] = [s for s in catalog["sources"] if s.get("id") != args.source_id]
    catalog["sources"].append(source)
    catalog["sources"].sort(key=lambda s: s["id"])
    catalog_bytes = (json.dumps(catalog, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode("utf-8")
    args.output.write_bytes(catalog_bytes)
    print(json.dumps({"source": args.source_id, "archive_sha256": archive_hash,
                      "features": len(features), "structures": len(structures),
                      "block_tags": len(source_block_tags),
                      "resource_path_aliases": len(resource_path_aliases)+len(block_tag_path_aliases),
                      "relevant_uncompressed_input_bytes": relevant_input_bytes,
                      "rejected_features": len(feature_rejections),
                      "resource_rejections": len(resource_rejections),
                      "resource_warnings": len(resource_warnings),
                      "asset": str(asset_path), "output": str(args.output)}, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (ValueError, zipfile.BadZipFile, json.JSONDecodeError) as exc:
        print(f"import rejected: {exc}", file=sys.stderr)
        raise SystemExit(2)
