package audit;

import com.google.gson.Gson;
import com.xzavier0722.mc.plugin.slimefun4.storage.util.StorageCacheUtils;
import io.Yomicer.magicExpansion.core.MagicExpansionItems;
import io.Yomicer.magicExpansion.items.misc.RightClickMan;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.player.PlayerProfile;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import io.github.thebusybiscuit.slimefun4.libraries.dough.protection.Interaction;
import io.github.thebusybiscuit.slimefun4.libraries.dough.protection.ProtectionModule;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** A real connected player, native robot menu, protection module and Slimefun target menu. */
public final class RightClickRobotProbe extends JavaPlugin implements Listener {
    private final Gson gson = new Gson();
    private final List<Map<String, Object>> receipts = new ArrayList<>();
    private final List<Block> targets = new ArrayList<>();
    private Path evidence;
    private World world;
    private Player player;
    private RightClickMan robot;
    private Method tick;
    private Block source;
    private Block east;
    private Block west;
    private BlockMenu sourceMenu;
    private SlimefunItem targetItem;
    private String scenario = "idle";
    private boolean sourceAllowed = true;
    private boolean targetAllowed = true;
    private boolean active;
    private boolean failed;
    private int sourceChecks;
    private int targetChecks;
    private int events;
    private int cancelled;
    private long lastSequence = -1;

    @Override public void onEnable() {
        // Slimefun finalizes its item registry in its own deferred startup task.
        Bukkit.getScheduler().runTaskLater(this, this::initialize, 20L);
    }

    private void initialize() {
        try {
            require("disposable".equals(System.getProperty("robot.fixture")), "Disposable marker required");
            evidence = Path.of(System.getProperty("robot.evidence"));
            require(Files.isDirectory(evidence), "Evidence directory must exist");
            world = Bukkit.getWorlds().getFirst();
            world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
            world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
            world.setTime(6000);
            world.setStorm(false);
            for (int x = -4; x <= 12; x++) for (int z = -4; z <= 4; z++) {
                world.getBlockAt(x, 70, z).setType(Material.STONE, false);
                for (int y = 71; y <= 75; y++) world.getBlockAt(x, y, z).setType(Material.AIR, false);
            }
            robot = (RightClickMan) SlimefunItem.getById(MagicExpansionItems.RIGHT_CLICK_MAN.getItemId());
            targetItem = SlimefunItem.getById("ELECTRIC_FURNACE");
            require(robot != null && targetItem != null, "Registered production machines required");
            source = world.getBlockAt(4, 71, 0);
            east = source.getRelative(1, 0, 0);
            west = source.getRelative(-1, 0, 0);
            var controller = Slimefun.getDatabaseManager().getBlockDataController();
            source.setType(robot.getItem().getType(), false);
            sourceMenu = controller.createBlock(source.getLocation(), robot.getId()).getBlockMenu();
            for (BlockFace face : List.of(BlockFace.UP, BlockFace.DOWN, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST, BlockFace.NORTH)) {
                Block target = source.getRelative(face);
                targets.add(target);
                target.setType(targetItem.getItem().getType(), false);
                controller.createBlock(target.getLocation(), targetItem.getId());
                Slimefun.getTickerTask().disableTicker(target.getLocation());
            }
            Slimefun.getTickerTask().disableTicker(source.getLocation());
            require(sourceMenu != null, "Robot native persisted menu required");
            tick = RightClickMan.class.getDeclaredMethod("tick", Block.class);
            tick.setAccessible(true);
            Slimefun.getProtectionManager().registerModule(Bukkit.getPluginManager(), getName(), ignored -> new ProtectionModule() {
                @Override public void load() { }
                @Override public Plugin getPlugin() { return RightClickRobotProbe.this; }
                @Override public boolean hasPermission(OfflinePlayer actor, Location location, Interaction interaction) {
                    if (!active || interaction != Interaction.INTERACT_BLOCK) return true;
                    require(player != null && actor.getUniqueId().equals(player.getUniqueId()), "Unexpected borrowed identity");
                    if (same(location, source)) {
                        sourceChecks++;
                        return sourceAllowed;
                    }
                    if (targets.stream().anyMatch(target -> same(location, target))) {
                        targetChecks++;
                        if (scenario.equals("core-error")) throw new IllegalStateException("Intentional disposable protection-module error witness");
                        return targetAllowed;
                    }
                    return true;
                }
            });
            Bukkit.getPluginManager().registerEvents(this, this);
            Bukkit.getScheduler().runTaskTimer(this, () -> {
                if (failed) return;
                try { readControl(); } catch (Throwable failure) { fail(failure); }
            }, 1L, 1L);
            Files.writeString(evidence.resolve("ready.txt"), "RIGHT_CLICK_ROBOT_NATIVE_READY\n");
        } catch (Throwable failure) { fail(failure); }
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        if (!"WaterCloudProbe".equals(joined.getName()) || joined.getAddress() == null
                || !joined.getAddress().getAddress().isLoopbackAddress()) {
            joined.kickPlayer("Disposable loopback fixture only");
            return;
        }
        player = joined;
        require(!player.isOp(), "Non-OP connected actor required");
        player.setGameMode(GameMode.SURVIVAL);
        player.setInvulnerable(true);
        player.setGravity(false);
        player.teleport(new Location(world, .5, 71, .5));
    }

