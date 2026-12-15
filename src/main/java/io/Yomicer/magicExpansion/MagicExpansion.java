package io.Yomicer.magicExpansion;

import io.Yomicer.magicExpansion.Listener.AccelerationUseListener;
import io.Yomicer.magicExpansion.utils.NetworkStorage;
import io.Yomicer.magicExpansion.Listener.GuideVirtualGroupClickListener;
import io.Yomicer.magicExpansion.Listener.RecipePreLoader;
import io.Yomicer.magicExpansion.Listener.SlimefunRegistryFinalized;
import io.Yomicer.magicExpansion.Listener.SlimefunRegistryGiftBox;
import io.Yomicer.magicExpansion.Listener.SlimefunRegistryListener;
import io.Yomicer.magicExpansion.Listener.bossListener.BasicBossAttackListener;
import io.Yomicer.magicExpansion.Listener.bossListener.BasicBossDropListener;
import io.Yomicer.magicExpansion.Listener.fishingListener.GuidePoolButtonListener;
import io.Yomicer.magicExpansion.Listener.fishingListener.FishingCompatibility;
import io.Yomicer.magicExpansion.Listener.fishingListener.PlayerFishingListener;
import io.Yomicer.magicExpansion.Listener.fishingListener.PlayerFishingWaterCloudListener;
import io.Yomicer.magicExpansion.Listener.fishingListener.WaterCloudClassicHookSpeed;
import io.Yomicer.magicExpansion.Listener.fishingListener.WaterCloudAlternateFishing;
import io.Yomicer.magicExpansion.Listener.magicItemEffectManager.ArrowHitLocationListener;
import io.Yomicer.magicExpansion.Listener.magicItemEffectManager.ItemEffectAttackListener;
import io.Yomicer.magicExpansion.Listener.magicItemEffectManager.ItemEffectKillListener;
import io.Yomicer.magicExpansion.Listener.miscListener.ItemFrameListener;
import io.Yomicer.magicExpansion.Listener.worldListener.Events;
import io.Yomicer.magicExpansion.items.misc.CargoFragmentDistributor;
import io.Yomicer.magicExpansion.items.misc.PageChestListener;
import io.Yomicer.magicExpansion.items.misc.DrawMachine;
import io.Yomicer.magicExpansion.items.misc.magicAlter.PluginInitializer;
import io.Yomicer.magicExpansion.specialActions.Command.*;
import io.Yomicer.magicExpansion.utils.Language;
import io.Yomicer.magicExpansion.utils.energy.PowerCardConfigurationManager;
import io.Yomicer.magicExpansion.utils.aiManager.AIManager;
import io.Yomicer.magicExpansion.utils.shop.BlackMarketManager;
import io.Yomicer.magicExpansion.utils.shop.ShopCommand;
import io.Yomicer.magicExpansion.utils.shop.ShopGUI;
import io.Yomicer.magicExpansion.utils.shop.ShopManager;
import io.github.thebusybiscuit.slimefun4.api.SlimefunAddon;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

import static io.Yomicer.magicExpansion.items.misc.PortableCargoTransporter.onPluginDisable;

public class MagicExpansion extends JavaPlugin implements SlimefunAddon {

    public static boolean testmod = false;
    public static boolean clearConfig = false;

    public static boolean testmode() {
        return testmod;
    }

    private static MagicExpansion instance;
    private PluginInitializer pluginInitializer;
    private AIManager aiManager;
    private FishingCompatibility fishingCompatibility;
    private WaterCloudAlternateFishing alternateFishing;

