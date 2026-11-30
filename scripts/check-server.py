#!/usr/bin/env python3
"""Read-only live checks for Minecraft status and the exact Polymer-hosted pack."""

from __future__ import annotations

import argparse
import hashlib
import json
import socket
import struct
import sys
import time
import urllib.error
import urllib.request
import zipfile
from pathlib import Path, PurePosixPath
from urllib.parse import quote


ROOT = Path(__file__).resolve().parent.parent
PACK_PATH = Path("polymer/resource_pack.zip")
EXPECTED_PROTOCOL = 777
REQUIRED_ASSETS = {
    "assets/govnoshevanie2/items/reacting_spyglass.json",
    "assets/govnoshevanie2/items/transforming_lens.json",
    "assets/govnoshevanie2/items/scope_control.json",
    "assets/govnoshevanie2/post_effect/scope_zoom.json",
    "assets/govnoshevanie2/shaders/post/scope_zoom.fsh",
    "assets/govnoshevanie2/sounds/drilling_suspension_use.ogg",
    "assets/govnoshevanie2/items/drilling_suspension.json",
    "assets/govnoshevanie2/items/obscene_ball.json",
    "assets/govnoshevanie2/models/item/obscene_ball.json",
    "assets/govnoshevanie2/textures/item/obscene_ball.png",
    "assets/govnoshevanie2/textures/item/drilling_suspension.png",
    "assets/govnoshevanie2/textures/item/resonant_creeper.png",
    "assets/govnoshevanie2/items/warning_sphere.json",
    "assets/govnoshevanie2/models/item/warning_sphere.json",
    "assets/govnoshevanie2/textures/item/warning_sphere.png",
    "assets/govnoshevanie2/items/scope_ore_marker.json",
    "assets/govnoshevanie2/models/item/scope_ore_marker.json",
    "assets/govnoshevanie2/textures/item/shade_oculus.png",
    "assets/govnoshevanie2/textures/item/shade_spyglass.png",
    "assets/govnoshevanie2/textures/item/scope_control.png",
    "assets/govnoshevanie2/textures/block/serenotenous_ore_reacting.png",
    "assets/govnoshevanie2/textures/block/serenotenous_ore_reacting.png.mcmeta",
    "assets/minecraft/shaders/core/terrain.fsh",
    "assets/sodium/shaders/blocks/block_layer_opaque.vsh",
    "assets/sodium/shaders/blocks/block_layer_opaque.fsh",
    "assets/nvidium/shaders/terrain/frag.frag",
    "assets/govnoshevanie2/items/phaseleon_echo.json",
    "assets/govnoshevanie2/models/item/phaseleon_echo.json",
    "assets/govnoshevanie2/textures/entity/phaseleon_zombie.png",
    "assets/govnoshevanie2/textures/item/phaseleon_echo.png",
    "assets/govnoshevanie2/post_effect/phase_ghost.json",
    "assets/govnoshevanie2/post_effect/phase_ghost_alt.json",
    "assets/govnoshevanie2/sounds.json",
    "assets/minecraft/post_effect/entity_outline.json",
    "assets/minecraft/shaders/core/entity.fsh",
    "assets/minecraft/shaders/core/item.fsh",
    "assets/minecraft/shaders/core/rendertype_outline.vsh",
    "assets/minecraft/shaders/core/rendertype_outline.fsh",
    "assets/govnoshevanie2/items/serenotenous_ore.json",
    "assets/govnoshevanie2/items/serenotenous_shard.json",
    "assets/govnoshevanie2/items/serenotenous_orb.json",
    "assets/govnoshevanie2/models/block/serenotenous_ore.json",
    "assets/govnoshevanie2/models/item/serenotenous_ore.json",
    "assets/govnoshevanie2/models/item/serenotenous_shard.json",
    "assets/govnoshevanie2/models/item/serenotenous_orb.json",
    "assets/govnoshevanie2/textures/block/serenotenous_ore.png",
    "assets/govnoshevanie2/textures/item/serenotenous_shard.png",
    "assets/govnoshevanie2/textures/item/serenotenous_orb.png",
    "assets/govnoshevanie2/textures/block/serenotenous_ore.png.mcmeta",
    "assets/govnoshevanie2/lang/en_us.json",
    "assets/govnoshevanie2/lang/ru_ru.json",
}
REQUIRED_ASSETS.update(
    f"assets/govnoshevanie2/{category}/phaseleon_echo_{part}.json"
    for category in ("items", "models/item")
    for part in ("head", "body", "right_arm", "left_arm", "right_leg", "left_leg")
)
REQUIRED_ASSETS.update(
    f"assets/govnoshevanie2/{category}/resonant_creeper_{part}.json"
    for category in ("items", "models/item")
    for part in ("head", "body", "right_hind_leg", "left_hind_leg", "right_front_leg", "left_front_leg")
)