    @EventHandler(priority = EventPriority.LOWEST) public void earlyVeto(PlayerInteractEvent event) {
        if (ours(event) && scenario.equals("cancel-lowest")) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR) public void observe(PlayerInteractEvent event) {
        if (!ours(event)) return;
        events++;
        if (event.isCancelled()) cancelled++;
        if (events == 1 && scenario.equals("revoke-source")) sourceAllowed = false;
        if (events == 1 && scenario.equals("move-away")) {
            require(player.teleport(new Location(world, 100.5, 71, .5)), "Control teleport failed");
        }
    }

    private boolean ours(PlayerInteractEvent event) {
        return active && event.getPlayer() == player && event.getClickedBlock() != null
                && targets.contains(event.getClickedBlock());
    }

    private void readControl() throws Exception {
        Path control = evidence.resolve("control.json");
        if (!Files.isRegularFile(control)) return;
        @SuppressWarnings("unchecked") Map<String, Object> request = gson.fromJson(Files.readString(control), Map.class);
        long sequence = ((Number) request.get("sequence")).longValue();
        if (sequence == lastSequence) return;
        lastSequence = sequence;
        String command = (String) request.get("command");
        Map<String, Object> answer = new LinkedHashMap<>();
        answer.put("sequence", sequence);
        answer.put("command", command);
        try {
            if (command.startsWith("check ")) answer.putAll(check(command.substring(6)));
            else if (command.equals("finish")) {
                Files.writeString(evidence.resolve("receipts.json"), gson.toJson(receipts));
                Files.writeString(evidence.resolve("PASS.txt"), "RIGHT_CLICK_ROBOT_NATIVE_COMPLETE\n");
                Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 8L);
            } else require(command.equals("status"), "Unknown command");
            answer.put("ok", true);
            answer.put("online", player != null && player.isOnline());
            answer.put("profile", player != null && PlayerProfile.find(player).isPresent());
            answer.put("menusReady", StorageCacheUtils.getMenu(source.getLocation()) != null
                    && targets.stream().allMatch(target -> StorageCacheUtils.getMenu(target.getLocation()) != null));
        } catch (Throwable failure) {
            answer.put("ok", false);
            answer.put("error", failure.toString());
            fail(failure);
        }
        Files.writeString(evidence.resolve("response.json"), gson.toJson(answer));
    }

    private Map<String, Object> check(String name) throws Exception {
        require(player != null && player.isOnline() && PlayerProfile.find(player).isPresent(), "Connected loaded actor required");
        active = false;
        scenario = name;
        player.closeInventory();
        Location actorPoint = new Location(world, .5, 71, .5);
        if (player.getWorld() != world || player.getLocation().distanceSquared(actorPoint) > .01) {
            require(player.teleport(actorPoint), "Fixture actor reset teleport failed");
        }
        PlayerProfile.find(player).orElseThrow().setResearched(targetItem.getResearch(), true);
        require(targetItem.canUse(player, false), "Actual furnace research/permission required");
        player.getInventory().clear();
        ItemStack marker = new ItemStack(Material.DIAMOND, 13);
        var meta = marker.getItemMeta();
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "typed-marker"), PersistentDataType.INTEGER, 84123);
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "bytes"), PersistentDataType.BYTE_ARRAY, new byte[] {1, 0, -1, 7});
        marker.setItemMeta(meta);
        player.getInventory().setItem(7, marker);
        byte[][] before = snapshot();
        // Core startup can replace the initial menu asynchronously. Seed and invoke
        // only the currently authoritative native menu, not the createBlock handle.
        sourceMenu = StorageCacheUtils.getMenu(source.getLocation());
        require(sourceMenu != null, "Authoritative robot menu not available");
        require(StorageCacheUtils.getSlimefunItem(source.getLocation()) == robot,
                "Authoritative robot identity changed");
        for (int slot = 9; slot <= 14; slot++) sourceMenu.replaceExistingItem(slot, new ItemStack(Material.BARRIER));
        if (!name.equals("all-off") && !name.startsWith("gui-")) sourceMenu.replaceExistingItem(11, new ItemStack(Material.LANTERN));
        if (name.equals("all-six")) for (int slot = 9; slot <= 14; slot++) sourceMenu.replaceExistingItem(slot, new ItemStack(Material.LANTERN));
        if (name.equals("revoke-source") || name.equals("move-away")) sourceMenu.replaceExistingItem(13, new ItemStack(Material.LANTERN));
        sourceAllowed = !name.equals("deny-source");
        targetAllowed = !name.equals("deny-target");
        sourceChecks = targetChecks = events = cancelled = 0;
        active = true;
        boolean sourceOpen = sourceMenu.canOpen(source, player);
        sourceChecks = targetChecks = 0;
        boolean controlEnabled;
        try {
            require(sourceMenu == StorageCacheUtils.getMenu(source.getLocation()),
                    "Robot menu replaced before native interaction");
            if (name.startsWith("gui-")) {
                require(sourceOpen, "GUI fixture must open while access is initially allowed");
                sourceMenu.open(player);
                require(player.getOpenInventory().getTopInventory().getHolder() == sourceMenu, "Native robot GUI did not open");
                if (name.equals("gui-revoke")) sourceAllowed = false;
                // Exercise the real Bukkit/Slimefun inventory-click event path with
                // the connected player's native view, not a detached menu callback.
                Bukkit.getPluginManager().callEvent(new InventoryClickEvent(player.getOpenInventory(),
                        InventoryType.SlotType.CONTAINER, 11, ClickType.LEFT, InventoryAction.PICKUP_ALL));
            } else tick.invoke(robot, source);
            controlEnabled = sourceMenu.getItemInSlot(11).getType() == Material.LANTERN;
        }
        finally {
            for (int slot = 9; slot <= 14; slot++) sourceMenu.replaceExistingItem(slot, new ItemStack(Material.BARRIER));
            active = false;
        }
        byte[][] after = snapshot();
        require(Arrays.deepEquals(before, after), "Robot changed exact player item bytes, typed PDC or quantities");
        boolean menuOpen = player.getOpenInventory().getTopInventory().getHolder() instanceof BlockMenu opened
                && targets.stream().anyMatch(target -> opened == StorageCacheUtils.getMenu(target.getLocation()));
        Map<String, Object> diagnostic = new LinkedHashMap<>();
        diagnostic.put("scenario", name);
        diagnostic.put("events", events);
        diagnostic.put("sourceChecks", sourceChecks);
        diagnostic.put("targetChecks", targetChecks);
        diagnostic.put("cancelled", cancelled);
        diagnostic.put("menuOpen", menuOpen);
        diagnostic.put("viewHolder", String.valueOf(player.getOpenInventory().getTopInventory().getHolder()));
        diagnostic.put("actorLocation", player.getLocation().toString());
        diagnostic.put("worldPlayers", world.getPlayers().stream().map(Player::getName).toList());
        diagnostic.put("sameRobotMenu", sourceMenu == StorageCacheUtils.getMenu(source.getLocation()));
        diagnostic.put("robotId", StorageCacheUtils.getSlimefunItem(source.getLocation()).getId());
        diagnostic.put("eastId", StorageCacheUtils.getSlimefunItem(east.getLocation()).getId());
        Files.writeString(evidence.resolve("observed-" + name + ".json"), gson.toJson(diagnostic));
        boolean corrected = Boolean.getBoolean("robot.corrected");
        switch (name) {
            case "all-off" -> require(events == 0 && !menuOpen, "Disabled directions performed interaction");
            case "allow" -> require(events == 1 && menuOpen, "Allowed robot did not open actual Slimefun furnace menu");
            case "all-six" -> require(events == 6 && menuOpen, "All six enabled directions must keep their native interaction rate");
            case "deny-target" -> require(events == 0 && !menuOpen, "Denied target performed interaction");
            case "cancel-lowest" -> require(events == 1 && !menuOpen && cancelled == 1, "Early protection event veto ignored");
            case "deny-source" -> require(!sourceOpen && events == (corrected ? 0 : 1) && menuOpen != corrected,
                    "Unexpected source-denial witness result");
            case "revoke-source", "move-away" -> require(events == (corrected ? 1 : 2), "Unexpected stale-actor witness result");
            case "gui-allow" -> require(controlEnabled, "Allowed native GUI click did not enable its direction");
            case "gui-revoke" -> require(controlEnabled != corrected, "Unexpected revoked GUI admission result");
            case "core-error" -> require(events == 1 && menuOpen, "Pinned v83 protection-error diagnostic changed");
            default -> throw new AssertionError("Unknown scenario " + name);
        }
        Map<String, Object> receipt = new LinkedHashMap<>();
        receipt.put("scenario", name);
        receipt.put("robotId", robot.getId());
        receipt.put("scope", name.equals("core-error") ? "known-core-error-diagnostic" : "robot-admission");
        receipt.put("corrected", corrected);
        receipt.put("sourceMenuAllowed", sourceOpen);
        receipt.put("sourceChecks", sourceChecks);
        receipt.put("targetChecks", targetChecks);
        receipt.put("events", events);
        receipt.put("cancelled", cancelled);
        receipt.put("actualFurnaceMenuOpened", menuOpen);
        receipt.put("controlEnabled", controlEnabled);
        receipt.put("nativeSlots", before.length);
        receipt.put("before", encoded(before));
        receipt.put("after", encoded(after));
        receipts.add(receipt);
        Files.writeString(evidence.resolve("receipts.json"), gson.toJson(receipts));
        return receipt;
    }

    private byte[][] snapshot() {
        byte[][] result = new byte[player.getInventory().getSize()][];
        for (int slot = 0; slot < result.length; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            result[slot] = item == null || item.getType().isAir() ? new byte[0] : item.serializeAsBytes();
        }
        return result;
    }
    private static List<String> encoded(byte[][] items) {
        return Arrays.stream(items).map(Base64.getEncoder()::encodeToString).toList();
    }
    private static boolean same(Location location, Block block) {
        return location.getWorld() == block.getWorld() && location.getBlockX() == block.getX()
                && location.getBlockY() == block.getY() && location.getBlockZ() == block.getZ();
    }
    private static void require(boolean condition, String detail) { if (!condition) throw new AssertionError(detail); }
    private void fail(Throwable failure) {
        failed = true;
        getLogger().severe("RIGHT_CLICK_ROBOT_NATIVE_FAIL: " + failure);
        failure.printStackTrace();
        try { Files.writeString(evidence.resolve("FAIL.txt"), failure.toString()); } catch (Exception ignored) { }
        Bukkit.getScheduler().runTaskLater(this, Bukkit::shutdown, 5L);
    }
}
