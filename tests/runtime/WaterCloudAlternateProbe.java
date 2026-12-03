package audit;

import com.google.gson.Gson;
import io.Yomicer.magicExpansion.MagicExpansion;
import io.Yomicer.magicExpansion.Listener.fishingListener.FishingCompatibility;
import io.Yomicer.magicExpansion.Listener.fishingListener.PlayerFishingWaterCloudListener;
import io.Yomicer.magicExpansion.Listener.fishingListener.WaterCloudAlternateFishing;
import io.Yomicer.magicExpansion.core.MagicExpansionItems;
import io.Yomicer.magicExpansion.utils.WaterCloudRodProficiency;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/** Disposable native fixture. The external offline client sends actual cast/reel/look packets. */
public final class WaterCloudAlternateProbe extends JavaPlugin implements Listener {
    private static final String NAME = "WaterCloudProbe";
    private final Gson gson = new Gson();
    private final List<ItemStack> stagedRewards = new ArrayList<>();
    private Path evidence;
    private World world;
    private MagicExpansion magic;
    private WaterCloudAlternateFishing adapter;
    private Player player;
    private FishHook hook;
    private byte[][] before;
    private int beforeLevel;
    private int beforeTotal;
    private float beforeExp;
    private long lastSequence = -1;
    private long clockOffset;
    private int castsObserved;
    private int manualVetoes;
    private int spawnCallbacks;
    private boolean injected;
    private boolean finished;
    private boolean failed;
    private String scenario = "none";