def encode_varint(value: int) -> bytes:
    value &= 0xFFFFFFFF
    encoded = bytearray()
    while value & ~0x7F:
        encoded.append((value & 0x7F) | 0x80)
        value >>= 7
    encoded.append(value)
    return bytes(encoded)


def read_varint(stream: socket.socket) -> int:
    value = 0
    for position in range(5):
        current = read_exact(stream, 1)[0]
        value |= (current & 0x7F) << (7 * position)
        if current & 0x80 == 0:
            return value
    raise ValueError("invalid Minecraft VarInt (longer than 5 bytes)")


def read_exact(stream: socket.socket, count: int) -> bytes:
    result = bytearray()
    while len(result) < count:
        piece = stream.recv(count - len(result))
        if not piece:
            raise ConnectionError("server closed connection during status response")
        result.extend(piece)
    return bytes(result)


def packet(payload: bytes) -> bytes:
    return encode_varint(len(payload)) + payload


def encode_string(value: str) -> bytes:
    raw = value.encode("utf-8")
    return encode_varint(len(raw)) + raw


def minecraft_status(host: str, port: int, timeout: float) -> dict:
    with socket.create_connection((host, port), timeout=timeout) as conn:
        conn.settimeout(timeout)
        handshake = encode_varint(0) + encode_varint(-1) + encode_string(host) + struct.pack(">H", port) + encode_varint(1)
        conn.sendall(packet(handshake))
        conn.sendall(packet(encode_varint(0)))

        frame_size = read_varint(conn)
        if frame_size <= 0 or frame_size > 1_048_576:
            raise ValueError(f"invalid status frame size: {frame_size}")
        frame = read_exact(conn, frame_size)
        packet_id, cursor = decode_varint_bytes(frame, 0)
        if packet_id != 0:
            raise ValueError(f"unexpected status packet id: {packet_id}")
        string_size, cursor = decode_varint_bytes(frame, cursor)
        payload = frame[cursor : cursor + string_size]
        if len(payload) != string_size or cursor + string_size != len(frame):
            raise ValueError("malformed status JSON string")
        status = json.loads(payload.decode("utf-8"))
        version = status.get("version")
        if not isinstance(version, dict):
            raise ValueError("status response has no version object")
        protocol = version.get("protocol")
        if isinstance(protocol, bool) or not isinstance(protocol, int) or protocol < 0:
            raise ValueError(f"invalid protocol value: {protocol!r}")
        if version.get("name") != "26.3":
            raise ValueError(f"server reports version {version.get('name')!r}, expected '26.3'")
        if protocol != EXPECTED_PROTOCOL:
            raise ValueError(f"server reports protocol {protocol}, expected {EXPECTED_PROTOCOL} for Minecraft 26.3")
        return {
            "version": version["name"],
            "protocol": protocol,
            "players": status.get("players"),
            "description": status.get("description"),
        }


def decode_varint_bytes(data: bytes, start: int) -> tuple[int, int]:
    value = 0
    for position in range(5):
        if start + position >= len(data):
            raise ValueError("truncated VarInt in status frame")
        current = data[start + position]
        value |= (current & 0x7F) << (7 * position)
        if current & 0x80 == 0:
            return value, start + position + 1
    raise ValueError("invalid VarInt in status frame")


