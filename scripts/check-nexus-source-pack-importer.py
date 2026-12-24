#!/usr/bin/env python3
"""Run tiny offline regressions against the live importer or an explicit draft."""
from __future__ import annotations

import argparse
import base64
import gzip
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_IMPORTER = ROOT / "scripts/import-nexus-source-packs.py"


def run_import(importer: Path, files: dict[str, bytes | dict], source_id: str,
               adapter: dict | None = None) -> dict:
    with tempfile.TemporaryDirectory(dir=ROOT) as temp:
        directory = Path(temp)
        archive = directory / "fixture.zip"
        output = directory / "catalog.json"
        with zipfile.ZipFile(archive, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            for name, value in files.items():
                zf.writestr(name, json.dumps(value) if isinstance(value, dict) else value)
        env = os.environ.copy()
        prior_path = env.get("PYTHONPATH", "")
        env["PYTHONPATH"] = str(ROOT / "scripts") + (os.pathsep + prior_path if prior_path else "")
        command = [
            sys.executable, str(importer), "--archive", str(archive), "--source-id", source_id,
            "--url", "https://example.invalid", "--license", "MIT", "--revision", "fixture-v1",
            "--output", str(output),
        ]
        if adapter is not None:
            adapter_path = directory / "adapter.json"
            adapter_path.write_text(json.dumps(adapter), encoding="utf-8")
            command += ["--adapter-json", str(adapter_path)]
        proc = subprocess.run(command, capture_output=True, text=True, check=False, env=env)
        assert proc.returncode == 0, proc.stderr
        catalog = json.loads(output.read_text(encoding="utf-8"))
        row = catalog["sources"][0]
        return json.loads((output.parent / row["asset"]).read_text(encoding="utf-8"))


def check_live_importer_smoke(importer: Path) -> None:
    asset = run_import(importer, {
        "data/test/worldgen/configured_feature/cfg.json": {
            "type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:stone"}}},
        "data/test/worldgen/placed_feature/root.json": {"feature": "test:cfg", "placement": []},
    }, "live-smoke")
    assert len(asset["features"]) == 1, asset
    assert asset["features"][0]["id"] == "test:root"


def check_valid_feature_survives_unused_large_nbt_and_bad_stage_metadata(importer: Path) -> None:
    asset = run_import(importer, {
        "data/test/worldgen/configured_feature/cfg.json": {
            "type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:stone"}}},
        "data/test/worldgen/placed_feature/root.json": {"feature": "test:cfg", "placement": []},
        "data/test/worldgen/placed_feature/bad.json": b"[]",
        "data/test/worldgen/biome/bad.json": b"{ malformed biome JSON",
        "data/test/forge/biome_modifier/bad_step.json": {
            "type": "forge:add_features", "features": ["test:root"], "step": "unknown_step"},
        "data/test/structure/unused.nbt": b"x" * (8 * 1024 * 1024 + 1),
    }, "validfeature")
    assert len(asset["features"]) == 1, asset
    assert asset["features"][0]["id"] == "test:root"
    assert asset["features"][0]["stage"] == 9, asset
    assert any(item["kind"] == "biome_stage_metadata" for item in asset["resource_warnings"]), asset
    assert any(item["kind"] == "biome_modifier_stage_metadata" and "unsupported generation step" in item["reason"]
               for item in asset["resource_warnings"]), asset
    assert not any(item["kind"] == "structure_nbt" for item in asset["resource_rejections"]), asset
    assert any(item.get("id") == "test:bad" for item in asset["rejected_features"]), asset


def check_nested_list_pool_reports_bad_dependencies_without_losing_other_assets(importer: Path) -> None:
    asset = run_import(importer, {
        "data/test/worldgen/configured_feature/cfg.json": {
            "type": "minecraft:single_block", "config": {"state": {"Name": "minecraft:stone"}}},
        "data/test/worldgen/placed_feature/embedded.json": {"feature": "test:cfg", "placement": []},
        "data/test/worldgen/structure/root.json": {"type": "minecraft:jigsaw", "start_pool": "test:root"},
        "data/test/worldgen/template_pool/root.json": {"fallback": "test:badpool", "elements": [
            {"weight": 1, "element": {"element_type": "minecraft:list_pool_element", "elements": [
                {"weight": 1, "element": {"element_type": "minecraft:feature_pool_element", "feature": "test:embedded"}},
                {"weight": 1, "element": {"element_type": "minecraft:feature_pool_element", "feature": "missing:feature"}},
                {"weight": 1, "element": {"element_type": "minecraft:single_pool_element",
                                             "location": "test:bad_template", "processors": "minecraft:empty"}},
            ]}},
        ]},
        "data/test/worldgen/template_pool/badpool.json": b"[]",
        "data/test/structure/bad_template.nbt": b"not an NBT template",
        "data/test/worldgen/template_pool/root/unrelated_sibling.json": {
            "fallback": "minecraft:empty", "elements": []},
    }, "nestedpool")
    group = asset["structures"][0]
    assert set(group["pools"]) == {"test:root"}, group
    assert "test:embedded" in group["feature_definitions"], group
    assert set(group["missing_dependencies"]) == {
        "feature:missing:feature", "template:test:bad_template", "pool:test:badpool"}, group
    assert any(item["kind"] == "structure_nbt" and item["id"] == "test:bad_template"
               for item in asset["resource_rejections"]), asset
    assert any(item["kind"] == "template_pool_json" and item["id"] == "test:badpool"
               for item in asset["resource_rejections"]), asset