    @Override public void onEnable() {
        try {
            require("disposable".equals(System.getProperty("watercloud.fixture")), "Explicit disposable fixture marker required");
            evidence = Path.of(System.getProperty("watercloud.evidence"));
            require(Files.isDirectory(evidence), "Evidence directory must already exist");
            magic = MagicExpansion.getInstance();
            world = Bukkit.getWorlds().getFirst();
            world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
            world.setGameRule(GameRule.KEEP_INVENTORY, true);
            world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
            world.setTime(6000);
            world.setStorm(false);
            for (int x = -12; x <= 12; x++) for (int z = -4; z <= 24; z++) {
                world.getBlockAt(x, 69, z).setType(Material.STONE, false);
                world.getBlockAt(x, 70, z).setType(z >= 2 ? Material.WATER : Material.STONE, false);
                for (int y = 71; y <= 76; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
            }
            require(!magic.getConfig().getBoolean(WaterCloudAlternateFishing.ENABLED_PATH, false), "Default/restart alternate mode must remain OFF");
            installDeterministicAdapter();
            verifyReloadComparator();
            Bukkit.getPluginManager().registerEvents(this, this);
            Bukkit.getScheduler().runTaskTimer(this, () -> {
                if (failed || finished) return;
                try { readControl(); } catch (Throwable failure) { fail(failure); }
            }, 1L, 1L);
            Files.writeString(evidence.resolve("ready.txt"), "WATER_CLOUD_NATIVE_READY\n");
        } catch (Throwable failure) { fail(failure); }
    }

    private void installDeterministicAdapter() throws Exception {
        WaterCloudAlternateFishing old = magic.getAlternateFishing();
        old.shutdown();
        HandlerList.unregisterAll(old);
        var constructor = WaterCloudAlternateFishing.class.getDeclaredConstructor(JavaPlugin.class,
                FishingCompatibility.class, PlayerFishingWaterCloudListener.class, DoubleSupplier.class, LongSupplier.class);
        constructor.setAccessible(true);
        // Deterministic entropy exercises the actual one-second transition, aim,
        // claim and payout code. The clock offset is used only for bounded expiry checks.
        adapter = constructor.newInstance(magic, magic.getFishingCompatibility(),
                new PlayerFishingWaterCloudListener(), (DoubleSupplier) () -> 0.0,
                (LongSupplier) () -> System.currentTimeMillis() + clockOffset);
        field(MagicExpansion.class, "alternateFishing").set(magic, adapter);
        magic.getFishingCompatibility().setAlternateHandler(adapter::onFish);
        Bukkit.getPluginManager().registerEvents(adapter, magic);
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        if (!NAME.equals(joined.getName()) || joined.getAddress() == null
                || !joined.getAddress().getAddress().isLoopbackAddress()) {
            joined.kickPlayer("Disposable loopback fixture only");
            return;
        }
        player = joined;
        require(!joined.isOp(), "Native actor must be non-OP");
        joined.setGameMode(GameMode.SURVIVAL);
        joined.setInvulnerable(true);
        joined.setGravity(false);
        joined.teleport(new Location(world, 0.5, 71, 0.5, 0, 12));
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        if (event.getPlayer() == player) getLogger().info("WATER_CLOUD_NATIVE_QUIT");
    }

    @EventHandler(priority = EventPriority.MONITOR) public void observeFishing(PlayerFishEvent event) {
        if (event.getPlayer() != player) return;
        if (event.getState() == PlayerFishEvent.State.FISHING && !event.isCancelled()) {
            hook = event.getHook();
            castsObserved++;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST) public void lateProtection(PlayerFishEvent event) {
        // Registered after the adapter: this is deliberately a later HIGHEST veto.
        if (event.getPlayer() == player && scenario.equals("cancel-manual")
                && event.getState() == PlayerFishEvent.State.REEL_IN) {
            manualVetoes++;
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST) public void stagedSpawn(ItemSpawnEvent event) {
        // Native CraftItem clamps the API's Integer.MAX_VALUE to its stored
        // 32767-tick sentinel before firing ItemSpawnEvent.
        if (player == null || event.getEntity().getPickupDelay() != Short.MAX_VALUE) return;
        try {
            spawnCallbacks++;
            stagedRewards.add(event.getEntity().getItemStack().clone());
            switch (scenario) {
                case "cancel-spawn" -> event.setCancelled(true);
                case "alter-spawn" -> event.getEntity().setItemStack(new ItemStack(Material.DIRT, 23));
                case "toggle-spawn" -> adapter.setEnabled(false);
                case "reload-spawn" -> adapter.reload();
                case "reentry-spawn" -> {
                    if (!injected) {
                        injected = true;
                        Bukkit.getPluginManager().callEvent(new PlayerFishEvent(player, event.getEntity(), hook,
                                EquipmentSlot.HAND, PlayerFishEvent.State.CAUGHT_FISH));
                        Bukkit.getPluginManager().callEvent(new PlayerFishEvent(player, null, hook,
                                EquipmentSlot.HAND, PlayerFishEvent.State.REEL_IN));
                    }
                }
                case "recast-spawn" -> {
                    if (!injected) {
                        injected = true;
                        FishHook replacement = replacementHook();
                        Bukkit.getPluginManager().callEvent(new PlayerFishEvent(player, null, replacement,
                                EquipmentSlot.HAND, PlayerFishEvent.State.FISHING));
                    }
                }
                default -> { }
            }
        } catch (Throwable failure) { fail(failure); event.setCancelled(true); }
    }

    /**
     * Bukkit deliberately cannot World.spawn(FishHook.class). This test-only
     * reentrant callback retires the previous native hook, then constructs a
     * real replacement for the already connected real player. No fake player,
     * plugin production reflection, or protocol impersonation is involved.
     */
    private FishHook replacementHook() throws Exception {
        require(hook != null && hook.isValid(), "Recast requires the original native hook");
        Location point = hook.getLocation().clone();
        Object oldNative = hook.getClass().getMethod("getHandle").invoke(hook);
        Object nativePlayer = player.getClass().getMethod("getHandle").invoke(player);
        Object nativeWorld = world.getClass().getMethod("getHandle").invoke(world);
        // As on a real reel/recast, remove the old hook first: native removal
        // clears its player's current hook reference.
        hook.remove();
        var constructor = Arrays.stream(oldNative.getClass().getConstructors())
                .filter(candidate -> {
                    Class<?>[] types = candidate.getParameterTypes();
                    return types.length == 4 && types[0].isInstance(nativePlayer)
                            && types[1].isInstance(nativeWorld)
                            && types[2] == int.class && types[3] == int.class;
                }).findFirst().orElseThrow();
        Object created = constructor.newInstance(nativePlayer, nativeWorld, 0, 0);
        created.getClass().getMethod("setPos", double.class, double.class, double.class)
                .invoke(created, point.getX(), point.getY(), point.getZ());
        var add = Arrays.stream(nativeWorld.getClass().getMethods())
                .filter(method -> method.getName().equals("addFreshEntity")
                        && method.getParameterCount() == 1
                        && method.getParameterTypes()[0].isInstance(created))
                .findFirst().orElseThrow();
        require(Boolean.TRUE.equals(add.invoke(nativeWorld, created)), "Replacement hook spawn was rejected");
        FishHook replacement = (FishHook) created.getClass().getMethod("getBukkitEntity").invoke(created);
        replacement.setVelocity(new org.bukkit.util.Vector());
        require(replacement.isValid() && replacement.getShooter() == player,
                "Replacement hook is not owned by the connected player");
        return replacement;
    }

    private void readControl() throws Exception {
        Path control = evidence.resolve("control.json");
        if (!Files.isRegularFile(control)) return;
        @SuppressWarnings("unchecked") Map<String, Object> request = gson.fromJson(Files.readString(control), Map.class);
        long sequence = ((Number) request.get("sequence")).longValue();
        if (sequence == lastSequence) return;
        lastSequence = sequence;
        String command = (String) request.get("command");
        Map<String, Object> answer = new HashMap<>();
        answer.put("sequence", sequence);
        answer.put("command", command);
        try {
            if (command.startsWith("prepare ")) prepare(command.substring(8));
            else switch (command) {
                case "status" -> { }
                case "check-untouched" -> {
                    unchanged();
                    require(stagedRewards.isEmpty(), "Default/compatibility mode attempted a custom payout");
                    require(casts().isEmpty(), "Default/compatibility mode created a session");
                }
                case "check-aim" -> {
                    Object cast = cast();
                    require(cast != null && read(cast, "stage").toString().equals("FULL_BITE"), "Native cast did not reach FULL_BITE");
                    require(((Double) read(cast, "charge")) == 0.0, "Looking away increased charge");
                    unchanged();
                }
                case "check-paid" -> paid();
                case "check-unpaid" -> {
                    unchanged();
                    require(world.getEntitiesByClass(Item.class).isEmpty(), "Unpaid staged reward survived rollback");
                    require(casts().isEmpty(), "Failed cast retained a session");
                    if (scenario.equals("cancel-manual")) require(manualVetoes >= 2, "Late manual admission veto did not run");
                    if (scenario.endsWith("spawn")) require(spawnCallbacks > 0, "Expected actual native spawn callbacks");
                }
                case "check-recast" -> {
                    unchanged();
                    require(injected && cast() != null && hook.isValid(), "Replacement cast was removed with the old transaction");
                    require(world.getEntitiesByClass(Item.class).isEmpty(), "Recast retained an uncharged reward");
                    adapter.reload();
                }
                case "check-quit" -> {
                    require(player != null && !player.isOnline() && casts().isEmpty(), "Quit did not retire the native cast");
                    require(world.getEntitiesByClass(FishHook.class).isEmpty(), "Quit retained a fishing hook");
                }
                case "check-rejoined" -> {
                    require(player != null && player.isOnline() && casts().isEmpty(), "Reconnect inherited a cast");
                    unchangedAfterReload();
                }
                case "expire-session" -> clockOffset += 600_000L;
                case "expire-full" -> {
                    clockOffset += 30_000L;
                    // Refresh the owner snapshot after the fixture's clock jump;
                    // this control targets the 30-second state deadline, not the
                    // separately fail-closed stale-snapshot guard.
                    Object active = cast();
                    require(active != null, "Full-bite fixture lost its native cast");
                    var sample = WaterCloudAlternateFishing.class.getDeclaredMethod("sampleHook", active.getClass());
                    sample.setAccessible(true);
                    sample.invoke(adapter, active);
                }
                case "check-full-expiry" -> {
                    require(cast() != null && read(cast(), "stage").toString().equals("WAITING"), "Full-bite timeout did not release its charge");
                    require(((Double) read(cast(), "charge")) == 0.0, "Expired charge persisted");
                    unchanged();
                }
                case "death" -> {
                    player.setInvulnerable(false);
                    player.setHealth(0);
                }
                case "check-death" -> {
                    require(player.isDead() && casts().isEmpty(), "Real player death did not retire its cast");
                    unchanged();
                }
                case "check-respawned" -> {
                    require(player.isOnline() && !player.isDead() && casts().isEmpty(), "Native respawn did not finish cleanly");
                    unchangedAfterReload();
                }
                case "capture" -> capture();
                case "disable" -> {
                    magic.getConfig().set(WaterCloudAlternateFishing.ENABLED_PATH, false);
                    magic.saveConfig();
                    Bukkit.getPluginManager().disablePlugin(magic);
                    require(casts().isEmpty(), "Actual addon disable retained active sessions");
                    require(world.getEntitiesByClass(FishHook.class).isEmpty(), "Actual addon disable retained its hook");
                    unchanged();
                }
                case "persist" -> persist();
                case "restart-check" -> restartCheck();
                case "finish" -> {
                    Files.writeString(evidence.resolve("PASS.txt"), "WATER_CLOUD_CONNECTED_NATIVE_PASS\n");
                    finished = true;
                    Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 5L);
                }
                default -> throw new AssertionError("Unknown fixture command: " + command);
            }
            answer.put("ok", true);
            answer.putAll(status());
        } catch (Throwable failure) {
            answer.put("ok", false);
            answer.put("error", failure.toString());
            fail(failure);
        }
        Files.writeString(evidence.resolve("response.json"), gson.toJson(answer));
    }

    private void prepare(String name) throws Exception {
        require(player != null && player.isOnline() && !player.isDead(), "Connected living fixture player required");
        scenario = name;
        clockOffset = 0;
        magic.getConfig().set("Fish.Compatibility.mode", name.equals("compatibility") ? "COMPATIBILITY" : "AUTO");
        magic.getFishingCompatibility().reload();
        adapter.setEnabled(!name.equals("default"));
        for (FishHook existing : world.getEntitiesByClass(FishHook.class)) existing.remove();
        for (Item item : world.getEntitiesByClass(Item.class)) item.remove();
        player.getInventory().clear();
        ItemStack rod = SlimefunItem.getById(MagicExpansionItems.FISHING_ROD_BETWEEN_WATER_CLOUD_REED.getItemId()).getItem().clone();
        var meta = rod.getItemMeta();
        meta.getPersistentDataContainer().set(new NamespacedKey("audit", "saved_owner"), PersistentDataType.STRING, "existing-owner");
        meta.getPersistentDataContainer().set(new NamespacedKey("audit", "saved_ledger"), PersistentDataType.LONG, 0x1020304050607080L);
        meta.getPersistentDataContainer().set(WaterCloudRodProficiency.LV_KEY, PersistentDataType.INTEGER, 3);
        meta.getPersistentDataContainer().set(WaterCloudRodProficiency.XP_KEY, PersistentDataType.INTEGER, 1198);
        List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
        lore.add(Component.text("Saved rod component").hoverEvent(HoverEvent.showText(Component.text("Keep exactly")))
                .clickEvent(ClickEvent.suggestCommand("/help")).insertion("saved-insertion"));
        meta.lore(lore);
        rod.setItemMeta(meta);
        player.getInventory().setItem(0, ItemStack.deserializeBytes(rod.serializeAsBytes()));
        ItemStack bait = MagicExpansionItems.FISH_LURE_BETWEEN_WATER_CLOUD_REED_JIANJIA.clone();
        bait.setAmount(17);
        var baitMeta = bait.getItemMeta();
        baitMeta.getPersistentDataContainer().set(new NamespacedKey("audit", "old_bait_batch"), PersistentDataType.INTEGER, 731);
        bait.setItemMeta(baitMeta);
        player.getInventory().setItemInOffHand(bait);
        ItemStack sentinel = new ItemStack(Material.DIAMOND, 37);
        var sentinelMeta = sentinel.getItemMeta();
        sentinelMeta.getPersistentDataContainer().set(new NamespacedKey("audit", "untouched"), PersistentDataType.BYTE_ARRAY, new byte[]{2, 0, -1, 7});
        sentinel.setItemMeta(sentinelMeta);
        player.getInventory().setItem(17, sentinel);
        player.getInventory().setHeldItemSlot(0);
        player.setTotalExperience(1234);
        player.setLevel(23);
        player.setExp(0.625f);
        player.teleport(new Location(world, 0.5, 71, 0.5, 0, 12));
        capture();
        stagedRewards.clear();
        spawnCallbacks = 0;
        manualVetoes = 0;
        injected = false;
        hook = null;
    }

    private void capture() {
        before = inventoryBytes();
        beforeLevel = player.getLevel();
        beforeExp = player.getExp();
        beforeTotal = player.getTotalExperience();
    }

    private byte[][] inventoryBytes() {
        ItemStack[] items = player.getInventory().getContents();
        byte[][] bytes = new byte[items.length][];
        for (int i = 0; i < items.length; i++) bytes[i] = items[i] == null || items[i].getType().isAir()
                ? new byte[0] : items[i].serializeAsBytes();
        return bytes;
    }

    private void unchanged() {
        byte[][] after = inventoryBytes();
        if (!Arrays.deepEquals(before, after)) {
            Map<Integer, Object> differences = new HashMap<>();
            for (int i = 0; i < Math.max(before.length, after.length); i++) {
                byte[] original = i < before.length ? before[i] : new byte[0];
                byte[] current = i < after.length ? after[i] : new byte[0];
                if (!Arrays.equals(original, current)) differences.put(i, Map.of(
                        "before", Base64.getEncoder().encodeToString(original),
                        "after", Base64.getEncoder().encodeToString(current)));
            }
            try {
                Files.writeString(evidence.resolve("inventory-mismatch-" + scenario + ".json"), gson.toJson(differences));
            } catch (Exception failure) { throw new AssertionError("Cannot persist native mismatch evidence", failure); }
            throw new AssertionError("Native inventory bytes changed without a paid catch in slots " + differences.keySet());
        }
        require(player.getLevel() == beforeLevel && player.getExp() == beforeExp
                && player.getTotalExperience() == beforeTotal, "Player XP bar/level/total changed");
    }

    /**
     * Native player/world loading may reorder CompoundTag keys and therefore
     * compressed bytes. Compare the complete typed native tree only across that
     * load boundary; live transactions continue to require raw byte equality.
     */
    private void unchangedAfterReload() throws Exception {
        byte[][] after = inventoryBytes();
        require(before.length == after.length, "Reload changed inventory layout");
        Map<Integer, Object> records = new HashMap<>();
        for (int i = 0; i < before.length; i++) {
            require(nativeTag(before[i]).equals(nativeTag(after[i])), "Reload changed complete typed item data in slot " + i);
            records.put(i, Map.of(
                    "before", Base64.getEncoder().encodeToString(before[i]),
                    "after", Base64.getEncoder().encodeToString(after[i]),
                    "fullTypedNBTEqual", true));
        }
        Files.writeString(evidence.resolve("reload-native-bytes-" + scenario + "-" + lastSequence + ".json"), gson.toJson(records));
        require(player.getLevel() == beforeLevel && player.getExp() == beforeExp
                && player.getTotalExperience() == beforeTotal, "Reload changed player XP bar/level/total");
    }

    private static Object nativeTag(byte[] bytes) throws Exception {
        if (bytes.length == 0) return "empty inventory slot";
        Class<?> accounting = Class.forName("net.minecraft.nbt.NbtAccounter");
        Object unlimited = accounting.getMethod("unlimitedHeap").invoke(null);
        return Class.forName("net.minecraft.nbt.NbtIo")
                .getMethod("readCompressed", InputStream.class, accounting)
                .invoke(null, new ByteArrayInputStream(bytes), unlimited);
    }

    private void verifyReloadComparator() throws Exception {
        ItemStack original = new ItemStack(Material.DIAMOND, 37);
        var meta = original.getItemMeta();
        NamespacedKey key = new NamespacedKey("audit", "exact_typed_value");
        meta.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, 731);
        meta.lore(List.of(Component.text("Exact rich lore").hoverEvent(HoverEvent.showText(Component.text("original")))));
        original.setItemMeta(meta);
        ItemStack quantity = original.clone();
        quantity.setAmount(36);
        ItemStack typed = original.clone();
        var typedMeta = typed.getItemMeta();
        typedMeta.getPersistentDataContainer().set(key, PersistentDataType.LONG, 731L);
        typed.setItemMeta(typedMeta);
        ItemStack component = original.clone();
        var componentMeta = component.getItemMeta();
        componentMeta.lore(List.of(Component.text("Exact rich lore").hoverEvent(HoverEvent.showText(Component.text("changed")))));
        component.setItemMeta(componentMeta);
        Object expected = nativeTag(original.serializeAsBytes());
        for (ItemStack mutation : List.of(quantity, typed, component)) {
            require(!expected.equals(nativeTag(mutation.serializeAsBytes())), "Reload comparator ignored a quantity, PDC type or rich component mutation");
        }
    }

    private void paid() throws Exception {
        require(casts().isEmpty() && !stagedRewards.isEmpty(), "No completed native payout");
        ItemStack expectedRod = ItemStack.deserializeBytes(before[0]);
        boolean special = stagedRewards.getFirst().isSimilar(MagicExpansionItems.FISH_SPECIAL_ACTION_BETWEEN_WATER_CLOUD_BAILUYU);
        WaterCloudRodProficiency.award(expectedRod, special ? WaterCloudRodProficiency.XP_SPECIAL : WaterCloudRodProficiency.XP_COMMON);
        require(Arrays.equals(expectedRod.serializeAsBytes(), player.getInventory().getItem(0).serializeAsBytes()), "Paid rod did not preserve exact unrelated components/PDC and one XP award");
        ItemStack expectedBait = ItemStack.deserializeBytes(before[40]);
        expectedBait.setAmount(16);
        require(Arrays.equals(expectedBait.serializeAsBytes(), player.getInventory().getItemInOffHand().serializeAsBytes()), "Catch did not debit exactly one typed historical lure");
        Map<String, Integer> expected = new HashMap<>();
        Map<String, Integer> actual = new HashMap<>();
        for (ItemStack reward : stagedRewards) add(expected, reward);
        ItemStack[] items = player.getInventory().getContents();
        for (int i = 0; i < items.length; i++) {
            if (i == 0 || i == 40) continue;
            if (before[i].length > 0) require(Arrays.equals(before[i], items[i].serializeAsBytes()), "Unrelated inventory slot changed: " + i);
            else if (items[i] != null && !items[i].getType().isAir()) add(actual, items[i]);
        }
        for (Item item : world.getEntitiesByClass(Item.class)) add(actual, item.getItemStack());
        require(actual.equals(expected), "Native reward bytes/quantities differ: " + actual + " expected " + expected);
        require(player.getLevel() == beforeLevel && player.getExp() == beforeExp && player.getTotalExperience() == beforeTotal, "Fishing changed player XP");
        if (scenario.equals("auto")) require(special && stagedRewards.size() == 2, "Full charge did not award exact uncapped doubled special catch");
        if (scenario.equals("reentry-spawn")) require(injected, "Synchronous duplicate reel was not exercised");
        Files.writeString(evidence.resolve("paid-" + scenario + ".json"), gson.toJson(Map.of("rewards", expected, "luresBefore", 17,
                "luresAfter", 16, "rodAfter", Base64.getEncoder().encodeToString(expectedRod.serializeAsBytes()), "nativeCasts", castsObserved)));
    }

    private static void add(Map<String, Integer> counts, ItemStack stack) {
        ItemStack unit = stack.clone();
        unit.setAmount(1);
        String identity = Base64.getEncoder().encodeToString(unit.serializeAsBytes());
        counts.merge(identity, stack.getAmount(), Math::addExact);
    }

    private void persist() throws Exception {
        capture();
        try (var output = new DataOutputStream(Files.newOutputStream(evidence.resolve("saved-inventory.bin")))) {
            output.writeInt(before.length);
            for (byte[] bytes : before) { output.writeInt(bytes.length); output.write(bytes); }
            output.writeInt(beforeLevel); output.writeFloat(beforeExp); output.writeInt(beforeTotal);
        }
        Map<String, Integer> drops = new HashMap<>();
        for (Item item : world.getEntitiesByClass(Item.class)) add(drops, item.getItemStack());
        Files.writeString(evidence.resolve("saved-drops.json"), gson.toJson(drops));
        player.saveData();
        world.save();
        Files.writeString(evidence.resolve("FIRST_PASS.txt"), "WATER_CLOUD_CONNECTED_FIRST_PASS\n");
        finished = true;
        Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 5L);
    }

