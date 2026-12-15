package com.wickidcow.doctorfixture;

import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Chest;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

/** Physical, player-free handoff. Only seed writes to the original chest inventories. */
public final class PhysicalHistory extends JavaPlugin {
    private static final Path HOME = Path.of("history");
    private static final NamespacedKey ID = new NamespacedKey("slimefun", "slimefun_item");
    private static final String GEO = "GEO_PRODUCED_SMALL_URANIUM";
    private static final String STONE = "VANILLA_STONE_CONTROL";
    private static final List<String> CARBON = List.of("RAW_CARBONADO", "CARBON_CHUNK");
    private final String stage = System.getProperty("v84.history.phase", "");
    private final boolean seed = stage.equals("seed");
    private final Map<String, SlimefunItem> registry = new TreeMap<>();
    private final List<String> keys = new ArrayList<>();
    private final List<String> results = new ArrayList<>();
    private final Map<Integer, Inventory> chests = new HashMap<>();
    private ModelAudit models;
    private ItemStack uranium;

    @Override public void onEnable() {
        if (!"disposable".equals(System.getProperty("v84.history"))
                || !List.of("seed", "control", "settle", "baseline", "ordinary", "sync", "replay").contains(stage)) {
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        new BukkitRunnable() {
            int ticks;
            int current;
            boolean initialized;
            @Override public void run() {
                try {
                    require(++ticks < 1800 && Bukkit.isPrimaryThread() && Bukkit.getOnlinePlayers().isEmpty(),
                        "Disposable phase deadline or ownership");
                    if (!Slimefun.getRegistryRuntimeService().getSnapshot().isInitialRegistrationFinalized()) return;
                    if (!initialized) {
                        begin();
                        initialized = true;
                    }
                    // Do bounded work per tick even in the isolated fixture.
                    long until = System.nanoTime() + 9_000_000L;
                    int end = Math.min(current + 24, keys.size());
                    do {
                        inspect(current, keys.get(current));
                        current++;
                    } while (current < end && System.nanoTime() < until);
                    if (current == keys.size()) {
                        cancel();
                        finish();
                    }
                } catch (Throwable error) {
                    cancel();
                    getLogger().severe("PHYSICAL_HISTORY_FAIL " + stage + " slot=" + current
                        + " " + (current < keys.size() ? keys.get(current) : "setup"));
                    error.printStackTrace();
                    Bukkit.shutdown();
                }
            }
        }.runTaskTimer(this, 80, 1);
    }

    private void begin() throws Exception {
        NativeNbtStructuralEvidence.selfTest();
        var world = Bukkit.getWorlds().getFirst();
        require(world.getName().equals("v84-history") && world.getChunkAt(10, 10).addPluginChunkTicket(this),
            "Wrong disposable world or missing chunk ticket");
        for (String row : Files.readAllLines(Path.of("installed.tsv"))) {
            String[] parts = row.split("\t");
            var plugin = Bukkit.getPluginManager().getPlugin(parts[0]);
            require(plugin != null && plugin.isEnabled() && plugin.getPluginMeta().getVersion().equals(parts[1]),
                "Missing plugin/version " + parts[0]);
        }
        var catalog = new ArrayList<String>();
        for (SlimefunItem item : Slimefun.getRegistry().getAllSlimefunItems()) {
            String id = item.getId();
            if (item.getItem() == null || item.getItem().getType().isAir()) {
                catalog.add(id + "\t" + item.getAddon().getName() + "\tEMPTY");
                continue;
            }
            require(registry.putIfAbsent(id, item) == null, "Duplicate registration " + id);
            catalog.add(id + "\t" + item.getAddon().getName() + "\t" + item.getItem().getType());
        }
        Files.write(HOME.resolve(stage + "-catalog.tsv"), catalog, StandardOpenOption.CREATE_NEW);
        verifyConfiguration();
        require(Slimefun.getCfg().getBoolean("stability.item-doctor.enabled")
                && Slimefun.getCfg().getBoolean("stability.item-doctor.repair-chunks-on-load") != stage.equals("control"),
            "Unexpected automatic presentation settings");
        if (seed) {
            keys.addAll(registry.keySet());
            keys.add(GEO);
            keys.add(STONE);
            Files.write(HOME.resolve("keys.txt"), keys, StandardOpenOption.CREATE_NEW);
            Files.createDirectory(HOME.resolve("source"));
        } else {
            keys.addAll(Files.readAllLines(HOME.resolve("keys.txt")));
        }
        require(keys.size() > 1000 && keys.size() < 12000 && keys.containsAll(CARBON)
                && keys.contains("NTW_MONITOR") && keys.contains("SMALL_URANIUM")
                && keys.contains("IE_STORAGE_UNIT_2") && keys.contains("IE_MOB_SIMULATION_CHAMBER"),
            "Unexpected historical registry");
        if (stage.equals("sync") || stage.equals("replay")) models = new ModelAudit();
        uranium = NativeProducer.uranium();
        require("SMALL_URANIUM".equals(id(uranium)), "Unrecognized native quarry output");
        results.add("key\towner\tmaterial\tamount\tstorage\tfresh\tmodel_before\tmodel_after\tsync\tmerge\tpresentation\tvariant");
    }

    private void verifyConfiguration() throws Exception {
        var before = new YamlConfiguration();
        var after = new YamlConfiguration();
        Path file = Path.of("plugins/Slimefun/item-models.yml");
        before.load(Path.of("preboot.yml").toFile());
        after.load(file.toFile());
        int preserved = 0;
        int zeros = 0;
        for (String key : before.getKeys(true)) {
            if (before.isConfigurationSection(key)) continue;
            require(java.util.Objects.equals(before.get(key), after.get(key)), "Existing model changed " + key);
            preserved++;
        }
        for (String key : after.getKeys(true)) {
            if (after.isConfigurationSection(key) || before.isSet(key)) continue;
            if (seed && key.equals("_SLIMEFUN_LEGACY_MIGRATIONS.DEEPCORE_PAXEL_VISUAL_SEPARATION")
                    && Boolean.TRUE.equals(after.get(key))) continue;
            require(Integer.valueOf(0).equals(after.get(key)), "Unexpected automatic model " + key);
            zeros++;
        }
        require(preserved > 1000, "Empty model file");
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        Files.writeString(HOME.resolve(stage + ".map"), hash + " " + preserved + " " + zeros,
            StandardOpenOption.CREATE_NEW);
    }

    private Inventory chest(int i) {
        return chests.computeIfAbsent(i, index -> {
            var block = Bukkit.getWorlds().getFirst().getBlockAt(160 + (index % 8) * 2,
                100 + (index / 64) * 2, 160 + ((index / 8) % 8) * 2);
            if (seed) {
                require(block.getType().isAir(), "Would replace a block");
                block.setType(Material.CHEST, false);
            }
            require(block.getType() == Material.CHEST, "Missing saved chest");
            var inv = ((Chest) block.getState()).getBlockInventory();
            require(inv.getSize() == 27, "Unexpected merged chest");
            return inv;
        });
    }

    private static String id(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().get(ID, PersistentDataType.STRING);
    }

    private static String model(ItemStack item) {
        var floats = item.getItemMeta().getCustomModelDataComponent().getFloats();
        return floats.isEmpty() ? "-" : Float.toString(floats.getFirst());
    }

    private static String compare(ItemStack live, ItemStack reference) {
        if (live.equals(reference)) {
            byte[] a = live.serializeAsBytes(), b = reference.serializeAsBytes();
            if (Arrays.equals(a, b)) return "IDENTICAL";
            Boolean same = NativeNbtStructuralEvidence.equivalent(a, b);
            return same == null ? "UNREADABLE" : same ? "COMPOUND_ORDER" : "TYPED_DIFFERENCE";
        }
        return "DIFFERENT";
    }

    // Predict the automatic v83 action independently, on a copy, without modifying a chest.
    private static String predict(ItemStack live, ItemStack seedItem) {
        ItemStack prediction = ItemStack.deserializeBytes(seedItem.serializeAsBytes());
        var service = Slimefun.getItemDoctorService();
        var observed = service.inspectItem(prediction, true);
        if (observed.getFailures() != 0 || observed.getRepairedStacks() != 1) return "UNEXPLAINED";
        String result = compare(live, prediction);
        byte[] once = prediction.serializeAsBytes();
        var twice = service.inspectItem(prediction, true);
        if (twice.getFailures() != 0 || twice.getRepairedStacks() != 0
                || !Arrays.equals(once, prediction.serializeAsBytes())) return "NON_IDEMPOTENT";
        return result;
    }

    private static String merge(ItemStack source, ItemStack fresh) {
        Inventory test = Bukkit.createInventory(null, 9);
        ItemStack old = ItemStack.deserializeBytes(source.serializeAsBytes());
        old.setAmount(63);
        test.setItem(0, old);
        ItemStack one = ItemStack.deserializeBytes(fresh.serializeAsBytes());
        one.setAmount(1);
        require(test.addItem(one).isEmpty(), "Detached 63+1 inventory lacks room");
        int total = Arrays.stream(test.getContents()).filter(i -> i != null).mapToInt(ItemStack::getAmount).sum();
        require(total == 64, "Lost or duplicated carbon");
        return test.getItem(0).getAmount() == 64 ? "MERGED" : "SPLIT";
    }

    private void inspect(int slot, String key) throws Exception {
        var inventory = chest(slot / 27);
        int inside = slot % 27;
        var item = registry.get(key);
        ItemStack template = key.equals(GEO) ? uranium : key.equals(STONE) ? new ItemStack(Material.STONE, 17)
            : item == null ? null : item.getItem();
        String owner = item == null ? "CONTROL" : item.getAddon().getName();
        byte[] reference = template == null ? null : template.serializeAsBytes();
        Path source = HOME.resolve("source/" + slot + ".bin");
        if (seed) {
            require(reference != null && inventory.getItem(inside) == null, "Missing source or occupied slot");
            inventory.setItem(inside, ItemStack.deserializeBytes(reference));
        }
        ItemStack live = inventory.getItem(inside);
        require(live != null && !live.getType().isAir() && live.getAmount() > 0, "Missing physical stock");
        byte[] saved = live.serializeAsBytes();
        if (seed) Files.write(source, saved, StandardOpenOption.CREATE_NEW);
        if (stage.equals("settle")) Files.write(HOME.resolve("settled/" + slot + ".bin"), saved,
            StandardOpenOption.CREATE_NEW);
        if (!seed && !stage.equals("settle") && !stage.equals("control")) {
            source = HOME.resolve("settled/" + slot + ".bin");
        }
        ItemStack expected = ItemStack.deserializeBytes(Files.readAllBytes(source));
        require(expected.getType() == live.getType() && expected.getAmount() == live.getAmount()
                && java.util.Objects.equals(id(expected), id(live)), "Identity, material or quantity changed");
        String storage = compare(live, expected);
        String presentation = stage.equals("settle") && storage.equals("DIFFERENT") ? predict(live, expected) : "-";
        String variant = key.equals("IE_MOB_DATA_CARD")
            ? (live.getItemMeta().getPersistentDataContainer().has(new NamespacedKey("infinityexpansion2", "mob_data_id"))
                ? "PRESENT" : "MISSING") : "-";
        String similarity = "UNREGISTERED", sync = "-", merged = "-", after = "-";
        if (template != null) {
            var fresh = ItemStack.deserializeBytes(reference);
            fresh.setAmount(live.getAmount());
            similarity = compare(live, fresh);
            after = model(fresh);
            if (models != null) sync = models.classify(saved, fresh);
            if (CARBON.contains(key) || key.equals(GEO)) merged = merge(live, fresh);
            require(Arrays.equals(reference, template.serializeAsBytes()), "Registry changed while classifying");
        }
        require(Arrays.equals(saved, inventory.getItem(inside).serializeAsBytes()), "Probe changed a physical item");
        results.add(String.join("\t", key, owner, live.getType().name(), Integer.toString(live.getAmount()),
            storage, similarity, model(live), after, sync, merged, presentation, variant));
    }

    private void finish() throws Exception {
        if (seed) Bukkit.getWorlds().getFirst().save();
        Files.write(HOME.resolve(stage + "-report.tsv"), results, StandardOpenOption.CREATE_NEW);
        String marker = "PHYSICAL_HISTORY_OBSERVED " + stage + " world=" + Bukkit.getWorlds().getFirst().getUID()
            + " items=" + keys.size() + " chests=" + chests.size();
        Files.writeString(HOME.resolve(stage + ".done"), marker, StandardOpenOption.CREATE_NEW);
        getLogger().info(marker);
        Bukkit.shutdown();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
