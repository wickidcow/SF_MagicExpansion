"""Private native census. No user paths, server uploads, or published artifact outputs."""
from __future__ import annotations

from collections import Counter
import csv
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from zipfile import ZipFile

ROOT = Path.cwd().resolve()
SOURCE = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "core"))
from scripts.r158_official_addons import verify_records
from scripts.runtime.energy_location_capacity.compare_native_nbt import compare, decode
from presentation import SAME, PREFIX, trace

CHANGED = {"alchimiavitae", "fluffymachines", "galactifun", "infinityexpansion2",
           "justenoughguide", "magicexpansion", "networksexp"}
INCLUDE = CHANGED | {"fastmachines", "flowerpower", "hotbarpets", "infernalexpansion", "supreme"}
AV_RETIRED = {"AV_COMPRESSED_CARBON", "AV_DAMASCUS_STEEL_INGOT", "AV_HARDENED_METAL_INGOT",
              "AV_REINFORCED_ALLOY_INGOT", "AV_STEEL_INGOT"}
LAUNCH = {
    "26.3-273": "2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364",
    "26.4-64": "0836f9303b8a4e5b251c6029965f81447105d6123247a9e53ed9c212a47a6bea",
}
CORE = {83: "1be90c31dd69f42c3508e81b5575d38c57cdc12a9aa03923cf4d6774d1dc5f73",
        84: "abe1f478594a3d65d165fe87a77147a6116c07b0084b093f6c01129a9d1a6403"}
MAP = {83: "bb486ec1705b01649189323465af4e53989f31b8d6d708ab33c9a6adf10d8c4d",
       84: "b7f8a5c3fc7ff2d1f377c84c4d7792301fbc0dde313dc28da0a93abcdf01972c"}
JAVA = Path(os.environ["JAVA_HOME"]) / "bin"
MAP_PATH = "plugins/Slimefun/item-models.yml"
OLD = ROOT / "public"
NEW = ROOT / "candidate"
EVIDENCE = ROOT / "evidence"
TARGET = os.environ["HISTORY_TARGET"]


def require(ok, problem):
    if not ok:
        raise RuntimeError(problem)


def sha(data):
    if isinstance(data, Path):
        with data.open("rb") as stream:
            return hashlib.file_digest(stream, "sha256").hexdigest()
    return hashlib.sha256(data).hexdigest()


def selected():
    lock = ROOT / "core/compatibility/r158-official-addon-releases.json"
    require(sha(lock) == "ee14bd1c94532b156e9757abc9ef39461ad4c9171607439beb2692a6153ad574", "Source lock")
    pins = json.loads(lock.read_bytes())
    require(sha(ROOT / "r158.zip") == "b6a65dbd382c49fa054284a52b44fc1ab4440b129e6f114bca5db0fe410d56e3",
            "Published bundle")
    require(sha(ROOT / "fixtures.zip") == "06a520f7505c148b53c8e85a2e2e94e54fef90dd9219e4993263154c405a9852",
            "Qualification archive")
    with ZipFile(ROOT / "fixtures.zip") as fixtures:
        data = fixtures.read("candidate.zip")
        new_core = fixtures.read("Slimefun-Legacy4.1.84.jar")
    require(sha(data) == "02be8fbd0c62cca2e7875ac7c9b3fc7eb5aa524086708898d05ff0aa3a3cc064", "Candidate")
    jars = {83: {"Slimefun": ("4.1.83", (ROOT / "v83.jar").read_bytes())},
            84: {"Slimefun": ("4.1.84", new_core)}}
    for v in jars:
        require(sha(jars[v]["Slimefun"][1]) == CORE[v], "Core checksum")
    with ZipFile(ROOT / "r158.zip") as old, ZipFile(io.BytesIO(data)) as new:
        for z in (old, new):
            require(z.testzip() is None and len(z.namelist()) == len(set(z.namelist())), "Bundle CRC")
        verify_records(json.loads(old.read("SF_ADDON_MANIFEST.json")), pins, old.read, require_complete=True)
        manifest = json.loads(new.read("SF_ADDON_MANIFEST.json"))
        rows = {r["repository"]: r for r in manifest["addons"]}
        require(manifest["release_eligible"] is False and len(rows) == 45, "Candidate manifest")
        changes = set()
        for entry in pins["releases"]:
            successor = rows[entry["repository"]]
            binary = new.read(successor["jar"])
            require(sha(binary) == successor["sha256"], "New addon checksum")
            if entry["sha256"] != successor["sha256"]:
                changes.add(entry["slug"])
            if entry["slug"] in INCLUDE:
                key = entry["plugin_name"]
                jars[83][key] = entry["plugin_version"], old.read(entry["jar"])
                jars[84][key] = successor["version"], binary
        require(changes == CHANGED and len(jars[83]) == 13, "Wrong addon set")
    return jars


