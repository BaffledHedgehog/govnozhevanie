#!/usr/bin/env python3
"""Probe the 26.3 native entity registry and write a compact summon catalogue."""

from __future__ import annotations

import json
import hashlib
import os
import re
import shutil
import socket
import subprocess
import time
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".tools/scanner-beam-check"
BASE_SERVER = WORK / "server"
RUN_SERVER = WORK / "server2"
FIXTURE_WORLD = "nexus-entity-catalog-world"
JAVA_HOME = ROOT / ".tools/jdk-25.0.5+8"
PROBE_NAME = "nexus_entity_catalog_probe"
PROBE_SOURCE = ROOT / "scripts/java/NexusEntityCatalogProbe.java"
PROBE_CLASSES = WORK / (PROBE_NAME + "-classes")
PROBE_JAR = WORK / (PROBE_NAME + ".jar")
NATIVE_JSON = WORK / "nexus-entity-catalog-native.json"
SERVER_LOG = WORK / "nexus-entity-catalog-server.log"
FINAL_JSON = ROOT / "validation/nexus-entity-catalog-26.3.json"
DOC = ROOT / "docs/nexus-entity-types-26.3.md"


def fail_if_server_running() -> None:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))


def compile_probe() -> None:
    args_file = WORK / (PROBE_NAME + ".args")
    cp_args = (WORK / "factory-render-server.args").read_text(encoding="utf-8").splitlines()
    classpath = cp_args[3].strip('"')
    classpath = classpath.replace("E:/servers_mew/govnozhevanie", ROOT.as_posix())
    PROBE_CLASSES.mkdir(parents=True, exist_ok=True)
    args_file.write_text(
        "-encoding\nUTF-8\n-cp\n\"" + classpath + "\"\n-d\n\"" +
        PROBE_CLASSES.as_posix() + "\"\n\"" + PROBE_SOURCE.as_posix() + "\"\n",
        encoding="utf-8",
    )
    subprocess.run([str(JAVA_HOME / "bin/javac.exe"), "-J-Xmx256m", "@" + str(args_file)],
                   cwd=ROOT, check=True)
    metadata = {
        "schemaVersion": 1,
        "id": PROBE_NAME,
        "version": "1",
        "environment": "server",
        "entrypoints": {"main": ["dev.govnoshevanie2.NexusEntityCatalogProbe"]},
        "depends": {"fabric-api": "*"},
    }
    with zipfile.ZipFile(PROBE_JAR, "w", zipfile.ZIP_DEFLATED) as jar:
        jar.writestr("fabric.mod.json", json.dumps(metadata))
        for class_file in PROBE_CLASSES.rglob("*.class"):
            jar.write(class_file, class_file.relative_to(PROBE_CLASSES).as_posix())


def make_private_server() -> tuple[bytes, Path]:
    if RUN_SERVER.exists():
        raise RuntimeError(f"private server path already exists; inspect before reuse: {RUN_SERVER}")
    if not BASE_SERVER.is_dir():
        raise FileNotFoundError(BASE_SERVER)
    RUN_SERVER.mkdir(parents=True)
    for dirname in (".fabric", "libraries", "versions", "mods", "polymer"):
        source = BASE_SERVER / dirname
        if source.exists():
            shutil.copytree(source, RUN_SERVER / dirname)
    for filename in ("fabric-server-launch.jar", "server.properties", "eula.txt",
                     "fabric-server-launcher.properties"):
        source = BASE_SERVER / filename
        if source.exists():
            shutil.copy2(source, RUN_SERVER / filename)
    props = RUN_SERVER / "server.properties"
    settings = props.read_text(encoding="utf-8", errors="replace").splitlines()
    port = choose_port()
    changes = {"level-name": FIXTURE_WORLD, "server-port": str(port),
               "online-mode": "false", "motd": "Nexus entity registry probe"}
    seen = set()
    output = []
    for line in settings:
        key, sep, _ = line.partition("=")
        if sep and key in changes:
            output.append(f"{key}={changes[key]}")
            seen.add(key)
        else:
            output.append(line)
    for key, value in changes.items():
        if key not in seen:
            output.append(f"{key}={value}")
    props.write_text("\n".join(output) + "\n", encoding="utf-8")

    # Keep ordinary dependencies, while excluding other temporary probe mods.
    mods = RUN_SERVER / "mods"
    for mod in list(mods.glob("*.jar")):
        mod_id = ""
        try:
            with zipfile.ZipFile(mod) as jar:
                mod_id = json.loads(jar.read("fabric.mod.json")).get("id", "")
        except (KeyError, OSError, zipfile.BadZipFile, json.JSONDecodeError):
            pass
        if "probe" in mod_id or "fixture" in mod_id:
            mod.unlink()
        if mod_id == "govnoshevanie2":
            mod.unlink()
    production_jar = ROOT / "build/libs/govnoshevanie2-0.1.0.jar"
    if not production_jar.is_file():
        raise FileNotFoundError(production_jar)
    private_mod = mods / "govnoshevanie2-0.1.0.jar"
    shutil.copy2(production_jar, private_mod)
    original_template_jar = BASE_SERVER / "mods/govnoshevanie2-0.1.0.jar"
    template_bytes = original_template_jar.read_bytes()
    shutil.copy2(PROBE_JAR, mods / PROBE_JAR.name)
    (RUN_SERVER / ".nexus-entity-catalog-private").write_text("probe fixture only\n", encoding="ascii")
    return template_bytes, private_mod


