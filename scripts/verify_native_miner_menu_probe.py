#!/usr/bin/env python3
"""Verify the native Mining Robot first-created-menu regression is wired into CI."""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]
PROBE = ROOT / "tests/runtime/MachineTransactionProbe.java"
WORKFLOW = ROOT / ".github/workflows/item-catalog-runtime.yml"

source = PROBE.read_text(encoding="utf-8")
workflow = WORKFLOW.read_text(encoding="utf-8")

# The check runs against actual newly created Slimefun block/menu instances
# before item insertion, ticking, viewer opens or preset reloads.
creation = source.split("private Fixture createFixture(SlimefunItem item, Location location)", 1)
assert len(creation) == 2, "Native fixture creation method missing"
method = creation[1].split("private Location location(", 1)[0]
assert method.index("BlockMenu menu = data.getBlockMenu();") < method.index(
    "menu.toInventory().getSize() == 54") < method.index(
    "Slimefun.getTickerTask().pauseMachineTicker(location)")
for guard in (
    "item instanceof ResourceMachine || item instanceof ResourceRandomOneMachine",
    "outputs.length == 36",
    "outputs[i] == i + 18",
    "ItemStack initialLastOutput = menu.getItemInSlot(53)",
    "initialLastOutput == null || initialLastOutput.getType().isAir()",
):
    assert guard in method, f"Missing six-row/output-slot assertion: {guard}"

assert 'initial_six_row_resource_menu_checks=' in source
assert 'resourceMenuLayoutChecks++' in source
assert 'No initial six-row resource-generator menu layout was verified' in source

for required in (
    "tests/runtime/MachineTransactionProbe.java",
    "a8b62908e6fb8fd949f585faa7de30e863c6deaa",
    "Slimefun-Legacy4.1.77.jar",
    "dc44e130ff1279133992797ab09d518fc55a30d8e2eb0a0f831727064219d044",
    "f4aa46b87563ede5c6f80eab7e03fc61d836e1e6bd13fd6636c189672026b9f2",
    "manifest['bundle_revision']==150",
    "SLIMEFUN_SMOKE_VERSION: ${{ matrix.current == 'true' && '4.1.83' || '4.1.77' }}",
    "MACHINE_TRANSACTION_PASS",
):
    assert required in workflow, f"Missing exact runtime evidence check: {required}"

# Keep all four exact historical baseline lanes, and require both explicitly
# pinned experimental paired lanes. Do not silently replace a baseline row
# with a candidate row or let an unrecognized lane satisfy a mere count.
rows = re.findall(r"^\s*- (\{software: (?:paper|purpur), minecraft:[^\n]+\})$", workflow, re.M)
baseline = {
    "{software: paper, minecraft: '1.21.11', java: '21', lane: 'paper-1.21.11'}",
    "{software: paper, minecraft: '26.2', java: '25', lane: 'paper-26.2'}",
    "{software: paper, minecraft: '26.3', java: '25', lane: 'paper-26.3'}",
    "{software: purpur, minecraft: '26.3', java: '25', lane: 'purpur-26.3'}",
}
paired = {
    "{software: paper, minecraft: '1.21.11', java: '21', lane: 'paper-1.21.11-networks-bulk', bulk: 'true'}",
    "{software: paper, minecraft: '26.3', java: '25', lane: 'paper-26.3-networks-bulk', bulk: 'true'}",
}
current = {
    "{software: paper, minecraft: '1.21.11', java: '21', lane: 'paper-1.21.11-r160-bulk', bulk: 'true', current: 'true'}",
    "{software: paper, minecraft: '26.3', java: '25', lane: 'paper-26.3-r160-bulk', bulk: 'true', current: 'true'}",
}
assert len(rows) == len(baseline | paired | current) and set(rows) == baseline | paired | current, "Native baseline or paired lane identity changed"
for required in (
    "if: matrix.current == 'true'",
    "426d9a6bcd9f2085c0483ff8880ec8819e602b4a",
    "15906233899",
    "15913101486",
    "16829251103",
    "audit/current/networks-run.json",
    "Exact Networks 1.0.71 source run is not qualified",
    "1932100",
    "49429589279",
    "95cd17f501789accbb220de0167e5bdf90c6aeeb",
    "SF_Networks1.0.71.jar",
    "b2f04a094db65f81d8878b3c3c747bfe0401dd52c19e160152b59d4adb7712fa",
    "scripts/prepare_current_pair.py",
    "target/SF_MagicExpansion1.1.24.jar",
    "R160_PAIR_PREPARATION_PASS",
):
    assert required in workflow, f"Missing exact r160 paired evidence: {required}"
for required in (
    "if: matrix.bulk == 'true'",
    "15941417581",
    "47540748367",
    "b01af13f8162d1000cec289923a34ea8837ff37c",
    "963c82b0c8e3032a3d7f4a4bb810c83db9aae0d5fea8804dc0db34e93f52d46b",
    "LIVE_STACKED_NETWORKS_BULK_PASS",
):
    assert required in workflow, f"Missing pinned paired runtime evidence: {required}"
assert "gh release upload" not in workflow
assert "v4.1.76" not in workflow
print("PASS: first-created 54-slot resource menu is validated on four unchanged baseline, two historical paired and two current r160 paired runtime lanes")
