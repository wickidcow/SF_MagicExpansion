"""Isolated candidate rehearsal. Never issues an official published-pair receipt."""
from pathlib import Path
import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile

TOP = Path.cwd().resolve()
BASE = TOP / "core"
CORE = "f4898309dc09da438c4d385c77259a923257399e"
CORE_DIGEST = "abe1f478594a3d65d165fe87a77147a6116c07b0084b093f6c01129a9d1a6403"
NETWORKS = "95cd17f501789accbb220de0167e5bdf90c6aeeb"
NETWORKS_DIGEST = "b2f04a094db65f81d8878b3c3c747bfe0401dd52c19e160152b59d4adb7712fa"
MOJANG_264 = "1b7108022d738aa558ae4834cc361f9fc0082f63b9d4962f21b191866e62465d"


def candidate_helpers(temp):
    # Keep the original checkout and the physical probes unchanged. Both
    # the producer and consumer label this as candidate-only style evidence.
    target = temp / "candidate-helpers"
    shutil.copytree(BASE / "scripts", target / "scripts")
    module = target / "scripts/runtime/paired_addon_storage"
    label = b"actual_loaded_published_addons_reconstructed_legacy_setters"
    for name, expected in [
        ("run_probe.py", "62ecba4039f06fec01c64ec870af4a07f8dc042cf6b1470c5d30e84211254af7"),
        ("PairedStorageReceipt.java", "a5f00ec7ca807a419afcea4815474183f0c5b315a2f53d27225dfbe67b16fe54"),
    ]:
        path = module / name
        content = path.read_bytes()
        if hashlib.sha256(content).hexdigest() != expected or content.count(label) != 1:
            raise ValueError("Unexpected paired fixture helper " + name)
        path.write_bytes(content.replace(label, label.replace(b"published", b"candidate")))
    sys.path.insert(0, str(target))
    from scripts.runtime.paired_addon_storage import run_probe
    return run_probe


