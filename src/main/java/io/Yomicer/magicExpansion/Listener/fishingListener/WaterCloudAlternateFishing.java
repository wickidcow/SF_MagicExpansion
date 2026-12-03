package io.Yomicer.magicExpansion.Listener.fishingListener;

import io.Yomicer.magicExpansion.utils.WaterCloudRodProficiency;
import io.Yomicer.magicExpansion.utils.fishing.WaterCloudHookMath;
import io.Yomicer.magicExpansion.utils.fishing.WaterCloudHookMath.Stage;
import io.Yomicer.magicExpansion.utils.fishing.WaterCloudHookSessions;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.DoubleSupplier;
import java.util.function.LongSupplier;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Opt-in Water Cloud cast, bite, aim and reel adapter. Player state and inventory
 * belong to the player scheduler; hook/block reads belong to the hook scheduler.
 * Only immutable coordinates cross that boundary. No experience bar, saved rod
 * identity, global repeating task or persistent player state is borrowed.
 */
public final class WaterCloudAlternateFishing implements Listener {
    public static final String ENABLED_PATH = "Fish.WaterCloud.alternate-enabled";
    private static final long SNAPSHOT_MAX_AGE_MILLIS = 2000L;
    private static final long REEL_HANDOFF_LIMIT_MILLIS = 1000L;

    private final JavaPlugin plugin;
    private final FishingCompatibility compatibility;
    private final PlayerFishingWaterCloudListener catches;
    private final DoubleSupplier random;
    private final LongSupplier clock;
    private final WaterCloudHookSessions identities = new WaterCloudHookSessions();
    private final Map<UUID, Cast> casts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> retiredHooks = new ConcurrentHashMap<>();
    private volatile boolean enabled;
    private volatile boolean closed;
    private final AtomicLong settingsGeneration = new AtomicLong();

    private record HookSnapshot(UUID world, double x, double y, double z,
                                boolean water, long sampledAt) {}

    private static final class Cast {
        final WaterCloudHookSessions.Handle identity;
        final Player player;
        final FishHook hook;
        final ItemStack rod;
        final int slot;
        final int level;
        final long settingsGeneration;
        final AtomicBoolean ended = new AtomicBoolean();
        volatile HookSnapshot snapshot;
        volatile ScheduledTask playerTask;
        volatile ScheduledTask hookTask;
        // These fields are read and written only on the owning player's thread.
        Stage stage = Stage.WAITING;
        int stateTicks;
        double charge;
        long fullBiteAt;
        long reelRequestedAt;
        boolean reelRequested;
        boolean notifyingReel;

        Cast(WaterCloudHookSessions.Handle identity, Player player, FishHook hook,
             ItemStack rod, int slot, long settingsGeneration) {
            this.identity = identity;
            this.player = player;
            this.hook = hook;
            this.rod = rod.clone();
            this.slot = slot;
            this.level = WaterCloudRodProficiency.getLevel(rod);
            this.settingsGeneration = settingsGeneration;
        }
    }

    public WaterCloudAlternateFishing(JavaPlugin plugin, FishingCompatibility compatibility,
                                     PlayerFishingWaterCloudListener catches) {
        this(plugin, compatibility, catches,
                () -> ThreadLocalRandom.current().nextDouble(), System::currentTimeMillis);
    }

    WaterCloudAlternateFishing(JavaPlugin plugin, FishingCompatibility compatibility,
                               PlayerFishingWaterCloudListener catches,
                               DoubleSupplier random, LongSupplier clock) {
        this.plugin = Objects.requireNonNull(plugin);
        this.compatibility = Objects.requireNonNull(compatibility);
        this.catches = Objects.requireNonNull(catches);
        this.random = Objects.requireNonNull(random);
        this.clock = Objects.requireNonNull(clock);
        enabled = plugin.getConfig().getBoolean(ENABLED_PATH, false);
    }