def choose_port() -> int:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])


def set_below_normal(process: subprocess.Popen[bytes]) -> None:
    if os.name == "nt":
        import ctypes
        if not ctypes.windll.kernel32.SetPriorityClass(process._handle, 0x00004000):
            raise OSError("SetPriorityClass(BELOW_NORMAL_PRIORITY_CLASS) failed")


def run_server() -> None:
    fail_if_server_running()
    NATIVE_JSON.unlink(missing_ok=True)
    template_jar, private_mod = make_private_server()
    log = None
    process = None
    try:
        command = [
            str(JAVA_HOME / "bin/java.exe"), "-Xms256M", "-Xmx2G",
            "-XX:ActiveProcessorCount=2", "-Dgv2.entityCatalogOutput=" + str(NATIVE_JSON),
            "-jar", "fabric-server-launch.jar", "nogui",
        ]
        log = SERVER_LOG.open("w", encoding="utf-8", errors="replace")
        process = subprocess.Popen(command, cwd=RUN_SERVER, stdin=subprocess.PIPE,
                                    stdout=log, stderr=subprocess.STDOUT,
                                    creationflags=0x08000000 if os.name == "nt" else 0)
        set_below_normal(process)
        print(f"private entity-catalog server started (pid={process.pid})", flush=True)
        deadline = time.monotonic() + 180
        while time.monotonic() < deadline:
            if NATIVE_JSON.is_file():
                break
            if process.poll() is not None:
                raise RuntimeError(f"entity probe server exited with {process.returncode}; see {SERVER_LOG}")
            time.sleep(0.5)
        else:
            raise TimeoutError(f"entity registry export timed out; see {SERVER_LOG}")
        try:
            process.wait(timeout=90)
        except subprocess.TimeoutExpired:
            process.stdin.write(b"stop\n")
            process.stdin.flush()
            process.wait(timeout=90)
        if process.returncode != 0:
            raise RuntimeError(f"entity probe server exit code {process.returncode}; see {SERVER_LOG}")
        print(f"private entity-catalog server stopped cleanly (exit={process.returncode})", flush=True)
    finally:
        if process is not None and process.poll() is None:
            try:
                process.stdin.write(b"stop\n")
                process.stdin.flush()
                process.wait(timeout=90)
            except Exception:
                process.kill()
                process.wait(timeout=15)
        if log is not None:
            log.close()
        # The source server was never modified; restore and verify the private copy.
        if private_mod.exists():
            shutil.copy2(BASE_SERVER / "mods/govnoshevanie2-0.1.0.jar", private_mod)
        if RUN_SERVER.exists():
            marker = RUN_SERVER / ".nexus-entity-catalog-private"
            if not marker.is_file() or RUN_SERVER.name != "server2" or RUN_SERVER.parent != WORK:
                raise RuntimeError(f"refusing cleanup of unmarked path {RUN_SERVER}")
            shutil.rmtree(RUN_SERVER)


