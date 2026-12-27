package com.pvpcore;

import com.pvpcore.arena.ArenaManager;
import com.pvpcore.command.PvPAdminCommand;
import com.pvpcore.command.PvPCoreCommand;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.database.Repository;
import com.pvpcore.integration.IntegrationAdapter;
import com.pvpcore.kit.KitManager;
import com.pvpcore.leaderboard.LeaderboardManager;
import com.pvpcore.listener.MatchListener;
import com.pvpcore.listener.PlayerLifecycleListener;
import com.pvpcore.match.MatchManager;
import com.pvpcore.matchmaking.MatchmakingManager;
import com.pvpcore.party.PartyManager;
import com.pvpcore.player.PlayerManager;
import com.pvpcore.practice.TrainingManager;
import com.pvpcore.ranking.RankingManager;
import com.pvpcore.stats.StatisticsManager;
import org.bukkit.plugin.java.JavaPlugin;

/** Entry point for PvPCore on Paper 1.21.11. */
public final class PvPCorePlugin extends JavaPlugin {
    private ConfigurationManager configuration;
    private DatabaseManager database;
    private Repository repository;
    private PlayerManager players;
    private ArenaManager arenas;
    private KitManager kits;
    private IntegrationAdapter integration;
    private RankingManager ranking;
    private StatisticsManager statistics;
    private LeaderboardManager leaderboards;
    private PartyManager parties;
    private MatchManager matches;
    private MatchmakingManager matchmaking;
    private TrainingManager training;

    @Override
    public void onEnable() {
        try {
            this.configuration = new ConfigurationManager(this);
            var settings = configuration.settings();

            this.database = new DatabaseManager(getLogger(), getDataFolder().toPath(),
                    settings.databaseFile(), settings.databasePoolSize(), settings.databaseQueueSize());
            database.start();
            this.repository = new Repository(database);

            this.players = new PlayerManager(this, database);
            this.integration = new IntegrationAdapter(this, settings);
            this.ranking = new RankingManager(repository, settings);
            this.statistics = new StatisticsManager(repository);
            this.leaderboards = new LeaderboardManager(this, repository);
            this.arenas = new ArenaManager(this, database, settings);
            this.kits = new KitManager(this, database, settings);
            this.parties = new PartyManager();
            this.matches = new MatchManager(this, settings, arenas, kits, integration,
                    ranking, statistics, leaderboards, repository);
            this.matchmaking = new MatchmakingManager(this, settings, matches, parties, ranking);
            this.training = new TrainingManager(this, settings, arenas, kits, integration);

            getServer().getPluginManager().registerEvents(
                    new PlayerLifecycleListener(players, ranking, statistics, integration, kits), this);
            getServer().getPluginManager().registerEvents(
                    new MatchListener(this, settings, matches, matchmaking, parties, training), this);

            registerCommand("pvpcore", new PvPCoreCommand(this));
            registerCommand("pvp", new PvPAdminCommand(this));

            getLogger().info("PvPCore " + getPluginMeta().getVersion() + " enabled ("
                    + arenas.definitions().size() + " arenas, " + kits.kits().size() + " kits)");
        } catch (Exception e) {
            getLogger().severe("Disabling PvPCore due to startup failure: " + e.getMessage());
            onDisable();
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    private void registerCommand(String name, org.bukkit.command.CommandExecutor executor) {
        var pluginCommand = getCommand(name);
        if (pluginCommand == null) {
            throw new IllegalStateException("plugin.yml is missing the " + name + " command");
        }
        pluginCommand.setExecutor(executor);
        if (executor instanceof org.bukkit.command.TabCompleter completer) {
            pluginCommand.setTabCompleter(completer);
        }
    }

    @Override
    public void onDisable() {
        if (matches != null) matches.shutdown();
        if (arenas != null) arenas.releaseAllOnShutdown();
        if (database != null) database.shutdown();
        getLogger().info("PvPCore disabled");
    }

    public ConfigurationManager configuration() { return configuration; }
    public DatabaseManager database() { return database; }
    public Repository repository() { return repository; }
    public PlayerManager players() { return players; }
    public ArenaManager arenas() { return arenas; }
    public KitManager kits() { return kits; }
    public IntegrationAdapter integration() { return integration; }
    public RankingManager ranking() { return ranking; }
    public StatisticsManager statistics() { return statistics; }
    public LeaderboardManager leaderboards() { return leaderboards; }
    public PartyManager parties() { return parties; }
    public MatchManager matches() { return matches; }
    public MatchmakingManager matchmaking() { return matchmaking; }
    public TrainingManager training() { return training; }
}