    /** Runs before the classic router; false leaves that event's ownership intact. */
    public boolean onFish(PlayerFishEvent event) {
        Cast cast = casts.get(event.getPlayer().getUniqueId());
        if (closed || !enabled || !compatibility.handlesCatches() || event.isCancelled()) {
            if (cast != null) end(cast, true);
            return false;
        }
        if (event.getState() == PlayerFishEvent.State.FISHING) {
            return start(event);
        }
        if (retiredHooks.containsKey(event.getHook().getUniqueId())) {
            // Includes synchronous spawn-listener reentry after a successful
            // claim. Do not let the classic handler pay this same hook again.
            event.setCancelled(true);
            event.setExpToDrop(0);
            return true;
        }
        if (cast == null || !cast.identity.hookId().equals(event.getHook().getUniqueId())) {
            return false;
        }
        if (Bukkit.isOwnedByCurrentRegion(cast.player) && cast.notifyingReel) {
            // The automatic reel still goes through normal cancellation/protection
            // listeners. It must not recursively claim or pay this cast.
            return false;
        }
        switch (event.getState()) {
            case BITE, FAILED_ATTEMPT -> {
                event.setCancelled(true);
                return true;
            }
            case REEL_IN, CAUGHT_FISH -> {
                // Keep the native hook until its owner validates the reel. Cancelling
                // also prevents a vanilla reward/XP racing the custom payout.
                event.setCancelled(true);
                event.setExpToDrop(0);
                if (Bukkit.isOwnedByCurrentRegion(cast.player)) requestReel(cast);
                else schedulePlayer(cast, () -> requestReel(cast));
                return true;
            }
            case IN_GROUND, CAUGHT_ENTITY -> {
                // Existing entity/ground retrieval remains vanilla and pays no fish.
                end(cast, false);
                return false;
            }
            default -> {
                return false;
            }
        }
    }

