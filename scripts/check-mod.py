#!/usr/bin/env python3
"""Check the actual mod JAR without launching a server or retaining a temporary pack."""
from __future__ import annotations

import argparse
import importlib.util
import json
from pathlib import Path
import re
import zipfile

ROOT = Path(__file__).resolve().parent.parent


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, required=True)
    args = parser.parse_args()
    spec = importlib.util.spec_from_file_location("server_checks", ROOT / "scripts/check-server.py")
    checks = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(checks)
    errors = []
    with zipfile.ZipFile(args.jar) as archive:
        assets = checks.validate_assets(archive)
        for key in ("missing_assets", "invalid_json", "missing_references"):
            errors.extend(assets[key])
        names = set(archive.namelist())
        for name in sorted(names):
            if name.endswith(".json"):
                try:
                    json.loads(archive.read(name))
                except (ValueError, UnicodeDecodeError) as exc:
                    errors.append(f"{name}: {exc}")
            if name.startswith("data/") and any(part in name.split("/") for part in
                    ("recipes", "loot_tables", "configured_feature", "block_tags")):
                errors.append(f"Obsolete data directory: {name}")
        languages = {lang: json.loads(archive.read(f"assets/serenoteny/lang/{lang}.json"))
                     for lang in ("en_us", "ru_ru")}
        if languages["en_us"].keys() != languages["ru_ru"].keys():
            errors.append("Translation key sets differ between en_us and ru_ru")
        for source in (ROOT / "src/main/java").rglob("*.java"):
            text = source.read_text(encoding="utf-8")
            if re.search(r"java\.lang\.reflect|Class\.forName\s*\(|getDeclared(?:Field|Method)", text):
                errors.append(f"Forbidden reflection: {source.relative_to(ROOT)}")
            for key in re.findall(r'Component\.translatable\("([^"]+)"', text):
                if key.startswith("serenoteny.") and key not in languages["en_us"]:
                    errors.append(f"Missing translation: {key}")
        hosts_path = "data/serenoteny/tags/block/serenotenous_ore_hosts.json"
        hosts = json.loads(archive.read(hosts_path))["values"]
        expected = {"minecraft:" + block for block in
                    ("stone", "deepslate", "granite", "diorite", "andesite", "tuff")}
        if not expected.issubset(hosts):
            errors.append("Ore host tag omits an existing generation substrate")
    if errors:
        for error in errors:
            print(f"FAIL: {error}")
        return 1
    print("ContentRulesTest PASS: packaged JSON, models, textures, animation frames, translations, host tag, no reflection.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
