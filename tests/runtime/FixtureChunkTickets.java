package audit;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/** Test-only chunk ticket ownership for disposable native fixtures on the server thread. */
final class FixtureChunkTickets {
    private final Plugin plugin;
    private final Map<BlockKey, ChunkKey> fixtures = new HashMap<>();
    private final Map<ChunkKey, Lease> leases = new HashMap<>();

    FixtureChunkTickets(Plugin plugin) {
        this.plugin = plugin;
    }

    Chunk hold(Location location) {
        World world = location.getWorld();
        if (world == null) throw new IllegalStateException("Fixture world missing");
        BlockKey block = blockKey(location);
        if (fixtures.containsKey(block)) throw new IllegalStateException("Duplicate fixture: " + block);
        ChunkKey key = new ChunkKey(block.world(), block.x() >> 4, block.z() >> 4);
        Lease lease = leases.get(key);
        if (lease == null) {
            Chunk chunk = world.getChunkAt(key.x(), key.z());
            if (!chunk.addPluginChunkTicket(plugin)) {
                throw new IllegalStateException("Unexpected existing fixture ticket: " + key);
            }
            lease = new Lease(chunk);
            leases.put(key, lease);
        }
        lease.references++;
        fixtures.put(block, key);
        return lease.chunk;
    }

    void release(Location location) {
        BlockKey block = blockKey(location);
        ChunkKey key = fixtures.get(block);
        if (key == null) throw new IllegalStateException("Unknown fixture: " + block);
        Lease lease = leases.get(key);
        if (lease.references == 1) {
            if (!lease.chunk.removePluginChunkTicket(plugin)) {
                throw new IllegalStateException("Fixture ticket disappeared: " + key);
            }
            leases.remove(key);
        } else {
            lease.references--;
        }
        fixtures.remove(block);
    }

    void assertEmpty() {
        if (!fixtures.isEmpty() || !leases.isEmpty()) {
            throw new IllegalStateException("Unreleased fixture tickets: fixtures=" + fixtures.size()
                    + ", chunks=" + leases.size());
        }
    }

    // Emergency release only; assertEmpty is required before any success receipt.
    void close() {
        for (Lease lease : leases.values()) lease.chunk.removePluginChunkTicket(plugin);
        fixtures.clear();
        leases.clear();
    }

    private static BlockKey blockKey(Location location) {
        World world = location.getWorld();
        if (world == null) throw new IllegalStateException("Fixture world missing");
        return new BlockKey(world.getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private record BlockKey(UUID world, int x, int y, int z) {}
    private record ChunkKey(UUID world, int x, int z) {}

    private static final class Lease {
        private final Chunk chunk;
        private int references;

        private Lease(Chunk chunk) {
            this.chunk = chunk;
        }
    }
}
