"""Restore this workspace's pinned build and Fabric server inputs.

Downloads are verified before they replace files. This prepares the server only;
it never accepts the Minecraft EULA or starts Minecraft.
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path, PurePosixPath
from typing import Any


ROOT = Path(__file__).resolve().parents[1]
TOOLS = ROOT / ".tools"
SERVER = ROOT / "server"
LOCK_PATH = SERVER / "mods.lock.json"
COMPILE_LIBS = TOOLS / "compile-libs"

MINECRAFT_VERSION = "26.3"
FABRIC_LOADER_VERSION = "0.20.1"
FABRIC_INSTALLER_VERSION = "1.1.2"
GRADLE_VERSION = "9.6.0"
JDK_DIR_NAME = "jdk-25.0.5+8"

FABRIC_LAUNCHER_URL = (
    "https://meta.fabricmc.net/v2/versions/loader/26.3/0.20.1/1.1.2/server/jar"
)
FABRIC_LAUNCHER_SHA256 = "70446947655b4f8f286aba896aa4c19a255e8ca8a730636ef2a6017ae4415d95"
FABRIC_LAUNCHER_SIZE = 181838

GRADLE_URL = "https://services.gradle.org/distributions/gradle-9.6.0-bin.zip"
GRADLE_SHA256 = "bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01"
GRADLE_SIZE = 140681093

JDK_URL = (
    "https://github.com/adoptium/temurin25-binaries/releases/download/"
    "jdk-25.0.5%2B8/OpenJDK25U-jdk_x64_windows_hotspot_25.0.5_8.zip"
)
JDK_SHA256 = "636bdc13dc649ddc7d5921c5c7d23cca6e44fd19d662b45cc9c02135a6c96c42"
JDK_SIZE = 141285173

MOJANG_MANIFEST_URL = "https://launchermeta.mojang.com/mc/game/version_manifest_v2.json"
FABRIC_PROFILE_URL = (
    "https://meta.fabricmc.net/v2/versions/loader/26.3/0.20.1/server/json"
)
USER_AGENT = "Govnoshevanie2Bootstrap/1.0 (+local reproducible setup)"


def log(message: str) -> None:
    print(message, flush=True)


def request(url: str, timeout: int = 45) -> urllib.request.Request:
    return urllib.request.Request(url, headers={"User-Agent": USER_AGENT})


def fetch_bytes(url: str, timeout: int = 45) -> bytes:
    last_error: Exception | None = None
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request(url, timeout), timeout=timeout) as response:
                return response.read()
        except Exception as exc:
            last_error = exc
            if attempt < 2:
                time.sleep(attempt + 1)
    raise RuntimeError(f"Download failed for {url}: {last_error}") from last_error


def hash_file(path: Path, algorithm: str) -> str:
    digest = hashlib.new(algorithm)
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def hash_bytes(data: bytes, algorithm: str) -> str:
    return hashlib.new(algorithm, data).hexdigest()


def matches(path: Path, checks: dict[str, str] | None = None, size: int | None = None) -> bool:
    if not path.is_file():
        return False
    if size is not None and path.stat().st_size != size:
        return False
    return all(hash_file(path, algorithm).lower() == value.lower() for algorithm, value in (checks or {}).items())


def download_verified(
    url: str,
    destination: Path,
    *,
    checks: dict[str, str] | None = None,
    size: int | None = None,
) -> Path:
    if matches(destination, checks, size):
        log(f"Verified cached {destination.relative_to(ROOT)}")
        return destination

    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(prefix=destination.name + ".", suffix=".part", dir=destination.parent, delete=False) as tmp:
        temp_path = Path(tmp.name)
        try:
            with urllib.request.urlopen(request(url), timeout=60) as response:
                while block := response.read(1024 * 1024):
                    tmp.write(block)
        except Exception:
            temp_path.unlink(missing_ok=True)
            raise

    try:
        if size is not None and temp_path.stat().st_size != size:
            raise RuntimeError(f"Unexpected size for {url}: {temp_path.stat().st_size}, expected {size}")
        for algorithm, expected in (checks or {}).items():
            actual = hash_file(temp_path, algorithm)
            if actual.lower() != expected.lower():
                raise RuntimeError(f"{algorithm} mismatch for {url}: got {actual}, expected {expected}")
        temp_path.replace(destination)
    except Exception:
        temp_path.unlink(missing_ok=True)
        raise
    log(f"Downloaded and verified {destination.relative_to(ROOT)}")
    return destination


def safe_extract(zip_path: Path, destination: Path) -> None:
    root = destination.resolve()
    with zipfile.ZipFile(zip_path) as archive:
        for info in archive.infolist():
            member = PurePosixPath(info.filename)
            if member.is_absolute() or ".." in member.parts:
                raise RuntimeError(f"Unsafe path in verified archive: {info.filename}")
            target = (destination / Path(*member.parts)).resolve()
            if target != root and root not in target.parents:
                raise RuntimeError(f"Archive path escapes destination: {info.filename}")
        archive.extractall(destination)


def check_java(java: Path) -> bool:
    try:
        result = subprocess.run([str(java), "-version"], capture_output=True, text=True, timeout=15)
        text = result.stderr + result.stdout
        return result.returncode == 0 and '"25.0.5"' in text
    except (OSError, subprocess.SubprocessError):
        return False


def check_gradle(executable: Path, jdk: Path) -> bool:
    try:
        env = os.environ.copy()
        env["JAVA_HOME"] = str(jdk)
        env["PATH"] = str(jdk / "bin") + os.pathsep + env.get("PATH", "")
        result = subprocess.run(
            ["cmd.exe", "/d", "/c", str(executable), "--version"],
            capture_output=True, text=True, timeout=30, env=env,
        )
        return result.returncode == 0 and re.search(r"Gradle 9\.6\.0\b", result.stdout) is not None
    except (OSError, subprocess.SubprocessError):
        return False


def ensure_toolchain() -> None:
    TOOLS.mkdir(parents=True, exist_ok=True)
    jdk_dir = TOOLS / JDK_DIR_NAME
    java = jdk_dir / "bin" / "java.exe"
    if check_java(java):
        log(f"Using Java 25.0.5 at {java.relative_to(ROOT)}")
    else:
        if jdk_dir.exists():
            raise RuntimeError(f"{jdk_dir} exists but is not the pinned Java 25.0.5; move it aside before bootstrapping")
        archive = download_verified( JDK_URL, TOOLS / "jdk.zip", checks={"sha256": JDK_SHA256}, size=JDK_SIZE)
        safe_extract(archive, TOOLS)
        if not check_java(java):
            raise RuntimeError("Pinned JDK archive extracted, but java -version did not report 25.0.5")
        log("Installed verified Java 25.0.5")

    gradle_dir = TOOLS / f"gradle-{GRADLE_VERSION}"
    gradle = gradle_dir / "bin" / "gradle.bat"
    if check_gradle(gradle, jdk_dir):
        log(f"Using Gradle {GRADLE_VERSION} at {gradle.relative_to(ROOT)}")
    else:
        if gradle_dir.exists():
            raise RuntimeError(f"{gradle_dir} exists but is not the pinned Gradle {GRADLE_VERSION}; move it aside before bootstrapping")
        archive = download_verified(GRADLE_URL, TOOLS / "gradle.zip", checks={"sha256": GRADLE_SHA256}, size=GRADLE_SIZE)
        safe_extract(archive, TOOLS)
        if not check_gradle(gradle, jdk_dir):
            raise RuntimeError("Pinned Gradle archive extracted, but gradle --version did not report 9.6.0")
        log(f"Installed verified Gradle {GRADLE_VERSION}")


def load_mod_lock() -> list[dict[str, Any]]:
    if not LOCK_PATH.is_file():
        raise RuntimeError(f"Missing locked mod file: {LOCK_PATH}")
    entries = json.loads(LOCK_PATH.read_text(encoding="utf-8"))
    if not isinstance(entries, list) or not entries:
        raise RuntimeError("server/mods.lock.json must contain a non-empty array")
    for entry in entries:
        file_info = entry.get("file", {})
        filename = Path(file_info.get("filename", "")).name
        if not filename.endswith(".jar") or filename != file_info.get("filename"):
            raise RuntimeError(f"Unsafe or invalid locked filename: {file_info.get('filename')!r}")
        if not file_info.get("url") or not file_info.get("hashes", {}).get("sha512"):
            raise RuntimeError(f"Missing URL or SHA-512 for {entry.get('slug')}")
    return entries


def restore_mods(entries: list[dict[str, Any]]) -> dict[str, Path]:
    mod_dir = SERVER / "mods"
    mod_dir.mkdir(parents=True, exist_ok=True)
    result: dict[str, Path] = {}
    for entry in entries:
        info = entry["file"]
        path = mod_dir / info["filename"]
        download_verified(
            info["url"], path, checks={"sha512": info["hashes"]["sha512"]}, size=info.get("size")
        )
        result[entry["slug"]] = path
    log(f"Verified {len(result)} locked top-level mods")
    return result


def safe_jar_entries(data: bytes, archive_name: str) -> zipfile.ZipFile:
    try:
        return zipfile.ZipFile(io.BytesIO(data))
    except zipfile.BadZipFile as exc:
        raise RuntimeError(f"Invalid nested JAR in {archive_name}") from exc


def extract_compile_jars(mods: dict[str, Path]) -> int:
    COMPILE_LIBS.mkdir(parents=True, exist_ok=True)
    manifest_path = COMPILE_LIBS / ".bootstrap-manifest.json"
    old = {}
    if manifest_path.exists():
        try:
            old = json.loads(manifest_path.read_text(encoding="utf-8")).get("files", {})
        except (json.JSONDecodeError, OSError):
            old = {}

    new_files: dict[str, str] = {}
    seen_digests: set[str] = set()
    nested_count = 0

    def install_jar(data: bytes, filename: str) -> bool:
        digest = hash_bytes(data, "sha256")
        if digest in seen_digests:
            return False
        target_name = filename
        target = COMPILE_LIBS / target_name
        if target.exists() and hash_file(target, "sha256") != digest:
            target_name = f"{Path(filename).stem}-{digest[:10]}.jar"
            target = COMPILE_LIBS / target_name
        if not target.exists() or hash_file(target, "sha256") != digest:
            target.write_bytes(data)
        seen_digests.add(digest)
        new_files[target_name] = digest
        return True

    def visit(data: bytes, source: str) -> None:
        nonlocal nested_count
        with safe_jar_entries(data, source) as archive:
            for name in sorted(archive.namelist()):
                if not name.startswith("META-INF/jars/") or not name.lower().endswith(".jar"):
                    continue
                nested = archive.read(name)
                filename = Path(name).name
                if install_jar(nested, filename):
                    nested_count += 1
                    visit(nested, f"{source}/{filename}")

    for slug in ("fabric-api", "polymer"):
        if slug not in mods:
            raise RuntimeError(f"mods.lock.json must include {slug} to prepare compile APIs")
        root_jar = mods[slug]
        root_data = root_jar.read_bytes()
        install_jar(root_data, root_jar.name)
        visit(root_data, slug)

    # Remove stale files only when the previous bootstrap manifest proves they
    # are still the exact generated file; unrelated user jars are left alone.
    for filename, digest in old.items():
        stale = COMPILE_LIBS / filename
        if filename not in new_files and stale.is_file() and hash_file(stale, "sha256") == digest:
            stale.unlink()

    manifest = {"source_mods": ["fabric-api", "polymer"], "nested_jar_count": nested_count, "files": new_files}
    manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    if nested_count != 54:
        raise RuntimeError(f"Expected 54 unique nested Fabric API + Polymer jars for the locked versions, found {nested_count}")
    log(f"Prepared {len(new_files)} Fabric API + Polymer compilation jars ({nested_count} unique nested jars)")
    return nested_count


def maven_relative_path(coordinate: str) -> str:
    parts = coordinate.split(":")
    if len(parts) not in (3, 4):
        raise RuntimeError(f"Unsupported Fabric Maven coordinate: {coordinate}")
    group, artifact, version = parts[:3]
    classifier = f"-{parts[3]}" if len(parts) == 4 else ""
    return f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}{classifier}.jar"


def download_hashed_library(base_url: str, coordinate: str, target: Path, library: dict[str, Any]) -> Path:
    relative = maven_relative_path(coordinate)
    url = urllib.parse.urljoin(base_url.rstrip("/") + "/", relative)
    checks = {alg: library[alg] for alg in ("sha512", "sha1", "md5") if library.get(alg)}
    size = library.get("size")
    if not checks:
        # Current loader metadata omits checksums for fabric-loader itself. Its
        # Maven checksum sidecar is published alongside the artifact.
        checksum_text = fetch_bytes(url + ".sha1").decode("ascii", errors="strict").strip()
        sha1 = checksum_text.split()[0]
        if not re.fullmatch(r"[0-9a-fA-F]{40}", sha1):
            raise RuntimeError(f"Invalid Maven SHA-1 sidecar for {coordinate}")
        checks["sha1"] = sha1
    return download_verified(url, target, checks=checks, size=size)


def fetch_mojang_metadata() -> tuple[dict[str, Any], dict[str, Any]]:
    manifest = json.loads(fetch_bytes(MOJANG_MANIFEST_URL).decode("utf-8"))
    version = next((item for item in manifest["versions"] if item["id"] == MINECRAFT_VERSION), None)
    if version is None:
        raise RuntimeError(f"Minecraft {MINECRAFT_VERSION} is missing from Mojang's version manifest")
    data = fetch_bytes(version["url"])
    if hash_bytes(data, "sha1").lower() != version["sha1"].lower():
        raise RuntimeError(f"Minecraft {MINECRAFT_VERSION} version metadata SHA-1 mismatch")
    return version, json.loads(data.decode("utf-8"))


def install_vanilla_bundle(version_meta: dict[str, Any]) -> tuple[Path, list[str]]:
    server_download = version_meta["downloads"]["server"]
    raw_server = SERVER / ".fabric" / "server" / f"{MINECRAFT_VERSION}-server.jar"
    download_verified(
        server_download["url"], raw_server,
        checks={"sha1": server_download["sha1"]}, size=server_download["size"],
    )
    libraries_dir = SERVER / "libraries"
    versions_dir = SERVER / "versions" / MINECRAFT_VERSION
    libraries_dir.mkdir(parents=True, exist_ok=True)
    versions_dir.mkdir(parents=True, exist_ok=True)

    classpath: list[str] = []
    with zipfile.ZipFile(raw_server) as bundle:
        library_rows = bundle.read("META-INF/libraries.list").decode("utf-8").splitlines()
        for row in library_rows:
            sha256, coordinate, relative = row.split("\t")
            target = libraries_dir / Path(*PurePosixPath(relative).parts)
            target.parent.mkdir(parents=True, exist_ok=True)
            entry = "META-INF/libraries/" + relative
            data = bundle.read(entry)
            actual = hash_bytes(data, "sha256")
            if actual.lower() != sha256.lower():
                raise RuntimeError(f"Bundled library hash mismatch: {coordinate}")
            if not matches(target, {"sha256": sha256}):
                target.write_bytes(data)
            classpath.append(f"../../libraries/{relative}")

        versions = bundle.read("META-INF/versions.list").decode("utf-8").splitlines()
        matching = [row.split("\t") for row in versions if len(row.split("\t")) == 3 and row.split("\t")[1] == MINECRAFT_VERSION]
        if len(matching) != 1:
            raise RuntimeError(f"Expected one bundled Minecraft {MINECRAFT_VERSION} game jar, found {len(matching)}")
        sha256, _, relative = matching[0]
        version_entry = "META-INF/versions/" + relative
        version_data = bundle.read(version_entry)
        actual = hash_bytes(version_data, "sha256")
        if actual.lower() != sha256.lower():
            raise RuntimeError("Bundled Minecraft game JAR hash mismatch")
        relative_path = PurePosixPath(relative)
        game_jar = versions_dir / Path(*relative_path.parts[1:])
        if not matches(game_jar, {"sha256": sha256}):
            game_jar.parent.mkdir(parents=True, exist_ok=True)
            game_jar.write_bytes(version_data)
        classpath.append(f"../../versions/{MINECRAFT_VERSION}/{game_jar.name}")

    return raw_server, classpath


def install_fabric_runtime() -> tuple[dict[str, Any], list[Path]]:
    profile = json.loads(fetch_bytes(FABRIC_PROFILE_URL).decode("utf-8"))
    if profile.get("inheritsFrom") != MINECRAFT_VERSION or profile.get("mainClass") != "net.fabricmc.loader.impl.launch.knot.KnotServer":
        raise RuntimeError("Fabric server metadata does not match the pinned Minecraft/loader versions")

    libraries_dir = SERVER / "libraries"
    fabric_paths: list[Path] = []
    for library in profile["libraries"]:
        coordinate = library["name"]
        relative = maven_relative_path(coordinate)
        target = libraries_dir / Path(*PurePosixPath(relative).parts)
        download_hashed_library(library.get("url", "https://maven.fabricmc.net/"), coordinate, target, library)
        fabric_paths.append(target)

    loader_jar = next((path for path in fabric_paths if path.name == f"fabric-loader-{FABRIC_LOADER_VERSION}.jar"), None)
    if loader_jar is None:
        raise RuntimeError("Fabric server profile did not provide the pinned loader JAR")
    compile_loader = COMPILE_LIBS / loader_jar.name
    loader_hash = hash_file(loader_jar, "sha256")
    if not compile_loader.exists() or hash_file(compile_loader, "sha256") != loader_hash:
        shutil.copyfile(loader_jar, compile_loader)
    compile_manifest_path = COMPILE_LIBS / ".bootstrap-manifest.json"
    compile_manifest = json.loads(compile_manifest_path.read_text(encoding="utf-8"))
    compile_manifest.setdefault("files", {})[compile_loader.name] = loader_hash
    compile_manifest["total_jar_count"] = len(compile_manifest["files"])
    if compile_manifest["total_jar_count"] != 57:
        raise RuntimeError(f"Expected 57 total compile JARs including Fabric Loader, found {compile_manifest['total_jar_count']}")
    compile_manifest_path.write_text(json.dumps(compile_manifest, indent=2) + "\n", encoding="utf-8")

    prepare_maven_cache(profile)

    launcher_copy = SERVER / "fabric-server-launch.jar"
    download_verified(
        FABRIC_LAUNCHER_URL, launcher_copy,
        checks={"sha256": FABRIC_LAUNCHER_SHA256}, size=FABRIC_LAUNCHER_SIZE,
    )
    log(f"Prepared Fabric {FABRIC_LOADER_VERSION} server libraries; the official launch jar will install on a later server start")
    return profile, fabric_paths


def prepare_maven_cache(profile: dict[str, Any]) -> None:
    """Cache the precise Loom launcher dependencies using profile-pinned jars."""
    wanted = {
        "net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7",
        *(f"org.ow2.asm:{artifact}:9.10.1" for artifact in ("asm", "asm-analysis", "asm-commons", "asm-tree", "asm-util")),
    }
    base = TOOLS / "maven"
    by_name = {item["name"]: item for item in profile["libraries"]}
    for coordinate in sorted(wanted):
        library = by_name.get(coordinate)
        if library is None:
            raise RuntimeError(f"Fabric profile is missing build dependency {coordinate}")
        relative = maven_relative_path(coordinate)
        artifact_url = urllib.parse.urljoin(library.get("url", "https://maven.fabricmc.net/").rstrip("/") + "/", relative)
        jar = base / Path(*PurePosixPath(relative).parts)
        download_hashed_library(library.get("url", "https://maven.fabricmc.net/"), coordinate, jar, library)

        pom_url = artifact_url[:-4] + ".pom"
        pom = jar.with_suffix(".pom")
        sha1 = fetch_bytes(pom_url + ".sha1").decode("ascii", errors="strict").strip().split()[0]
        if not re.fullmatch(r"[0-9a-fA-F]{40}", sha1):
            raise RuntimeError(f"Invalid Maven POM SHA-1 for {coordinate}")
        download_verified(pom_url, pom, checks={"sha1": sha1})
    log(f"Cached {len(wanted)} exact Loom runtime coordinates in .tools/maven")


def main() -> int:
    ensure_toolchain()
    entries = load_mod_lock()
    mods = restore_mods(entries)
    extract_compile_jars(mods)

    version, version_meta = fetch_mojang_metadata()
    log(f"Verified Mojang metadata for Minecraft {version['id']}")
    _, vanilla_classpath = install_vanilla_bundle(version_meta)
    profile, fabric_libraries = install_fabric_runtime()
    log(
        f"Prepared {len(vanilla_classpath)} vanilla classpath entries and "
        f"{len(fabric_libraries)} Fabric loader libraries for {profile['mainClass']}"
    )
    log("Bootstrap complete. No EULA file was written and Minecraft was not launched.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as error:
        print(f"bootstrap failed: {error}", file=sys.stderr, flush=True)
        raise
