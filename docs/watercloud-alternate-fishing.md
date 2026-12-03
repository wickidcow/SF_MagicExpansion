# Alternate Water Cloud fishing

The alternate mode is **OFF by default**, including when an existing configuration lacks its setting. An operator can enable it with `/magicexpansion fishing alternate on`, disable it with `/magicexpansion fishing alternate off`, or set `Fish.WaterCloud.alternate-enabled` and run `/magicexpansion reload fishing`. The status command reports both fishing compatibility and alternate mode.

## Playing

Cast a Water Cloud rod from the main hand with a supported lure in its existing bait bag, inventory or offhand. Unbaited rods continue through the existing fishing path. The bobber must be in water to advance or pay a catch.

- Waiting rolls for a light bite once per second, with the existing rod-level bonus.
- A light bite can become a full bite or escape after eight seconds.
- During a full bite, aim horizontally at the bobber. The action bar shows charge and which direction to look. Charge grows only within 15 degrees of the bobber, reaching 100% in approximately four seconds with the original level-dependent bonus.
- Full charge automatically reels. A manual reel uses the original 1% waiting, 40% light-bite, or charge-dependent full-bite chance.
- Full bites escape after 30 seconds or beyond 20 blocks. A session expires after 600 seconds. No catch means no lure charge.

The XP bar, XP level and total player experience are never borrowed for charge feedback. Successful eligible rods retain their item-bound proficiency, existing keys and rich lore. Full-charge rare catches and alternate double-catch bonuses use the existing formula tables; doubled payouts keep both complete stacks.

`AUTO` and `COMPATIBILITY` fishing precedence applies before casts and again before payment. Enabling a detected fishing plugin in AUTO stops pending casts. Reload, mode changes, recasts, held-rod changes, teleport, death, quit and disable retire pending work. No recipe, item/research ID, machine rate, saved-world migration or Black Market receipt is changed.

## Payment and ownership

The player and bobber have separate entity-owned tasks. Bobber tasks provide immutable position/water snapshots; player tasks handle aim and UI. The final hook-location payout requires current ownership of both entities and locations. A temporary owner handoff is retried for one second; an unresolved handoff ends the cast with an explicit no-bait-spent message.

Both automatic and manual requests require a fresh fully dispatched cancellable reel event immediately before payment. This keeps a late protection listener's veto effective even though the original manual event was cancelled to retain the hook during handoff. The session is claimed once before item-spawn callbacks, and retired-hook receipts prevent reentrant classic rewards for the same hook.

Replacement drops are staged with an unavailable pickup delay and checked for exact item data and quantity. A cancelled or altered spawn, changed rod, mode reload, replacement cast or failed bait debit removes the staged drops. Only a confirmed existing bait payment releases those drops and awards item proficiency. This is a bounded synchronous owner transaction; it does not claim arbitrary third-party mutation or process-crash atomicity.

No persistent player references, partial payment records, borrowed XP state or altered native hook timers survive shutdown. If plugin disable occurs outside a hook's owner after scheduling is forbidden, the hook retains its untouched vanilla behavior. There is no new Folia support declaration for MagicExpansion; whole-addon and independent-region acceptance remain separate gates.

## Reproducible validation

`Connected Water Cloud alternate fishing` builds the exact candidate against the checksum-pinned stable API, runs permanent tests, and starts disposable loopback-only servers with the exact published Slimefun Legacy 4.1.83 core. A locked offline Minecraft protocol client connects as a real non-OP player and sends actual cast, look, reel and held-slot packets. Paper 1.21.11 uses a direct matching client. The locked dependency lacks a 26.3 wire schema, so the newer server lane explicitly uses the reviewed, checksum-pinned ViaVersion/ViaBackwards 5.12.3 test bridge with its 26.1 client. The server and addon code remain the exact input JARs; this is not a claim of direct 26.3-client coverage. The separate test plugin provides controlled entropy and time for bounded bite/expiry checks, never a distributable plugin modification.

The native controls cover default OFF and compatibility yield, aim rejection and full charge, late HIGHEST manual cancellation, cancelled/altered item spawns, duplicate/recast/toggle/reload during spawn, quit/reconnect, held-slot change, death, expiry, actual addon disable and a second JVM restart. Ledgers require byte-exact advanced-rod data, unrelated rich lore/PDC, the historical lure's exact one-item debit, untouched inventory slots, player XP and every reward's data and quantity during live transactions. Across native logout/world reload, which can reorder compound keys, they compare the entire typed native NBT tree and retain both raw byte records. No fields, numeric types, component values, list order or quantities are removed from that comparison; negative controls reject quantity loss, changed PDC types and altered rich components. Test artifacts contain the input hashes and per-control receipts; a successful first boot alone is not a pass.

An independent strict NBT reader verifies every native inventory/equipment slot after logout and respawn and twice after the separate-JVM restart: all 43 slots exposed by both pinned native runtimes, including the two beyond the historical 41-slot layout. It also verifies both world reward ledgers, rejects duplicate compound keys, trailing or truncated data and unsupported tag types, and exercises negative controls for numeric types, values, rich components, list order and byte/int/long arrays. Native serialization bytes can differ across save/load solely from compound-key order; the fixture never claims identical compressed bytes across that boundary or rewrites any production data.

The recast-during-spawn control creates a replacement native hook for the already connected player because Bukkit does not allow `World.spawn(FishHook.class)`. That narrowly scoped reflection lives only in the disposable test plugin; the addon contains no NMS hook or fake-player implementation.

Issue #30 also tracks the optional robot actor, recipe/ID migration decisions and broader real-world/Folia acceptance. This adapter does not close those independent requirements.