    private boolean start(PlayerFishEvent event) {
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || !Bukkit.isOwnedByCurrentRegion(player)
                || !catches.hasSupportedBait(player)) {
            return false;
        }
        Cast previous = casts.get(player.getUniqueId());
        if (previous != null) end(previous, true);
        long now = clock.getAsLong();
        retiredHooks.entrySet().removeIf(entry -> now >= entry.getValue()
                && now - entry.getValue() >= WaterCloudHookMath.SESSION_LIMIT_SECONDS * 1000L);
        FishHook hook = event.getHook();
        var started = identities.start(player.getUniqueId(), hook.getUniqueId(), clock.getAsLong());
        Cast cast = new Cast(started.active(), player, hook,
                player.getInventory().getItemInMainHand(), player.getInventory().getHeldItemSlot(), settingsGeneration.get());
        casts.put(player.getUniqueId(), cast);
        try {
            cast.hookTask = hook.getScheduler().runAtFixedRate(plugin,
                    task -> sampleHook(cast), () -> end(cast, false), 1L, 1L);
            cast.playerTask = player.getScheduler().runAtFixedRate(plugin,
                    task -> tickPlayer(cast), () -> end(cast, true), 1L, 1L);
            if (cast.hookTask == null || cast.playerTask == null || cast.ended.get()) end(cast, true);
        } catch (RuntimeException failure) {
            end(cast, true);
            throw failure;
        }
        return true;
    }

    private boolean current(Cast cast) {
        return !closed && !cast.ended.get()
                && casts.get(cast.identity.playerId()) == cast && identities.isCurrent(cast.identity);
    }

    private void sampleHook(Cast cast) {
        requireOwner(cast.hook);
        if (!current(cast) || !cast.hook.isValid() || cast.hook.isDead()) {
            end(cast, false);
            return;
        }
        Location point = cast.hook.getLocation();
        cast.snapshot = new HookSnapshot(point.getWorld().getUID(), point.getX(), point.getY(),
                point.getZ(), inWater(point), clock.getAsLong());
    }

    private void tickPlayer(Cast cast) {
        requireOwner(cast.player);
        if (!current(cast) || !playerAdmitted(cast)) {
            end(cast, true);
            return;
        }
        long now = clock.getAsLong();
        if (identities.expire(cast.identity, now)) {
            end(cast, true);
            return;
        }
        HookSnapshot hook = cast.snapshot;
        if (hook == null) return;
        if (now < hook.sampledAt() || now - hook.sampledAt() > SNAPSHOT_MAX_AGE_MILLIS
                || !cast.player.getWorld().getUID().equals(hook.world())) {
            end(cast, true);
            return;
        }
        if (cast.reelRequested) {
            completeReel(cast, now);
            return;
        }
        if (!hook.water()) {
            if (cast.stage != Stage.WAITING) escaped(cast);
            return;
        }
        Location eye = cast.player.getEyeLocation();
        double dx = hook.x() - eye.getX();
        double dz = hook.z() - eye.getZ();
        Location feet = cast.player.getLocation();
        double distance = Math.sqrt(Math.pow(hook.x() - feet.getX(), 2)
                + Math.pow(hook.y() - feet.getY(), 2) + Math.pow(hook.z() - feet.getZ(), 2));
        cast.stateTicks++;
        if (cast.stage == Stage.FULL_BITE) {
            if (now < cast.fullBiteAt || WaterCloudHookMath.fullBiteExpired(now - cast.fullBiteAt, distance)) {
                escaped(cast);
                return;
            }
            double aim = WaterCloudHookMath.aimErrorDegrees(dx, dz, eye.getYaw());
            cast.charge = WaterCloudHookMath.nextCharge(cast.charge, aim, cast.level);
            if (cast.stateTicks % 4 == 0) {
                String direction = Math.abs(aim) <= WaterCloudHookMath.AIM_THRESHOLD_DEGREES
                        ? "steady" : aim < 0 ? "look left" : "look right";
                cast.player.sendActionBar("§bWater Cloud §f" + (int) cast.charge + "% §7— " + direction);
            }
            if (cast.charge >= WaterCloudHookMath.MAX_CHARGE) requestReel(cast);
        } else if (cast.stateTicks % 20 == 0) {
            var next = WaterCloudHookMath.advance(cast.stage, cast.stateTicks / 20, cast.level, random.getAsDouble());
            if (next.escaped()) escaped(cast);
            else if (next.stage() != cast.stage) {
                cast.stage = next.stage();
                cast.stateTicks = 0;
                cast.fullBiteAt = now;
                cast.player.playSound(feet, Sound.ENTITY_FISHING_BOBBER_SPLASH, 0.6f, 1.0f);
                cast.player.sendActionBar(cast.stage == Stage.FULL_BITE
                        ? "§bWater Cloud: aim at the bobber to charge." : "§eWater Cloud: a light bite...");
            } else if (cast.stateTicks % 60 == 0) {
                cast.player.sendActionBar("§7Water Cloud: waiting for a bite...");
            }
        }
    }

    private void escaped(Cast cast) {
        cast.stage = Stage.WAITING;
        cast.stateTicks = 0;
        cast.charge = 0;
        cast.player.sendActionBar("§7The fish escaped. Your bait is still yours.");
    }

    private void requestReel(Cast cast) {
        requireOwner(cast.player);
        if (!current(cast) || cast.reelRequested) return;
        cast.reelRequested = true;
        cast.reelRequestedAt = clock.getAsLong();
    }

    private void completeReel(Cast cast, long now) {
        // An entity handoff can briefly separate otherwise nearby owners. Retry
        // while ownership settles; never access or pay against a foreign hook.
        if (!Bukkit.isOwnedByCurrentRegion(cast.hook)) {
            if (now < cast.reelRequestedAt || now - cast.reelRequestedAt >= REEL_HANDOFF_LIMIT_MILLIS) {
                cast.player.sendActionBar("§7The cast moved before it could finish. No bait was spent.");
                end(cast, true);
            }
            return;
        }
        if (!liveHookAdmitted(cast)) {
            end(cast, true);
            return;
        }
        // The original manual event was cancelled only to retain its hook
        // during the owner handoff. It cannot also prove protection permission:
        // a later HIGHEST listener may have vetoed it. Both manual and automatic
        // requests therefore require a fresh, fully dispatched uncancelled reel.
        PlayerFishEvent admission = new PlayerFishEvent(cast.player, null, cast.hook,
                EquipmentSlot.HAND, PlayerFishEvent.State.REEL_IN);
        cast.notifyingReel = true;
        try {
            Bukkit.getPluginManager().callEvent(admission);
        } finally {
            cast.notifyingReel = false;
        }
        if (admission.isCancelled() || !current(cast) || !playerAdmitted(cast)
                || !liveHookAdmitted(cast)) {
            end(cast, true);
            return;
        }
        double roll = random.getAsDouble();
        boolean won = Double.isFinite(roll) && roll >= 0 && roll < WaterCloudHookMath.reelCatchChance(cast.stage, cast.charge);
        if (!won || !identities.claimForReel(cast.identity, now)) {
            end(cast, true);
            return;
        }
        Location payoutPoint = cast.hook.getLocation().clone();
        // Retire before any item-spawn callbacks: recursive reels cannot charge
        // or pay a second time, and a newly started cast stays independently owned.
        end(cast, false);
        try {
            boolean paid = catches.payAlternateCatch(cast.player, payoutPoint,
                    cast.charge >= WaterCloudHookMath.MAX_CHARGE,
                    () -> casts.get(cast.identity.playerId()) == null && playerAdmitted(cast)
                            && !admission.isCancelled()
                            && liveHookAdmitted(cast)
                            && cast.hook.getLocation().distanceSquared(payoutPoint) < 0.01,
                    random);
            if (!paid && Bukkit.isOwnedByCurrentRegion(cast.player)) {
                cast.player.sendActionBar("§7No catch was paid. Your bait was retained.");
            }
        } finally {
            removeHook(cast);
        }
    }

    private boolean playerAdmitted(Cast cast) {
        return Bukkit.isOwnedByCurrentRegion(cast.player)
                && !closed && enabled && compatibility.handlesCatches()
                && cast.settingsGeneration == settingsGeneration.get()
                && cast.player.isOnline() && !cast.player.isDead()
                && cast.player.getInventory().getHeldItemSlot() == cast.slot
                && cast.rod.equals(cast.player.getInventory().getItemInMainHand());
    }

    private boolean liveHookAdmitted(Cast cast) {
        if (!Bukkit.isOwnedByCurrentRegion(cast.player) || !Bukkit.isOwnedByCurrentRegion(cast.hook)
                || !cast.hook.isValid() || cast.hook.isDead()) return false;
        Location point = cast.hook.getLocation();
        return point.getWorld().equals(cast.player.getWorld()) && inWater(point)
                && point.distanceSquared(cast.player.getLocation())
                        <= WaterCloudHookMath.MAX_HOOK_DISTANCE_BLOCKS * WaterCloudHookMath.MAX_HOOK_DISTANCE_BLOCKS;
    }

    private static boolean inWater(Location point) {
        Location lower = point.clone().subtract(0, 0.1, 0);
        return Bukkit.isOwnedByCurrentRegion(point) && Bukkit.isOwnedByCurrentRegion(lower)
                && (point.getBlock().getType() == Material.WATER || lower.getBlock().getType() == Material.WATER);
    }

    private static void requireOwner(org.bukkit.entity.Entity entity) {
        if (!Bukkit.isOwnedByCurrentRegion(entity)) throw new IllegalStateException("Water Cloud entity accessed outside its owner");
    }

    private void schedulePlayer(Cast cast, Runnable action) {
        if (plugin.isEnabled()) {
            cast.player.getScheduler().run(plugin, task -> {
                if (current(cast)) action.run();
            }, () -> end(cast, true));
        }
    }

    private void end(Cast cast, boolean removeHook) {
        cast.ended.set(true);
        retiredHooks.putIfAbsent(cast.identity.hookId(), clock.getAsLong());
        casts.remove(cast.identity.playerId(), cast);
        identities.cancel(cast.identity);
        if (cast.playerTask != null) cast.playerTask.cancel();
        if (cast.hookTask != null) cast.hookTask.cancel();
        if (removeHook) removeHook(cast);
    }

    private void removeHook(Cast cast) {
        if (Bukkit.isOwnedByCurrentRegion(cast.hook)) {
            if (cast.hook.isValid()) cast.hook.remove();
        } else if (plugin.isEnabled()) {
            cast.hook.getScheduler().run(plugin, task -> {
                requireOwner(cast.hook);
                if (cast.hook.isValid()) cast.hook.remove();
            }, null);
        }
        // During a foreign-region plugin disable, Bukkit forbids scheduling new
        // work. No hook timer/physics or XP was modified: that hook remains vanilla.
    }

    private void cancelPlayer(Player player) {
        Cast cast = casts.get(player.getUniqueId());
        if (cast != null) end(cast, true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) { cancelPlayer(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) { cancelPlayer(event.getEntity()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeldSlot(PlayerItemHeldEvent event) { cancelPlayer(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) { cancelPlayer(event.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) { cancelPlayer(event.getPlayer()); }

    public void reload() {
        settingsGeneration.incrementAndGet();
        enabled = plugin.getConfig().getBoolean(ENABLED_PATH, false);
        for (Cast cast : List.copyOf(casts.values())) end(cast, true);
    }

    public void setEnabled(boolean value) {
        plugin.getConfig().set(ENABLED_PATH, value);
        plugin.saveConfig();
        reload();
    }

    public String getStatus() {
        return "Alternate Water Cloud: " + (enabled ? "ON" : "OFF")
                + (enabled && !compatibility.handlesCatches() ? " (paused by fishing compatibility)" : "")
                + "; active casts: " + casts.size() + ".";
    }

    public void shutdown() {
        closed = true;
        for (Cast cast : List.copyOf(casts.values())) end(cast, true);
        identities.shutdown();
        retiredHooks.clear();
    }
}
