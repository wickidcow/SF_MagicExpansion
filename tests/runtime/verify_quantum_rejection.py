"""Compare the original and changed producer on copies of the same disposable stock."""
from pathlib import Path
import re
import sys


def verify(root):
    expected = {
        "baseline": "stock=50 local=0 energy=48000 held=false coreMarker=false",
        "reject": "stock=50 local=0 energy=48000 held=true coreMarker=true",
        "reopen": "stock=50 local=0 energy=74000 held=true coreMarker=false",
    }
    pids = set()
    for phase, state in expected.items():
        directory = root / ("baseline" if phase == "baseline" else "native")
        marker = (directory / "quantum-probe" / (phase + ".pass")).read_text().strip()
        pid = re.fullmatch(r"PASS " + phase + r" ([1-9][0-9]*)", marker)
        if not pid or pid[1] in pids:
            raise ValueError("Missing or duplicate JVM receipt")
        pids.add(pid[1])
        console = (directory / (phase + ".log")).read_text()
        receipt = "REJECTED_DEBIT " + phase + " " + state
        if console.count(receipt) != 1 or "All RegionFile I/O tasks to complete" not in console:
            raise ValueError("Missing exact completed receipt " + phase)
        for fault in ("Thread failed main thread check", "Accessing poi chunk off-main", "Watchdog Thread",
                      "QUANTUM_PRODUCTION_FAILED", "NoSuchMethodError", "NoClassDefFoundError",
                      "Could not confirm independent Quantum hold", "Cannot load Quantum holds",
                      "Error occurred while enabling", "Error occurred while disabling", "Error executing task on Server"):
            if fault in console:
                raise ValueError(phase + " raised " + fault)
        messages = {
            "Exception while trying to remove the energy-charge": int(phase == "baseline"),
            "Quantum production held for manual reconciliation": int(phase == "reject"),
            "Could not record Quantum output hold in source block data": int(phase == "reject"),
        }
        for text, count in messages.items():
            if console.count(text) != count:
                raise ValueError((phase, text, count))
        errors = [line for line in console.splitlines() if re.search(r" (?:ERROR|FATAL|SEVERE)\]", line)]
        if any(not any(count and text in line for text, count in messages.items()) for line in errors):
            raise ValueError(("Unexpected console error", errors[:4]))
        if ("universal migration has not completed" in console) != (phase != "reopen"):
            raise ValueError("Expected source-only rejection missing or repeated")
        print(receipt)
    files = list((root / "native/plugins").glob("*/quantum-holds/*_17120_96_17120.hold"))
    if len(files) != 1 or "energyBefore=74000, cost=26000" not in files[0].read_text():
        raise ValueError("Missing independent source stop record")
    print("QUANTUM_REJECTED_DEBIT_PASS")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