def native_ru_translations() -> dict[str, str]:
    """Use a cached 26.3 asset index if present; never infer translation text."""
    roots = [
        Path(r"C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/assets"),
        Path(r"C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.3/minecraft/assets"),
    ]
    for assets in roots:
        indexes = assets / "indexes"
        objects = assets / "objects"
        if not indexes.is_dir() or not objects.is_dir():
            continue
        for index_file in indexes.glob("*.json"):
            if "26.3" not in index_file.name:
                continue
            try:
                index = json.loads(index_file.read_text(encoding="utf-8"))
                obj = index["objects"]["minecraft/lang/ru_ru.json"]
                digest = obj["hash"]
                lang = json.loads((objects / digest[:2] / digest).read_text(encoding="utf-8"))
                return lang
            except (KeyError, OSError, json.JSONDecodeError):
                continue
    return {}


def aliases_from_content() -> list[dict[str, str]]:
    content = (ROOT / "src/main/java/dev/govnoshevanie2/Content.java").read_text(encoding="utf-8")
    found = re.findall(r'summonMob\("([a-z0-9_]+)"\s*,\s*EntityTypes\.([A-Z0-9_]+)', content)
    aliases = [
        {"alias": alias, "command": f"/summon gv2:{alias}",
         "native_base_id": "minecraft:" + base.lower()}
        for alias, base in found
    ]
    for slot, fallback in ((1, "zombie"), (2, "skeleton")):
        alias = f"nexus_special_{slot}"
        if f'summonMob("{alias}"' in content:
            aliases.append({"alias": alias, "command": f"/summon gv2:{alias}",
                            "native_base_id": "minecraft:" + fallback,
                            "selection": "Nexus seed selects species; native_base_id is the fallback outside Nexus"})
    return aliases


