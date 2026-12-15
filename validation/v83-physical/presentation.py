"""Strict evidence rules for v83 automatic presentation repair in disposable chests."""
from __future__ import annotations

import json

SAME = frozenset(("IDENTICAL", "COMPOUND_ORDER"))
PREFIX = "JEG_MULTI_BLOCK_BUILDER_ITEM_"


def name_only(before, after):
    """Require exact typed equality other than the translated custom name."""
    import copy
    left, right = copy.deepcopy(before), copy.deepcopy(after)
    names = []
    for tree in (left, right):
        entries = tree["value"]["entries"]["components"]["entries"]
        names.append(entries.pop("minecraft:custom_name"))
    if left != right or names[0] == names[1]:
        return False
    source, repaired = [json.dumps(name, ensure_ascii=False) for name in names]
    return "建造器" in source and not any("\u3400" <= char <= "\u9fff" for char in repaired)


def trace(history, phases, compare, decode):
    """Keep every raw difference visible. Only independently predicted names can qualify."""
    reports = []
    seed, control, settle = [phases[p] for p in ("seed", "control", "settle")]
    for slot, (old, off, on) in enumerate(zip(seed, control, settle, strict=True)):
        if on["storage"] in SAME:
            continue
        data = dict(key=on["key"], slot=slot, control=off["storage"], predicted=on["presentation"],
                    verified=False)
        reports.append(data)
        original = (history / "source" / f"{slot}.bin").read_bytes()
        reopened = (history / "settled" / f"{slot}.bin").read_bytes()
        try:
            delta = compare(original, reopened)
            data["old_sha256"] = delta["source_sha256"]
            data["new_sha256"] = delta["imported_sha256"]
            data["paths"] = [d["path"] for d in delta["typed_differences"]]
            data["verified"] = (
                old["key"] == off["key"] == on["key"] and old["key"].startswith(PREFIX)
                and old["owner"] == off["owner"] == on["owner"] == "JustEnoughGuide"
                and old["storage"] in SAME and off["storage"] in SAME and on["storage"] == "DIFFERENT"
                and on["presentation"] in SAME and len(data["paths"]) > 0
                and name_only(decode(original)[2], decode(reopened)[2]))
        except (ValueError, OSError, TypeError, KeyError, IndexError) as exc:
            data["parse_error"] = type(exc).__name__
    return reports
