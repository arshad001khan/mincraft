package com.pvpcore;

import com.pvpcore.command.PvPCoreCommand;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.listener.PlayerLifecycleListener;
import com.pvpcore.player.PlayerManager;
import org.bukkit.plugin.java.JavaPlugin;

/** Entry point for PvPCore. Stage 3: core foundation only. */
public final class PvPCorePlugin extends JavaPlugin {
    private ConfigurationManager configuration;
    private DatabaseManager database;
    private PlayerManager players;

    @Override
    public void onEnable() {
        try {
            this.configuration = new ConfigurationManager(this);
            var settings = configuration.settings();

            this.database = new DatabaseManager(getLogger(), getDataFolder().toPath(),
                    settings.databaseFile(), settings.databasePoolSize(), settings.databaseQueueSize());
            database.start();

            this.players = new PlayerManager(this, database);
            getServer().getPluginManager().registerEvents(new PlayerLifecycleListener(players), this);

            var command = new PvPCoreCommand(this, configuration, database, players);
            var pluginCommand = getCommand("pvpcore");
            if (pluginCommand == null) {
                throw new IllegalStateException("plugin.yml is missing the pvpcore command");
            }
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);

            getLogger().info("PvPCore " + getPluginMeta().getVersion() + " enabled");
        } catch (Exception e) {
            getLogger().severe("Disabling PvPCore due to startup failure: " + e.getMessage());
            onDisable();
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (database != null) {
            database.shutdown();
        }
        getLogger().info("PvPCore disabled");
    }

    public ConfigurationManager configuration() {
        return configuration;
    }

    public DatabaseManager database() {
        return database;
    }

    public PlayerManager players() {
        return players;
    }
}