    private void restartCheck() throws Exception {
        require(player != null && player.isOnline() && casts().isEmpty(), "Restart inherited a fishing session");
        try (var input = new DataInputStream(Files.newInputStream(evidence.resolve("saved-inventory.bin")))) {
            before = new byte[input.readInt()][];
            for (int i = 0; i < before.length; i++) before[i] = input.readNBytes(input.readInt());
            beforeLevel = input.readInt(); beforeExp = input.readFloat(); beforeTotal = input.readInt();
        }
        unchangedAfterReload();
        Map<String, Integer> drops = new HashMap<>();
        for (Item item : world.getEntitiesByClass(Item.class)) add(drops, item.getItemStack());
        @SuppressWarnings("unchecked") Map<String, Double> saved = gson.fromJson(Files.readString(evidence.resolve("saved-drops.json")), Map.class);
        Map<String, Integer> expected = new HashMap<>();
        saved.forEach((key, value) -> expected.put(key, value.intValue()));
        require(nativeCounts(drops).equals(nativeCounts(expected)), "Separate JVM restart changed complete typed world reward quantities/data");
        Files.writeString(evidence.resolve("restart-world-native-bytes-" + lastSequence + ".json"), gson.toJson(Map.of("before", expected, "after", drops)));
    }

    private static Map<Object, Integer> nativeCounts(Map<String, Integer> serialized) throws Exception {
        Map<Object, Integer> result = new HashMap<>();
        for (var entry : serialized.entrySet()) {
            result.merge(nativeTag(Base64.getDecoder().decode(entry.getKey())), entry.getValue(), Math::addExact);
        }
        return result;
    }

