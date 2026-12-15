"""Check the completed seed and restart logs from the disposable Quantum production probe."""
import json
from pathlib import Path
import re
import sys

SCENARIOS = {
    "CONTROL": (30, 0, 74000, False),
    "AFTER_ADD": (30, 0, 74000, False),
    "AFTER_SYNC": (30, 0, 74000, False),
    "SPLIT": (64, 10, 99740, False),
    "BEFORE_ADD": (10, 0, 100000, True),
    "RETIRED": (10, 0, 100000, True),
    "VOID": (64, 0, 74000, False),
    "NO_SPACE": (60, 0, 100000, False),
    "PARTIAL_EXACT": (29, 0, 100000, True),
    "VOID_LOST_RETURN": (64, 0, 100000, True),
    "ENERGY_MOVED": (30, 0, 99999, True),
    "FALSE_SUCCESS": (10, 0, 100000, True),
}
FAULT = re.compile(
    r"QUANTUM_PRODUCTION_FAILED|Thread failed main thread check|Accessing poi chunk off-main|"
    r"Error executing task on Server|Server thread dump|Watchdog Thread|A single server tick took|"
    r"Error occurred while (?:enabling|disabling)|Could not record Quantum output hold|"
    r"NoSuchMethodError|NoClassDefFoundError|Could not load plugin|Exception in thread"
)


def verify(root):
    from compare_native_nbt import compare
    pids = set()
    for phase in ("seed", "verify"):
        marker = (root / "quantum-probe" / (phase + ".pass")).read_text().strip()
        result = re.fullmatch(r"PASS " + phase + r" ([1-9][0-9]*)", marker)
        if not result or result[1] in pids:
            raise ValueError("Missing or duplicate JVM receipt")
        pids.add(result[1])
        console = (root / (phase + ".log")).read_text(encoding="utf-8")
        faults = [line for line in console.splitlines() if FAULT.search(line)]
        if faults or "Stopping server" not in console:
            raise ValueError(f"{phase} shutdown or runtime failure {faults[:5]}")
        expected_holds = sum(held for _, _, _, held in SCENARIOS.values()) if phase == "seed" else 0
        if console.count("Quantum production held for manual reconciliation") != expected_holds:
            raise ValueError(f"{phase} had an unexpected number of incidents")
        lines = [line.split("QUANTUM_LEDGER ", 1)[1] for line in console.splitlines() if "QUANTUM_LEDGER " in line]
        expected = [f"{phase} {name} stored={count} local={local} energy={energy} held={str(held).lower()}"
                    for name, (count, local, energy, held) in SCENARIOS.items()]
        if lines != expected:
            raise ValueError(f"{phase} ledger mismatch {lines!r}")
        print(marker, *lines, sep="\n")


    evidence = {}
    for case in SCENARIOS:
        for role in ("fish", "binding", "template"):
            key = case + "." + role
            directory = root / "quantum-probe"
            evidence[key] = compare((directory / key).read_bytes(), (directory / (key + ".reloaded")).read_bytes())
    (root / "native-items.json").write_text(json.dumps(evidence, indent=2), encoding="utf-8")
    errors = {k: v["typed_differences"] for k, v in evidence.items()
              if not v["typed_tree_equal_ignoring_compound_order_only"] or v["typed_differences"]}
    print("Native items checked", len(evidence), "byte-identical",
          sum(v["compressed_bytes_equal"] for v in evidence.values()), "typed mismatches", len(errors))
    if errors:
        raise ValueError("Native item changed " + json.dumps(errors)[:4000])


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