def prepare(pair, inputs, label):
    require = pair.require
    lock = pair.load_lock()
    # Use the common fixture and runtime pins, never its legacy addon selections.
    release = pair.read_json(pair.HERE / "release-lock.json")
    require(pair.digest(pair.HERE / "release-lock.json") ==
            "73247ec243a219514ad6655a1780e9c80dc3618f1d23e403bb4f0222dcb9249d", "Unexpected baseline")
    require(lock["fixture_sources"] == release["fixture_sources"]
            and lock["platforms"] == release["platforms"], "Fixture contract changed")
    platforms = dict(lock["platforms"])
    extras = pair.read_json(BASE / "compatibility/resource-pack-doctor-runtimes.json")
    for pin in extras["additional_numeric_runtimes"]:
        if pin["label"] in ("paper-26.4-64-alpha", "purpur-26.4-2664-experimental"):
            family, version, build, _ = pin["label"].split("-")
            platforms[pin["label"]] = dict(software=family.capitalize(), minecraft=version, build=build,
                                            url=pin["url"], launcher_sha256=pin["sha256"], mojang_sha256=MOJANG_264)
    platform = platforms[label]
    metadata = dict(schema=1, source_commit=CORE, core_version="4.1.84", core_sha256=CORE_DIGEST)
    version = pair.validate_core(inputs / "core.jar", metadata, CORE)
    networks = pair.validate_jar(inputs / "networks.jar", "Networks", "1.0.71")
    require(networks["sha256"] == NETWORKS_DIGEST and networks["bytes"] == 1932100, "Wrong #157 jar")
    ie = release["addons"]["ie2"]
    published = pair.validate_published_jar(inputs / "ie2.jar", ie)
    fixtures = pair.verify_fixture_sources(TOP / "networks", lock)
    (inputs / "fixture").mkdir()
    for item in fixtures:
        shutil.copyfile(TOP / "networks/tests/runtime" / Path(item["file"]).name, inputs / item["file"])
    manifest = dict(schema=1, release_eligible=False, scope="PR #157 rehearsal with published IE2",
                    source=CORE, core_version=version, fixture_sources=fixtures, platform=platform,
                    inputs={"core": pair.file_identity(inputs / "core.jar"),
                            "networks": networks | {"source": NETWORKS, "publication": "unpublished"},
                            "ie2": published | {"source": ie["source"], "publication": "v2.0.24"}})
    return manifest, platform


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true" or sys.argv[1:]:
        raise ValueError("Disposable CI only")
    temp = Path(os.environ["RUNNER_TEMP"]).resolve(strict=True)
    pair = candidate_helpers(temp)
    require = pair.require
    inputs = TOP / "inputs"
    work = pair.new_temporary_directory(temp / "ie2-candidate")
    manifest, platform = prepare(pair, inputs, os.environ["PAIR_PLATFORM"])
    pair.write_json(work / "inputs.json", manifest)
    java = Path(os.environ["JAVA_HOME"]) / "bin/java"
    server = work / "server.jar"
    pair.download(platform["url"], server, platform["launcher_sha256"])
    with zipfile.ZipFile(server) as archive:
        expected, url, filename = archive.read("META-INF/download-context").decode().strip().split("\t")
    require(expected == platform["mojang_sha256"] and Path(filename).name == filename
            and url.startswith("https://piston-data.mojang.com/"), "Unexpected launcher input")
    (work / "cache").mkdir()
    pair.download(url, work / "cache" / filename, expected)
    subprocess.run([str(java), "-Dpaperclip.patchonly=true", "-jar", "server.jar"],
                   cwd=work, timeout=180, check=True)
    plugins = work / "plugins"
    (plugins / "bStats").mkdir(parents=True)
    (plugins / "bStats/config.yml").write_text("enabled: false\n")
    for key, name in (("core", "Slimefun.jar"), ("networks", "Networks.jar"), ("ie2", "InfinityExpansion2.jar")):
        shutil.copyfile(inputs / (key + ".jar"), plugins / name)
        require(pair.file_identity(plugins / name) ==
                {field: manifest["inputs"][key][field] for field in ("bytes", "sha256")}, "Plugin changed")
    jars = sorted((work / "libraries").rglob("*.jar")) + sorted((work / "versions").rglob("*.jar"))
    pair.compile_probes(java.parent.parent, work, inputs, jars)
    (work / "eula.txt").write_text("eula=true\n")
    settings = {"server-ip": "127.0.0.1", "server-port": 0, "online-mode": "false", "level-name": "fixture",
                "level-type": "minecraft:flat", "generate-structures": "false", "view-distance": 2,
                "simulation-distance": 2, "enable-rcon": "false", "enable-query": "false",
                "pause-when-empty-seconds": -1,
                "generator-settings": json.dumps({"biome": "minecraft:plains", "features": False, "lakes": False,
                    "layers": [{"block": "minecraft:bedrock", "height": 1},
                               {"block": "minecraft:dirt", "height": 2},
                               {"block": "minecraft:grass_block", "height": 1}], "structure_overrides": []},
                    separators=(",", ":"))}
    (work / "server.properties").write_text("".join(str(k) + "=" + str(v) + "\n" for k, v in settings.items()))
    bound = {path.relative_to(work).as_posix(): pair.file_identity(path)
             for path in [server, *sorted(plugins.glob("*.jar"))]}
    seed, verify = [pair.run_phase(java, work, phase, manifest, platform, bound) for phase in ("seed", "verify")]
    require(seed["pid"] != verify["pid"] and seed["token"] != verify["token"], "Separate JVMs required")
    require(seed["startup"]["registered_style_audit"] == verify["startup"]["registered_style_audit"],
            "Registration drift across restart")
    require(pair.read_json(work / "inputs.json") == manifest, "Input record changed")
    for phase in ("seed", "verify"):
        log = pair.read_log(work / (phase + "-console.log"))
        require("All RegionFile I/O tasks to complete" in log and "Accessing poi chunk off-main" not in log
                and "Thread failed main thread check" not in log, "Incomplete shutdown or thread error")
    pair.write_json(work / "candidate-only.json", dict(release_eligible=False, result="PASS", files=bound))
    print("CANDIDATE_ONLY_IE2_NETWORKS_PASS", platform["software"], platform["minecraft"], platform["build"])


if __name__ == "__main__":
    main()