def asset_path(namespace: str, path: str, kind: str, suffix: str) -> str:
    return f"assets/{namespace}/{kind}/{path}{suffix}"


def validate_assets(pack: zipfile.ZipFile, *, require_pack_metadata: bool = False) -> dict:
    names = {name for name in pack.namelist() if not name.endswith("/")}
    # Layered item models may reuse vanilla sprites without copying them into our pack.
    vanilla_path = Path.home() / ".gradle/caches/fabric-loom/26.3/minecraft-client.jar"
    with zipfile.ZipFile(vanilla_path) as vanilla:
        vanilla_textures = {name for name in vanilla.namelist() if name.startswith("assets/minecraft/textures/")}
    missing = sorted(REQUIRED_ASSETS - names)
    invalid_json: list[str] = []
    missing_refs: list[str] = []
    if require_pack_metadata:
        try:
            metadata = json.loads(pack.read("pack.mcmeta"))
            if metadata.get("sodium", {}).get("ignored_shaders") != ["terrain.fsh"]:
                invalid_json.append("pack.mcmeta: missing targeted Sodium terrain compatibility metadata")
        except (KeyError, UnicodeDecodeError, json.JSONDecodeError) as exc:
            invalid_json.append(f"pack.mcmeta: {exc}")
        for language in ("en_us", "ru_ru"):
            translations = json.loads(pack.read(f"assets/govnoshevanie2/lang/{language}.json"))
            if any(key.startswith(("govnoshevanie2.verify.", "govnoshevanie2.scan.", "govnoshevanie2.command.verify."))
                   for key in translations):
                invalid_json.append(f"{language}: internal diagnostic strings leaked into the resource pack")

    for name in sorted(n for n in names if n.startswith("assets/govnoshevanie2/")
                       and n.endswith((".json", ".mcmeta"))):
        try:
            document = json.loads(pack.read(name).decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            invalid_json.append(f"{name}: {exc}")
            continue

        if name.endswith(".png.mcmeta") and "animation" in document:
            texture = name.removesuffix(".mcmeta")
            if texture not in names:
                missing_refs.append(f"{name} -> {texture}")
            else:
                try:
                    data = pack.read(texture)
                    if data[:8] != b"\x89PNG\r\n\x1a\n":
                        raise ValueError("not a PNG texture")
                    width, height = struct.unpack(">II", data[16:24])
                    animation = document["animation"]
                    frame_width = animation.get("width", min(width, height))
                    frame_height = animation.get("height", min(width, height))
                    if (not isinstance(frame_width, int) or not isinstance(frame_height, int)
                            or frame_width <= 0 or frame_height <= 0
                            or width % frame_width or height % frame_height):
                        raise ValueError("invalid animation frame dimensions")
                    count = (width // frame_width) * (height // frame_height)
                    if animation.get("frametime", 1) <= 0:
                        raise ValueError("nonpositive frame time")
                    for frame in animation.get("frames", range(count)):
                        index = frame.get("index") if isinstance(frame, dict) else frame
                        if not isinstance(index, int) or not 0 <= index < count:
                            raise ValueError(f"frame {index} outside texture's {count} frames")
                        if isinstance(frame, dict) and frame.get("time", 1) <= 0:
                            raise ValueError("nonpositive frame time")
                except (ValueError, TypeError, KeyError, struct.error) as exc:
                    invalid_json.append(f"{name}: {exc}")

        def walk(node: object, parent_key: str = "") -> None:
            if isinstance(node, dict):
                for key, value in node.items():
                    if key == "parent" and isinstance(value, str):
                        namespace, _, model = value.partition(":")
                        if not model:
                            namespace, model = "minecraft", namespace
                        if namespace == "govnoshevanie2":
                            reference = asset_path(namespace, model, "models", ".json")
                            if reference not in names:
                                missing_refs.append(f"{name} -> {reference}")
                    elif key == "model" and isinstance(value, str):
                        namespace, _, model = value.partition(":")
                        if not model:
                            namespace, model = "minecraft", namespace
                        if namespace == "govnoshevanie2":
                            reference = asset_path(namespace, model, "models", ".json")
                            if reference not in names:
                                missing_refs.append(f"{name} -> {reference}")
                    elif key == "textures" and isinstance(value, dict):
                        for texture in value.values():
                            if isinstance(texture, dict):
                                texture = texture.get("sprite")
                            if not isinstance(texture, str) or texture.startswith("#"):
                                continue
                            namespace, _, texture_name = texture.partition(":")
                            if not texture_name:
                                namespace, texture_name = "minecraft", namespace
                            reference = asset_path(namespace, texture_name, "textures", ".png")
                            if reference not in names and reference not in vanilla_textures:
                                missing_refs.append(f"{name} -> {reference}")
                    else:
                        walk(value, key)
            elif isinstance(node, list):
                for value in node:
                    walk(value, parent_key)

        walk(document)

    return {
        "zip_entries": len(names),
        "required_assets": len(REQUIRED_ASSETS),
        "missing_assets": missing,
        "invalid_json": invalid_json,
        "missing_references": sorted(set(missing_refs)),
    }


def polymer_pack_check(host: str, port: int, timeout: float, pack_file: Path) -> dict:
    data = pack_file.read_bytes()
    sha1 = hashlib.sha1(data).hexdigest()
    path = f"/eu.pb4.polymer.autohost/polymer/resources+{sha1}.zip"
    host_for_url = f"[{host}]" if ":" in host and not host.startswith("[") else host
    url = f"http://{host_for_url}:{port}{quote(path, safe='/+')}"
    request = urllib.request.Request(url, headers={"User-Agent": "Govnoshevanie2HealthCheck/1.0"})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        body = response.read()
        status = response.status
        content_type = response.headers.get("Content-Type")
    if status != 200:
        raise ValueError(f"Polymer pack endpoint returned HTTP {status}")
    if body != data:
        raise ValueError("HTTP pack bytes differ from server/polymer/resource_pack.zip")
    with zipfile.ZipFile(pack_file) as archive:
        assets = validate_assets(archive, require_pack_metadata=True)
    if assets["missing_assets"] or assets["invalid_json"] or assets["missing_references"]:
        raise ValueError("resource pack has missing or invalid assets: " + json.dumps(assets, ensure_ascii=False))
    return {
        "url": url,
        "http_status": status,
        "content_type": content_type,
        "sha1": sha1,
        "bytes": len(body),
        "exact_match": True,
        "assets": assets,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1", help="Minecraft and Polymer host (default: localhost)")
    parser.add_argument("--port", type=int, default=25565)
    parser.add_argument("--timeout", type=float, default=5.0)
    parser.add_argument("--server-dir", type=Path, default=ROOT / "server")
    parser.add_argument("--output", type=Path, default=ROOT / ".tools" / "network-check.json")
    args = parser.parse_args()

    checks: dict[str, object] = {"host": args.host, "port": args.port, "checked_at_unix": int(time.time())}
    errors: list[str] = []
    pack_file = args.server_dir / PACK_PATH
    try:
        checks["minecraft_status"] = minecraft_status(args.host, args.port, args.timeout)
    except Exception as exc:  # retain a full machine-readable report on connection/protocol failures
        errors.append(f"minecraft_status: {type(exc).__name__}: {exc}")
    try:
        checks["polymer_pack"] = polymer_pack_check(args.host, args.port, args.timeout, pack_file)
    except Exception as exc:
        errors.append(f"polymer_pack: {type(exc).__name__}: {exc}")
    checks["errors"] = errors
    checks["passed"] = not errors

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(checks, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(json.dumps(checks, indent=2, ensure_ascii=False))
    print(f"Report: {args.output}")
    return 0 if not errors else 1


if __name__ == "__main__":
    sys.exit(main())