    @Override
    public void onEnable() {
        // Plugin startup logic
        instance = this;
        saveDefaultConfig();
        NetworkStorage.startQuantumHolds(this);
        ensureDefaultMarketCatalog();
        getLogger().info("§bLoading MagicExpansion...");
        getLogger().info("✦ ✨ Loading MagicExpansion... ✦ | Original MagicExpansion by Yomicer | Maintained by wickidcow");
        getLogger().info("Report issues: " + getBugTrackerURL());

        getLogger().info("Bundled English compatibility helpers are active; GuizhanLibPlugin is not required.");

        ConfigLoader.load(this);
        Language.loadConfig(ConfigLoader.LANGUAGE);
        getLogger().info("§bEnglish language data loaded.");

        // Magic altar
        pluginInitializer = new PluginInitializer(this);
        pluginInitializer.initialize();
        getLogger().info("Magic Altar enabled.");

        // Register items
        MagicExpansionItemSetup.setup(this);
        ensureMainGuideCategoryRegistered();
        configureMainGuideCategory();
        MagicExpansionRecipeMachineSetup.setup(this);
        MagicExpansionPowerMachineSetup.setup(this);
        MagicExpansionQuickMachineSetup.setup(this);
        MagicExpansionFoodSetup.setup(this);
        getLogger().info("§bItems registered.");

        getLogger().info("§bLoading AI chat support...");
        aiManager = new AIManager(this);
        aiManager.onEnable();
        getLogger().info("Optional AI chat module initialized; it remains disabled until configured.");

        // Register commands
        this.getCommand("magicexpansion").setExecutor(new MagicExpansionCommand());
        this.getCommand("mxw").setExecutor(new WorldCommand(this));
        this.getCommand("mxf").setExecutor(new FishingGuideCommand());
        this.getCommand("mxf").setTabCompleter(new FishingGuideCommand());
        this.getCommand("mxai").setExecutor(new AIChat(aiManager));
        this.getCommand("magicfish").setExecutor(new MagicFishCommand());

        ShopCommand shopCommand = new ShopCommand();
        this.getCommand("magicshop").setExecutor(shopCommand);

        File mapsDir = new File(getDataFolder(), "maps");
        if (!mapsDir.exists()) {
            mapsDir.mkdirs();
        }

        getLogger().info("§bCommands registered.");

        // Register listeners
        getServer().getPluginManager().registerEvents(new SlimefunRegistryFinalized(), this);
        getServer().getPluginManager().registerEvents(new SlimefunRegistryListener(), this);
        getServer().getPluginManager().registerEvents(new RecipePreLoader(), this);
        getServer().getPluginManager().registerEvents(new SlimefunRegistryGiftBox(), this);
        getServer().getPluginManager().registerEvents(new ItemEffectAttackListener(), this);
        getServer().getPluginManager().registerEvents(new ItemEffectKillListener(), this);
        getServer().getPluginManager().registerEvents(new ArrowHitLocationListener(), this);
        getServer().getPluginManager().registerEvents(new BasicBossAttackListener(), this);
        getServer().getPluginManager().registerEvents(new BasicBossDropListener(), this);
        PlayerFishingWaterCloudListener waterCloud = new PlayerFishingWaterCloudListener();
        fishingCompatibility = new FishingCompatibility(this,
                new PlayerFishingListener()::onFish, waterCloud::onFish);
        fishingCompatibility.setCastHandler(new WaterCloudClassicHookSpeed(this)::onCast);
        alternateFishing = new WaterCloudAlternateFishing(this, fishingCompatibility, waterCloud);
        fishingCompatibility.setAlternateHandler(alternateFishing::onFish);
        getServer().getPluginManager().registerEvents(alternateFishing, this);
        getServer().getPluginManager().registerEvents(fishingCompatibility, this);
        getServer().getPluginManager().registerEvents(new GuidePoolButtonListener(), this);
        getServer().getPluginManager().registerEvents(new GuideVirtualGroupClickListener(), this);
        getServer().getPluginManager().registerEvents(new AccelerationUseListener(), this);
        getServer().getPluginManager().registerEvents(new Events(), this);
        getServer().getPluginManager().registerEvents(new ItemFrameListener(), this);
        getServer().getPluginManager().registerEvents(new PageChestListener(), this);
        getServer().getPluginManager().registerEvents(aiManager, this);

        ShopManager.load();
        getServer().getPluginManager().registerEvents(new ShopGUI(), this);
        BlackMarketManager.init();

        getLogger().info("Portable Shop loaded.");
        getLogger().info("§bListeners registered.");
        getLogger().info("§bMagicExpansion enabled successfully.");
    }

