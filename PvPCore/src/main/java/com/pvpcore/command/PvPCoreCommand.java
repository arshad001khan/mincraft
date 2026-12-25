package com.pvpcore.command;

import com.pvpcore.PvPCorePlugin;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.PlayerProfile;
import com.pvpcore.player.PlayerManager;
import com.pvpcore.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Base administrative and informational command surface for Stage 3. */
public final class PvPCoreCommand implements CommandExecutor, TabCompleter {
    private final PvPCorePlugin plugin;
    private final ConfigurationManager configuration;
    private final DatabaseManager database;
    private final PlayerManager players;

    public PvPCoreCommand(PvPCorePlugin plugin, ConfigurationManager configuration,
                          DatabaseManager database, PlayerManager players) {
        this.plugin = plugin;
        this.configuration = configuration;
        this.database = database;
        this.players = players;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String prefix = configuration.settings().prefix();
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender, prefix);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "version" -> Messages.send(sender, prefix,
                    "<gray>PvPCore <yellow>" + plugin.getPluginMeta().getVersion()
                            + "</yellow> on Paper <yellow>1.21.11</yellow> (Java "
                            + System.getProperty("java.version") + ")");
            case "reload" -> {
                if (!checkPermission(sender, "pvpcore.admin.reload", prefix)) return true;
                ConfigurationManager.ReloadResult result = configuration.reload();
                if (result.success()) {
                    Messages.send(sender, prefix, "<green>Configuration reloaded.</green>");
                } else {
                    Messages.send(sender, prefix, "<red>Reload failed (previous config kept):</red>");
                    result.errors().forEach(error -> Messages.send(sender, "", "  <red>- " + error));
                }
            }
            case "db" -> {
                if (!checkPermission(sender, "pvpcore.admin.debug", prefix)) return true;
                Messages.send(sender, prefix,
                        "<gray>DB running=<yellow>" + database.isRunning()
                                + "</yellow> pendingTasks=<yellow>" + database.pendingTasks()
                                + "</yellow> cachedPlayers=<yellow>" + players.cachedCount() + "</yellow>");
                database.runAsync(() -> Messages.send(sender, prefix,
                        "<gray>Registered players in database: <yellow>" + database.countPlayers() + "</yellow>"));
            }
            case "stats" -> {
                if (!checkPermission(sender, "pvpcore.stats", prefix)) return true;
                showStats(sender, args.length > 1 ? args[1] : (sender instanceof Player p ? p.getName() : null), prefix);
            }
            default -> Messages.send(sender, prefix, "<red>Unknown subcommand. Use /pvpcore help.</red>");
        }
        return true;
    }

    private static void sendHelp(CommandSender sender, String prefix) {
        Messages.send(sender, prefix, "<gray>Commands:</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore version</yellow> <gray>- show version");
        Messages.send(sender, "", "  <yellow>/pvpcore stats [player]</yellow> <gray>- show player profile");
        Messages.send(sender, "", "  <gray>/pvpcore reload</gray> <gray>- reload config (admin)");
        Messages.send(sender, "", "  <gray>/pvpcore db</gray> <gray>- database diagnostics (admin)");
    }

    private void showStats(CommandSender sender, String targetName, String prefix) {
        if (targetName == null) {
            Messages.send(sender, prefix, "<red>Usage: /pvpcore stats [player]</red>");
            return;
        }
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            PlayerProfile profile = players.profileOrCreate(online);
            printProfile(sender, profile, prefix);
            return;
        }
        database.runAsync(() -> {
            Optional<UUID> uuid = Optional.ofNullable(Bukkit.getOfflinePlayer(targetName).getUniqueId());
            uuid.flatMap(database::loadPlayer)
                    .ifPresentOrElse(
                            profile -> printProfile(sender, profile, prefix),
                            () -> Messages.send(sender, prefix, "<red>No profile found for " + targetName + ".</red>"));
        }).exceptionally(error -> {
            Messages.send(sender, prefix, "<red>Could not load profile: " + error.getMessage() + "</red>");
            return null;
        });
    }

    private static void printProfile(CommandSender sender, PlayerProfile profile, String prefix) {
        Messages.send(sender, prefix, "<gray>Player <yellow>" + profile.username()
                + "</yellow> UUID=<gray>" + profile.uuid()
                + "</gray> firstSeen=" + profile.firstSeen() + " lastSeen=" + profile.lastSeen());
    }

    private static boolean checkPermission(CommandSender sender, String node, String prefix) {
        if (sender.hasPermission(node)) {
            return true;
        }
        Messages.send(sender, prefix, "<red>You do not have permission to use this command.</red>");
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        return List.of("help", "version", "reload", "db", "stats").stream()
                .filter(sub -> sub.startsWith(args[0].toLowerCase(Locale.ROOT))
                        && (!sub.equals("reload") || sender.hasPermission("pvpcore.admin.reload"))
                        && (!sub.equals("db") || sender.hasPermission("pvpcore.admin.debug")))
                .toList();
    }
}
