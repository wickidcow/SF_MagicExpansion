"""Require rejected calls, successful owner controls, clean shutdown and exact typed reloads."""
from pathlib import Path
import re
import sys
import verify_quantum_production as ledger


def verify(root):
    ledger.SCENARIOS = {
        "STACKED": (30, 0, 74000, False),
        "NORMAL": (64, 10, 99740, False),
        "SIMPLE": (64, 10, 99740, False),
    }
    ledger.verify(root)
    for phase in ("seed", "verify"):
        text = (root / (phase + ".log")).read_text(encoding="utf-8")
        receipts = [line.split("OWNER_REFUSAL_PASS ", 1)[1] for line in text.splitlines()
                    if "OWNER_REFUSAL_PASS " in line]
        expected = [key + " foreignThread=true unloaded=true" for key in ledger.SCENARIOS]
        if receipts != (expected if phase == "seed" else []):
            raise ValueError("Unexpected ownership receipts " + repr(receipts))
        if re.search(r" (?:ERROR|SEVERE|FATAL)\]|Asynchronous .*?!|Exception in thread", text):
            raise ValueError("Unexpected server error in " + phase)
        if "All RegionFile I/O tasks to complete" not in text:
            raise ValueError("Incomplete shutdown")
    print("VIVARIUM_OWNER_VERIFIED")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