    private Map<String, Object> status() throws Exception {
        Map<String, Object> result = new HashMap<>();
        result.put("online", player != null && player.isOnline());
        result.put("castsObserved", castsObserved);
        result.put("activeCount", casts().size());
        result.put("spawns", spawnCallbacks);
        result.put("vetoes", manualVetoes);
        Object cast = cast();
        result.put("stage", cast == null ? "NONE" : read(cast, "stage").toString());
        result.put("charge", cast == null ? 0.0 : read(cast, "charge"));
        if (hook != null && hook.isValid()) {
            Location point = hook.getLocation();
            result.put("hookAlive", true);
            result.put("water", point.getBlock().getType() == Material.WATER || point.clone().subtract(0, .1, 0).getBlock().getType() == Material.WATER);
            result.put("yaw", player == null ? 0.0 : -Math.toDegrees(Math.atan2(point.getX() - player.getEyeLocation().getX(), point.getZ() - player.getEyeLocation().getZ())));
        } else { result.put("hookAlive", false); result.put("water", false); }
        return result;
    }

    @SuppressWarnings("unchecked") private Map<?, ?> casts() throws Exception { return (Map<?, ?>) field(WaterCloudAlternateFishing.class, "casts").get(adapter); }
    private Object cast() throws Exception { return player == null ? null : casts().get(player.getUniqueId()); }
    private static Object read(Object value, String name) throws Exception { return field(value.getClass(), name).get(value); }
    private static Field field(Class<?> type, String name) throws Exception { Field field = type.getDeclaredField(name); field.setAccessible(true); return field; }
    private static void require(boolean condition, String detail) { if (!condition) throw new AssertionError(detail); }
    private void fail(Throwable failure) {
        failed = true;
        getLogger().severe("WATER_CLOUD_NATIVE_FAIL: " + failure);
        failure.printStackTrace();
        try { Files.writeString(evidence.resolve("FAIL.txt"), failure.toString()); } catch (Exception ignored) { }
        Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 5L);
    }
}