def check_standalone_templates_require_review_and_preserve_building(importer: Path) -> None:
    import nbtlib as n
    template = n.File({"DataVersion": n.Int(3465), "size": n.List[n.Int]([2, 1, 1]),
        "palette": n.List[n.Compound]([n.Compound({"Name": n.String("minecraft:stone")}),
                                       n.Compound({"Name": n.String("minecraft:jigsaw")})]),
        "blocks": n.List[n.Compound]([
            n.Compound({"pos": n.List[n.Int]([0, 0, 0]), "state": n.Int(0)}),
            n.Compound({"pos": n.List[n.Int]([1, 0, 0]), "state": n.Int(1),
                        "nbt": n.Compound({"id": n.String("minecraft:jigsaw"),
                            "pool": n.String("unavailable:root"),
                            "final_state": n.String("minecraft:oak_log[axis=y]")})})]),
        "entities": n.List[n.Compound]([])})
    stream = io.BytesIO(); template.write(stream)
    files = {"data/test/structure/building.nbt": gzip.compress(stream.getvalue()),
             "data/test/structure/unreviewed.nbt": gzip.compress(stream.getvalue())}
    asset = run_import(importer, files, "unreviewed")
    assert not asset["structures"], asset
    review = {"id": "test:building", "kind": "adapted_building_component",
              "evidence": "Fixture author review: a complete two-block building component.",
              "bake_jigsaws": True}
    asset = run_import(importer, files, "standalone", {"standalone_templates": [review],
        "block_remap": {"external:decorative_stone": "minecraft:stone"},
        "material_remap_evidence": "Fixture review: decorative solid stone with no custom block entity."})
    assert asset["block_remap"] == {"external:decorative_stone": "minecraft:stone"}
    assert asset["material_remap_provenance"][0]["adapter_sha256"]
    assert len(asset["structures"]) == 1, asset
    group = asset["structures"][0]
    assert not group["missing_dependencies"], group
    assert set(group["templates"]) == {"test:building"}, group
    assert group["standalone_adaptation"]["baked_jigsaws"] == 1, group
    baked = n.File.parse(io.BytesIO(gzip.decompress(base64.b64decode(group["templates"]["test:building"]))))
    assert [int(v) for v in baked["size"]] == [2, 1, 1]
    assert len(baked["blocks"]) == 2 and int(baked["blocks"][0]["state"]) == 0
    replacement = baked["palette"][int(baked["blocks"][1]["state"])]
    assert str(replacement["Name"]) == "minecraft:oak_log"
    assert str(replacement["Properties"]["axis"]) == "y" and "nbt" not in baked["blocks"][1]
    review["bake_jigsaws"] = False
    asset = run_import(importer, files, "unbaked", {"standalone_templates": [review]})
    assert asset["structures"][0]["missing_dependencies"] == [
        "standalone_adaptation:unbaked_jigsaws:test:building"]
    review["id"] = "test:absent"
    asset = run_import(importer, files, "missing", {"standalone_templates": [review]})
    assert asset["structures"][0]["missing_dependencies"] == ["template:test:absent"]


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--importer", type=Path, default=DEFAULT_IMPORTER,
                        help="importer script to exercise (defaults to the live importer)")
    options = parser.parse_args()
    importer = options.importer.resolve()
    if not importer.is_file():
        parser.error(f"importer script is absent: {importer}")
    text = importer.read_text(encoding="utf-8")
    schema = re.search(r"^IMPORTER_SCHEMA\s*=\s*(\d+)", text, re.MULTILINE)
    if schema and int(schema.group(1)) >= 5:
        check_valid_feature_survives_unused_large_nbt_and_bad_stage_metadata(importer)
        check_nested_list_pool_reports_bad_dependencies_without_losing_other_assets(importer)
        check_standalone_templates_require_review_and_preserve_building(importer)
        print("PASS: resource isolation, nested closure, and explicitly reviewed standalone buildings")
    else:
        check_live_importer_smoke(importer)
        print("PASS: live importer feature smoke; run with --importer <v5 draft> for draft regressions")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