def launcher(root, build):
    launcher = LAUNCH[build]
    server = root / "server.jar"
    def fetch(url, path, expected):
        subprocess.run(["curl", "-fsSL", "--retry", "3", "--max-time", "240", url, "-o", str(path)], check=True)
        require(sha(path) == expected, "Server checksum")
    fetch(f"https://fill-data.papermc.io/v1/objects/{launcher}/paper-{build}.jar", server, launcher)
    with ZipFile(server) as z:
        checksum, url, name = z.read("META-INF/download-context").decode().strip().split("\t")
    require(Path(name).name == name and url.startswith("https://piston-data.mojang.com/"), "Launcher input")
    (root / "cache").mkdir()
    fetch(url, root / "cache" / name, checksum)
    subprocess.run([str(JAVA / "java"), "-Dpaperclip.patchonly=true", "-jar", "server.jar"],
                   cwd=root, timeout=180, check=True)


def install(root, jars, paper):
    plugins = root / "plugins"
    for name, (_, raw) in jars.items():
        (plugins / (name + ".jar")).write_bytes(raw)
    (root / "installed.tsv").write_text("".join(f"{k}\t{v[0]}\n" for k, v in sorted(jars.items())))
    frozen = {"plugins/" + name + ".jar": sha(row[1]) for name, row in jars.items()}
    frozen["server.jar"] = LAUNCH[paper]
    frozen["plugins/PhysicalHistory.jar"] = sha(OLD / "plugins/PhysicalHistory.jar")
    return frozen


def compile_probe():
    inputs = sorted((OLD / "libraries").rglob("*.jar")) + [ROOT / "v83.jar"]
    argfile = OLD / "compile.args"
    argfile.write_text('-cp "' + os.pathsep.join(str(p) for p in inputs) + '"\n')
    sources = [SOURCE / x for x in ("ModelAudit.java", "NativeProducer.java", "PhysicalHistory.java")]
    sources.append(ROOT / "core/scripts/runtime/historical_networks_handoff/NativeNbtStructuralEvidence.java")
    classes = OLD / "classes"
    classes.mkdir()
    subprocess.run([str(JAVA / "javac"), "--release", "25", "-proc:none", "-encoding", "UTF-8",
                    "@" + str(argfile), "-d", str(classes), *map(str, sources)], check=True)
    with ZipFile(OLD / "plugins/PhysicalHistory.jar", "x") as z:
        for path in classes.rglob("*.class"):
            z.write(path, path.relative_to(classes))
        z.writestr("plugin.yml", "name: PhysicalHistory\nmain: com.wickidcow.doctorfixture.PhysicalHistory\n"
                   "version: '1'\napi-version: '1.21'\ndepend: [Slimefun, InfinityExpansion2, Networks]\n")


