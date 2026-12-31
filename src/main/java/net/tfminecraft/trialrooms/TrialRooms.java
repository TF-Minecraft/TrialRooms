package net.tfminecraft.trialrooms;

import java.io.File;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.WorldCreator;
import org.bukkit.plugin.java.JavaPlugin;

import net.tfminecraft.trialrooms.dungeon.DungeonModule;
import net.tfminecraft.trialrooms.dungeon.run.Adapters;
import net.tfminecraft.trialrooms.environment.entrance.ui.EntranceEditor;
import net.tfminecraft.trialrooms.environment.spawner.LabelCleanup;
import net.tfminecraft.trialrooms.environment.spawner.ui.ActiveSpawnerEditor;
import net.tfminecraft.trialrooms.loader.ConfigLoader;
import net.tfminecraft.trialrooms.loader.SpawnerLoader;
import net.tfminecraft.trialrooms.loader.TableLoader;
import net.tfminecraft.trialrooms.manager.ChestManager;
import net.tfminecraft.trialrooms.manager.CommandManager;
import net.tfminecraft.trialrooms.manager.ConversionDeathGuard;
import net.tfminecraft.trialrooms.manager.EntranceManager;
import net.tfminecraft.trialrooms.manager.PlayerManager;
import net.tfminecraft.trialrooms.manager.SpawnerManager;
import net.tfminecraft.trialrooms.persist.Database;

public class TrialRooms extends JavaPlugin{
    private static TrialRooms instance;
    private SpawnerManager spawnerManager;
    private DungeonModule dungeons;
    private boolean persistenceReady;
    private final ConfigLoader configLoader = new ConfigLoader();
    private final SpawnerLoader spawnerLoader = new SpawnerLoader();
    private final TableLoader tableLoader = new TableLoader();

    @Override
    public void onEnable() {
        instance = this;
        persistenceReady = false;
        Texts.load(this);
        createConfigs();
        loadConfigs();
        spawnerManager = new SpawnerManager(this);
        getCommand("tr").setExecutor(new CommandManager());
        getCommand("tr").setTabCompleter(new CommandManager());
        Database.init(this);

        // Register events
        getServer().getPluginManager().registerEvents(spawnerManager, this);
        getServer().getPluginManager().registerEvents(new ActiveSpawnerEditor(), this);
        Bukkit.getPluginManager().registerEvents(new EntranceEditor(), this);
        Bukkit.getPluginManager().registerEvents(ChestManager.get(), this);
        Bukkit.getPluginManager().registerEvents(EntranceManager.get(), this);
        Bukkit.getPluginManager().registerEvents(new ConversionDeathGuard(), this);
        Bukkit.getPluginManager().registerEvents(new PlayerManager(TrialRooms.getInstance()), this);
        // Removes label displays left behind by older versions when their chunk loads.
        Bukkit.getPluginManager().registerEvents(new LabelCleanup(), this);
        

        // Load DTOs
        EntranceManager.get().loadAllFromDisk();   // <-- load entrances
        List<Database.SpawnerRecord> spawners = Database.loadSpawners();
        List<Database.ChestRecord>   chests    = Database.loadChests();
        spawnerManager.hydrateFrom(spawners);
        ChestManager.get().hydrateFrom(chests);
        // Chunks already loaded before the listener existed (spawn chunks, /reload).
        LabelCleanup.sweepLoadedChunks();
        persistenceReady = true;
        spawnerManager.start();
        dungeons = new DungeonModule(this, WorldCreator::createWorld);
        dungeons.enable();
        dungeons.startRuns(new Adapters.RpcCharacters(), new Adapters.TLibsKeys(), new Adapters.MythicMobsAdapter(),
                new Adapters.BukkitFx());
        dungeons.startAllyFilter(net.tfminecraft.trialrooms.dungeon.allies.AllyFilter::mechanicCache);
        getLogger().info("TrialRooms Plugin Enabled!");
        }

    @Override
    public void onDisable() {
        if (dungeons != null) {
            dungeons.disable();
        }
        if (spawnerManager == null) return;
        // Incomplete hydration must never prune records that were not loaded.
        if (persistenceReady) {
            Database.saveSpawners(spawnerManager.allActiveSpawners());
            Database.saveChests(ChestManager.allChests());
            EntranceManager.get().saveAllNow();
        }

        spawnerManager.removeAllHolograms();
        ChestManager.get().removeAllHolograms();
        EntranceManager.get().removeAllHolograms();
        getLogger().info("TrialRooms Plugin Disabled!");
    }


    public static TrialRooms getInstance() {
        return instance;
    }

    public SpawnerManager getSpawnerManager() {
        return spawnerManager;
    }

    public DungeonModule getDungeons() {
        return dungeons;
    }

    public void createConfigs() {
		String[] files = {
				"config.yml",
                "spawners.yml",
                "loot-tables.yml"
				};
		for(String s : files) {
			File newConfigFile = new File(getDataFolder(), s);
	        if (!newConfigFile.exists()) {
	        	newConfigFile.getParentFile().mkdirs();
	            saveResource(s, false);
	        }
		}
	}

    public void loadConfigs() {
		configLoader.loadConfig(new File(getDataFolder(), "config.yml"));
        spawnerLoader.load(new File(getDataFolder(), "spawners.yml"));
        tableLoader.load(new File(getDataFolder(), "loot-tables.yml"));
	}
}
