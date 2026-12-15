"""Fail a disposable native probe before another boot changes its failed world."""
import argparse
import hashlib
import json
import re
import tarfile
from pathlib import Path

PHASES = (
    "item-catalog", "machine-transaction", "generator-behavior",
    "power-relay", "stacked-vivarium", "novelty-container",
)
FAULTS = re.compile(
    r"Thread failed main thread check|Accessing poi chunk off-main|"
    r"Error executing task on Server|Server thread dump|Watchdog Thread|"
    r"A single server tick took"
)
WORLD = "full-stack-smoke-world"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def safe_member(member):
    if not (member.isfile() or member.isdir()):
        raise ValueError(f"unexpected non-regular fixture member: {member.name}")
    return member


def capture(root, phase, exit_code):
    if phase not in PHASES:
        raise ValueError("unknown native probe phase")
    log = root / f"{phase}.console.log"
    matches = []
    if not log.is_file() or not log.stat().st_size:
        matches.append("missing or empty console log")
    else:
        try:
            matches.extend(f"{n}: {line}" for n, line in enumerate(
                log.read_text(encoding="utf-8").splitlines(), 1
            ) if FAULTS.search(line))
        except UnicodeError:
            matches.append("console log is not valid UTF-8")
    if exit_code == 0 and not matches:
        return 0

    # The server subprocess has returned. A nonzero status is not proof of a clean stop.
    # Keep the first failing phase's actual world, not a later boot's overwritten state.
    evidence = root / "native-failure"
    evidence.mkdir(exist_ok=False)
    receipt = {
        "phase": phase, "java_exit": exit_code, "faults": matches,
        "console_sha256": digest(log) if log.is_file() else None,
        "complete_world_archive": False,
    }
    receipt_path = evidence / "receipt.json"
    try:
        properties = root / "server.properties"
        if f"level-name={WORLD}" not in properties.read_text(encoding="utf-8").splitlines():
            raise ValueError("not the expected disposable native world")
        worlds = [root / name for name in (WORLD, WORLD + "_nether", WORLD + "_the_end")]
        worlds = [path for path in worlds if path.exists()]
        if not worlds or worlds[0].name != WORLD or not worlds[0].is_dir():
            raise ValueError("expected overworld is absent")
        receipt["worlds"] = [path.name for path in worlds]
        archive = evidence / "failed-world.tar.gz"
        temporary = evidence / "failed-world.tar.gz.partial"
        with tarfile.open(temporary, "w:gz", compresslevel=1, dereference=False) as bundle:
            for path in worlds:
                bundle.add(path, arcname=path.name, filter=safe_member)
            bundle.add(properties, arcname=properties.name, filter=safe_member)
            for path in (log, root / f"{phase}-result.txt"):
                if path.is_file():
                    bundle.add(path, arcname=path.name, filter=safe_member)
        temporary.rename(archive)
        receipt.update(complete_world_archive=True, archive_bytes=archive.stat().st_size,
                       archive_sha256=digest(archive))
    except (OSError, ValueError, UnicodeError, tarfile.TarError) as error:
        receipt["capture_error"] = str(error)
    finally:
        receipt_path.write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(receipt, indent=2))
    return 1


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("phase", choices=PHASES)
    parser.add_argument("exit_code", type=int)
    args = parser.parse_args()
    raise SystemExit(capture(args.root, args.phase, args.exit_code))