def boot(root, phase, frozen, audit):
    # Only seed and sync start from an explicitly installed bundled YAML. For
    # every intervening restart require the exact file the previous JVM left.
    if phase in ("seed", "sync"):
        expected = MAP[83 if phase == "seed" else 84]
    elif phase in ("control", "settle"):
        expected = audit["boots"]["seed"]["map_after"]
    else:
        expected = next(reversed(audit["boots"].values()))["map_after"]
    inputs = frozen | {MAP_PATH: expected}
    require(all(sha(root / k) == h for k, h in inputs.items()), "Installed file mismatch " + phase)
    shutil.copyfile(root / MAP_PATH, root / "preboot.yml")
    path = EVIDENCE / (phase + "-console.log")
    with path.open("x") as stream:
        proc = subprocess.Popen([str(JAVA / "java"), "-Xms384M", "-Xmx3400M",
                "-Dsfl.history.producer=disposable", "-Dv84.history=disposable", "-Dv84.history.phase=" + phase,
                "-Dterminal.ansi=false", "-Dterminal.jline=false", "-jar", "server.jar", "--nogui"],
                cwd=root, stdin=subprocess.PIPE, stdout=stream, stderr=subprocess.STDOUT)
        try:
            proc.wait(timeout=230)
        except subprocess.TimeoutExpired:
            try:
                proc.communicate(input=b"stop\n", timeout=40)
            finally:
                if proc.poll() is None:
                    proc.kill()
                    proc.wait()
            raise
    for file in (root / "history").glob(phase + "-*.tsv"):
        shutil.copyfile(file, EVIDENCE / file.name)
    log = path.read_text(errors="replace")
    marker = root / ("history/" + phase + ".done")
    if not marker.exists() or proc.returncode:
        print("\n".join(l[:260] for l in log.splitlines() if re.search("ERROR|Exception|PHYSICAL_HISTORY|Assertion", l))[-1900:])
        raise RuntimeError("Missing completion " + phase)
    require(log.count(marker.read_text()) == 1 and log.count("NATIVE_GEO_PRODUCER_PASS") == 1
            and "All RegionFile I/O tasks to complete" in log, "Incomplete round " + phase)
    uid = re.search(r" world=([0-9a-f-]{36}) ", marker.read_text())[1]
    require(audit.setdefault("world", uid) == uid, "Different physical world")
    with (EVIDENCE / (phase + "-report.tsv")).open() as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    require(len(rows) == len({r["key"] for r in rows}) > 1000, "Incomplete census")
    errors = [l[:180] for l in log.splitlines() if re.search(
        r"\bERROR\b|NoClassDefFoundError|NoSuchMethodError|Accessing poi chunk off-main|Thread failed main thread check"
        r"|Server thread dump|Watchdog Thread|A single server tick took|unclean database shutdown", l, re.I)]
    require(all(sha(root / k) == h for k, h in frozen.items()), "Installed plugin changed")
    seen_map, preserved, zeroes = (root / "history" / (phase + ".map")).read_text().split()
    require(seen_map == sha(root / MAP_PATH), "Map changed after registration " + phase)
    result = dict(pid=proc.pid, inputs=inputs, errors=errors, map_after=seen_map,
                  retained_mappings=int(preserved), added_zero_defaults=int(zeroes),
                  total=sum(int(r["amount"]) for r in rows), slots=len(rows),
                  counts={k: dict(Counter(r[k] for r in rows)) for k in ("storage", "fresh", "sync", "merge")})
    audit["boots"][phase] = result
    print(marker.read_text(), result["counts"], "runtime errors", len(errors), flush=True)
    (EVIDENCE / "observations.json").write_text(json.dumps(audit, indent=2))
    return rows


