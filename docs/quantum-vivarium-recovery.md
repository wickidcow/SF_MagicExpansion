# Vivarium output to a placed Networks Quantum Storage

This applies to a normal, simple or stacked vivarium whose Void Touch points to a Quantum Storage block. It requires no configuration or item conversion.

## If a machine stops with a Quantum warning

1. Keep the machine and its storage in place. Pause any transfers connected to them. Save the console lines containing `Quantum production held for manual reconciliation` and the exception that follows.
2. Stop the server normally. Back up the whole world, Slimefun data, storage databases and plugin configuration together. Work from a copy.
3. Check both locations, the Void Touch binding, the storage template, the stored amount, the local output and the machine's energy. The incident records the offered quantity and the last confirmed state. That record alone cannot establish what reached disk.
4. If either side is uncertain, keep the machine paused. Preserve the evidence and use a matched backup from before the incident for recovery. Never clear `magic_quantum_output_hold_v1`, force a second insertion or restore one side of the transfer independently to make production resume.

A source hold stops subsequent production, including local output fallback. Restarting does not reconcile a held operation. Check the console for a second warning if the original source could no longer record the hold. MagicExpansion also records the source independently in `plugins/magicexpansion/quantum-holds/` using its world UUID and block coordinates. Back up that directory together with the database. A stop file still applies after restart even if the database rejected the original marker. A replacement machine at those coordinates also stays paused.

Keep the full incident record, including empty or incomplete files. If the directory is unreadable or a file name cannot identify the source, all three vivarium variants pause. Correct the access problem or restore the matched backup while the server is stopped. Never delete a stop file to force production.

Only failed operations enqueue an independent record. The background writer has a bounded queue. Review any warning about unconfirmed or unfinished writes before restarting. A crash before the record reaches disk can still lose it.

## How the integration handles a failed call

Networks 1.0.71 provides one long-quantity operation. While the same cache is locked, MagicExpansion can confirm a lost return if the original balance, template, ownership, limit, void setting and observed increase agree. It synchronizes the **existing** amount once and checks the result. It never submits the offer again. An ordinary vivarium can route the remaining quantity into its output slots. A productive cycle incurs one energy cost.

A missing owner, an unexpected partial batch, an unprovable void operation or an unverified debit suspends production for review. Intentional capacity refusal leaves the exact producer's charge alone. On older int-only Networks builds, requests needing more than 64 integer batches are refused before insertion to bound server-thread work. Use the long API build for very large arrays.

The server can persist inventory, stock and energy at different times. A crash or power loss can interrupt those saves. Preserve both sides together if the server exits unexpectedly.

## Reproducing the restart test

[The validation workflow](https://github.com/wickidcow/SF_MagicExpansion/blob/e8bd149ed5207f7c98c70e36ba0453f5e3351a74/.github/workflows/quantum-production.yml) shows the pinned Paper launchers, isolated world settings, test plugin descriptor, classpath and receipt checks. Use a fresh disposable world and an explicitly verified candidate JAR. The original fixture uses eight pairs. The extended fixture uses twelve and can also exercise a rejected energy write with a disposable copy of the saved control. Never install the probe in a live world.

The first JVM saves the machine and storage pairs. The second checks the reloaded quantities, energy, binding, template and hold state. Run the Python verifier with the pinned Slimefun Legacy `scripts/runtime/energy_location_capacity` directory on `PYTHONPATH`. It rejects incomplete ledgers and shutdown faults. It compares every typed native item field, preserving list order and numeric types while ignoring the order of compound keys.