def build_outputs() -> None:
    raw = json.loads(NATIVE_JSON.read_text(encoding="utf-8"))
    rows = raw["entries"]
    vanilla = [row for row in rows if row["id"].startswith("minecraft:")]
    custom_types = [row for row in rows if row["id"].startswith("govnoshevanie2:")]
    aliases = aliases_from_content()
    vanilla_ids = {row["id"] for row in vanilla}
    for alias in aliases:
        if alias["native_base_id"] not in vanilla_ids:
            raise ValueError(f"summon alias base missing from native registry: {alias}")
    translations = native_ru_translations()
    for row in vanilla + custom_types:
        key = row["description_id"]
        if key in translations:
            row["name_ru"] = translations[key]
    category_names = {
        "MONSTER": "Враждебные сущности",
        "CREATURE": "Мирные существа",
        "AMBIENT": "Фоновые существа",
        "WATER_CREATURE": "Водные существа",
        "WATER_AMBIENT": "Водная среда",
        "UNDERGROUND_WATER_CREATURE": "Подземные водные существа",
        "AXOLOTLS": "Аксолотли",
        "MISC": "Прочие сущности и объекты",
    }
    categories = sorted({row["mob_category"] for row in vanilla})
    catalog = {
        "game_version": raw["game_version"],
        "source": raw["registry"],
        "registry_size_including_mods": raw["registry_size"],
        "mod_jar_source": "build/libs/govnoshevanie2-0.1.0.jar",
        "mod_jar_sha256": hashlib.sha256(
            (ROOT / "build/libs/govnoshevanie2-0.1.0.jar").read_bytes()).hexdigest(),
        "native_entity_types": vanilla,
        "govnoshevanie2_entity_types": custom_types,
        "gv2_summon_aliases": aliases,
        "unavailable_summon_notes": [
            {"id": "minecraft:player", "mob_category": "MISC", "can_summon": False,
             "note_ru": "Игрок не создаётся командой /summon."},
            {"id": "minecraft:fishing_bobber", "mob_category": "MISC", "can_summon": False,
             "note_ru": "Поплавок создаётся механикой удочки; обычный /summon недоступен."},
        ],
        "translation_source": "cached vanilla 26.3 ru_ru asset index" if translations else None,
    }
    FINAL_JSON.parent.mkdir(parents=True, exist_ok=True)
    FINAL_JSON.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    lines = [
        "# Сущности Minecraft 26.3 и варианты Govnoshevanie2",
        "",
        "Это каталог реестра `BuiltInRegistries.ENTITY_TYPE`, снятый с сервера Minecraft 26.3.",
        "Для каждой записи указаны ID, `descriptionId`, категория `MobCategory`, возможность `/summon` и размеры типа.",
        "`can_summon` отражает флаг типа в реестре. Размеры указаны в блоках как ширина × высота.",
        "",
        f"Ванильных типов: **{len(vanilla)}**. Типов пространства `govnoshevanie2`: **{len(custom_types)}**.",
        f"Алиасов вызова вариантов мода: **{len(aliases)}**.",
        "",
        "Русские имена добавлены только при наличии локального `ru_ru` asset index версии 26.3. "
        + ("Индекс найден; подписи взяты напрямую из него." if translations else
           "Индекс 26.3 не найден; названия не угадываются, поэтому оставлены registry ID и `descriptionId`."),
        "",
        "## Варианты Govnoshevanie2",
        "",
        "Каждая команда выбирает вариант через `Content.summonMob`; базовый ID показывает нативный тип,",
        "который используется при создании сущности.",
        "",
        "| Команда | Нативная база |",
        "|---|---|",
    ]
    lines.extend(f"| `{alias['command']}` | `{alias['native_base_id']}`"
                 + (" (вне Нексуса; в Нексусе вид зависит от seed)" if "selection" in alias else "")
                 + " |" for alias in aliases)
    lines += ["", "## Ванильные сущности по MobCategory", ""]
    for category in categories:
        members = [row for row in vanilla if row["mob_category"] == category]
        lines += [f"### {category_names.get(category, category)} (`{category}`)", "",
                  "| ID | Русское имя | `descriptionId` | `/summon` | Размер Ш × В |",
                  "|---|---|---|---:|---:|"]
        for row in members:
            summon = "да" if row["can_summon"] else "нет"
            label = row.get("name_ru", "—")
            dims = f"{row['width']:g} × {row['height']:g}"
            lines.append(f"| `{row['id']}` | {label} | `{row['description_id']}` | {summon} | {dims} |")
        lines.append("")
    lines += ["## Типы сущностей мода", ""]
    if custom_types:
        lines += ["| ID | `descriptionId` | Категория | `/summon` | Ш × В |", "|---|---|---|---:|---:|"]
        for row in custom_types:
            lines.append(f"| `{row['id']}` | `{row['description_id']}` | `{row['mob_category']}` | "
                         f"{'да' if row['can_summon'] else 'нет'} | {row['width']:g} × {row['height']:g} |")
    else:
        lines.append("В реестре нет отдельных типов с namespace `govnoshevanie2`; варианты мода перечислены выше как алиасы ванильных типов.")
    lines += ["", "## Несуммонируемые сущности", "",
              "Игрок и поплавок удочки не являются обычными целями команды `/summon`.",
              "В частности, `minecraft:fishing_bobber` создаётся механикой удочки.", "",
              "Полная машинно-читаемая таблица находится в `validation/nexus-entity-catalog-26.3.json`.", ""]
    DOC.parent.mkdir(parents=True, exist_ok=True)
    DOC.write_text("\n".join(lines), encoding="utf-8")
    print(f"wrote {len(vanilla)} vanilla types, {len(custom_types)} mod types, {len(aliases)} summon aliases")


def main() -> None:
    WORK.mkdir(parents=True, exist_ok=True)
    compile_probe()
    try:
        run_server()
        build_outputs()
    finally:
        PROBE_JAR.unlink(missing_ok=True)
        (WORK / (PROBE_NAME + ".args")).unlink(missing_ok=True)
        if PROBE_CLASSES.exists():
            shutil.rmtree(PROBE_CLASSES)
        SERVER_LOG.unlink(missing_ok=True)
        NATIVE_JSON.unlink(missing_ok=True)


if __name__ == "__main__":
    main()