def main():
    require(os.environ.get("GITHUB_ACTIONS") == "true" and not sys.argv[1:], "Disposable CI only")
    EVIDENCE.mkdir()
    OLD.mkdir()
    NEW.mkdir()
    jars = selected()
    launcher(OLD, "26.3-273")
    (OLD / "plugins/bStats").mkdir(parents=True)
    (OLD / "plugins/bStats/config.yml").write_text("enabled: false\n")
    (OLD / "plugins/Slimefun").mkdir()
    (OLD / "history/settled").mkdir(parents=True)
    (OLD / "eula.txt").write_text("eula=true\n")
    (OLD / "server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nlevel-name=v84-history\n"
        "difficulty=peaceful\nlevel-type=minecraft:flat\nview-distance=2\nsimulation-distance=2\n"
        "generate-structures=false\npause-when-empty-seconds=-1\n"
        'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},'
        '{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],'
        '"biome":"minecraft:plains"}\n')
    with ZipFile(ROOT / "v83.jar") as z:
        (OLD / MAP_PATH).write_bytes(z.read("item-models.yml"))
    compile_probe()
    frozen = install(OLD, jars[83], "26.3-273")
    audit = dict(release_eligible=False, target=TARGET, boots={})
    phases = {}
    phases["seed"] = boot(OLD, "seed", frozen, audit)

    # Reopen an independent stopped copy with ONLY automatic chunk repair disabled.
    # The actual upgrade continues from the original server with its shipped settings.
    control = ROOT / "control"
    shutil.copytree(OLD, control)
    cfg = control / "plugins/Slimefun/config.yml"
    original_cfg = cfg.read_bytes()
    flag = b"repair-chunks-on-load: true"
    require(original_cfg.count(flag) == 1, "Missing v83 chunk repair flag")
    cfg.write_bytes(original_cfg.replace(flag, b"repair-chunks-on-load: false"))
    phases["control"] = boot(control, "control", frozen, audit)
    require((OLD / "plugins/Slimefun/config.yml").read_bytes() == original_cfg, "Changed original config")
    shutil.rmtree(control)
    for phase in ("settle", "baseline"):
        phases[phase] = boot(OLD, phase, frozen, audit)
    evidence = trace(OLD / "history", phases, compare, decode)
    (EVIDENCE / "presentation.json").write_text(json.dumps(evidence, indent=2))
    confirmed = {x["key"] for x in evidence if x["verified"]}
    audit["v83_verified_name_changes"] = len(confirmed)

    runtime = ("server.jar", "libraries", "cache", "versions")
    def inventory():
        return {p.relative_to(OLD): sha(p) for f in OLD.iterdir() if f.name not in runtime
                for p in ([f] if f.is_file() else f.rglob("*")) if p.is_file()}
    original = inventory()
    require(Path("data-storage/Slimefun/block-storage.db") in original, "Missing root database")
    if TARGET != "26.3-273":
        launcher(NEW, TARGET)
    shutil.copytree(OLD, NEW, dirs_exist_ok=True, ignore=lambda p, _: runtime
                    if Path(p) == OLD and TARGET != "26.3-273" else ())
    require(all(sha(NEW / k) == h for k, h in original.items()), "Incomplete stopped copy")
    audit["verified_copy_files"] = len(original)
    frozen = install(NEW, jars[84], TARGET)
    phases["ordinary"] = boot(NEW, "ordinary", frozen, audit)
    with ZipFile(NEW / "plugins/Slimefun.jar") as z:
        (NEW / MAP_PATH).write_bytes(z.read("item-models.yml"))
    for phase in ("sync", "replay"):
        phases[phase] = boot(NEW, phase, frozen, audit)
    require(inventory() == original, "Historical server changed")
    require(len({b["pid"] for b in audit["boots"].values()}) == 7, "Separate JVMs required")
    issues = []
    if len(confirmed) != 25 or confirmed != {r["key"] for r in phases["seed"] if r["key"].startswith(PREFIX)}:
        issues.append("Incomplete v83 name comparison")
    for phase, rows in phases.items():
        if audit["boots"][phase]["errors"]:
            issues.append(phase + " log")
        retired = AV_RETIRED if phase in ("ordinary", "sync", "replay") else set()
        if {r["key"] for r in rows if r["fresh"] == "UNREGISTERED"} != retired:
            issues.append(phase + " unexpected registry loss")
        if phase in ("sync", "replay"):
            if Counter(r["sync"] for r in rows) != {
                    "MODEL_AND_MATCH": 431, "UNCHANGED": 3789, "-": 5, "CONFLICT": 1}:
                issues.append(phase + " unexpected Doctor results")
            if {r["key"] for r in rows if r["sync"] == "-"} != retired:
                issues.append(phase + " expected only retired aliases without current templates")
        for old, r in zip(phases["seed"], rows, strict=True):
            translated = phase == "settle" and r["key"] in confirmed
            conflict = r["sync"] == "CONFLICT" and r["key"] == "IE_MOB_DATA_CARD" and r["variant"] == "MISSING"
            if (any(old[k] != r[k] for k in ("key", "material", "amount", "model_before")) or
                    (r["storage"] not in SAME and not translated) or r["merge"] == "SPLIT" or
                    (r["sync"] not in {"-", "UNCHANGED", "MODEL_AND_MATCH"} and not conflict)):
                issues.append([phase, r["key"], r["storage"], r["merge"], r["sync"]])
    for a, b in zip(phases["sync"], phases["replay"], strict=True):
        if any(a[k] != b[k] for k in ("key", "amount", "owner", "material", "model_before", "model_after", "sync")):
            issues.append(["replay", a["key"]])
    audit.update(issues=issues, result="REVIEW" if issues else "PASS")
    (EVIDENCE / "summary.json").write_text(json.dumps(audit, indent=2))
    require(not issues, "History anomalies " + str(issues[:6]))
    print("V83_PHYSICAL_CENSUS_PASS", TARGET)


if __name__ == "__main__":
    main()