    /**
     * Copies the bundled market catalog only when a server does not already have one.
     * This exposes the default catalog for editing but deliberately does not populate
     * shops or touch portable-shop purchase counters during startup.
     */
    private void ensureDefaultMarketCatalog() {
        Path catalog = getDataFolder().toPath().resolve("market_catalog.yml");
        try {
            if (Files.notExists(catalog, LinkOption.NOFOLLOW_LINKS)) {
                saveResource("market_catalog.yml", false);
                getLogger().info("Created default market_catalog.yml from the bundled catalog.");
            } else if (!Files.isRegularFile(catalog, LinkOption.NOFOLLOW_LINKS)) {
                getLogger().warning("market_catalog.yml exists but is not a regular file; leaving it unchanged.");
            }
        } catch (RuntimeException failure) {
            getLogger().warning("Could not create the default market catalog: " + failure.getMessage());
        }
    }

    /**
     * Ensures the root category exists independently of item registration order.
     * This keeps standalone guide replacements such as JEG from missing Magic Expansion.
     */
    private void ensureMainGuideCategoryRegistered() {
        if (!MagicExpansionItemSetup.magicexpansion.isRegistered()) {
            MagicExpansionItemSetup.magicexpansion.register(this);
            getLogger().info("Registered Magic Expansion root guide category explicitly.");
        }
    }

    /**
     * Keeps MagicExpansion in the normal addon section of the guide instead of
     * forcing it ahead of Slimefun's regular categories, while preserving the
     * existing category key, icon, subgroups, items and saved data.
     */
    private void configureMainGuideCategory() {
        MagicExpansionItemSetup.magicexpansion.setTier(3);

        try {
            Field displayItemField = ItemGroup.class.getDeclaredField("item");
            displayItemField.setAccessible(true);

            ItemStack displayItem =
                    (ItemStack) displayItemField.get(MagicExpansionItemSetup.magicexpansion);
            ItemMeta meta = displayItem.getItemMeta();

            if (meta == null) {
                getLogger().warning("Could not rename the Magic guide category because its icon has no item metadata.");
                return;
            }

            meta.setDisplayName("Magic Expansion");
            displayItem.setItemMeta(meta);
            getLogger().info("Magic Expansion guide category configured at normal addon priority.");
        } catch (ReflectiveOperationException | SecurityException exception) {
            getLogger().warning(
                    "Could not rename the Magic guide category: " + exception.getMessage()
            );
        }
    }

    @Override
    public void onDisable() {
        NetworkStorage.stopQuantumHolds();
        if (alternateFishing != null) alternateFishing.shutdown();
        io.Yomicer.magicExpansion.items.misc.weapon.StarShardsSword.shutdown();
        if (pluginInitializer != null) {
            pluginInitializer.getAltarManager().cancelAllTasks();
        }

        getLogger().info("Magic Altar disabled.");

        DrawMachine.cleanupAllHolograms();
        getLogger().info("Cleaned up lottery-machine holograms.");

        if (CargoFragmentDistributor.globalTickTask != null) {
            CargoFragmentDistributor.globalTickTask.cancel();
            CargoFragmentDistributor.globalTickTask = null;
        }

        CargoFragmentDistributor.machineStates.clear();
        getLogger().info("Stopped all cargo transporter tasks.");

        onPluginDisable();
        ShopManager.saveAll();
        BlackMarketManager.shutdown();
        PowerCardConfigurationManager.shutdown();

        if (aiManager != null) {
            aiManager.shutdown();
        }

        getLogger().info("§bMagicExpansion disabled successfully.");
    }

    public PluginInitializer getPluginInitializer() {
        return pluginInitializer;
    }

    public FishingCompatibility getFishingCompatibility() {
        return fishingCompatibility;
    }

    public WaterCloudAlternateFishing getAlternateFishing() {
        return alternateFishing;
    }

    @Override
    public JavaPlugin getJavaPlugin() {
        return this;
    }

    @Override
    public String getBugTrackerURL() {
        return "https://github.com/wickidcow/SF_MagicExpansion/issues";
    }

    public static MagicExpansion getInstance() {
        return instance;
    }
}
