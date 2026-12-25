package com.pvpcore.command;

import com.pvpcore.PvPCorePlugin;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.DatabaseManager;
import com.pvpcore.model.*;
import com.pvpcore.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.stream.Stream;

/** Complete command surface for all four game modes and administration. */
public final class PvPCoreCommand implements CommandExecutor, TabCompleter {
    private static final List<String> ROOT_SUBCOMMANDS = List.of(
            "help", "version", "reload", "queue", "duel", "party", "kit", "practice",
            "stats", "rating", "leaderboard", "leave", "admin");

    private final PvPCorePlugin plugin;

    public PvPCoreCommand(PvPCorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String prefix = plugin.configuration().settings().prefix();
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender, prefix);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "version" -> Messages.send(sender, prefix,
                    "<gray>PvPCore <yellow>" + plugin.getPluginMeta().getVersion()
                            + "</yellow> on Paper <yellow>1.21.11</yellow> (Java "
                            + System.getProperty("java.version") + ")");
            case "reload" -> reload(sender, prefix);
            case "admin" -> admin(sender, args, prefix);
            case "queue" -> queue(sender, args, prefix);
            case "duel" -> duel(sender, args, prefix);
            case "party" -> party(sender, args, prefix);
            case "kit" -> kit(sender, args, prefix);
            case "practice" -> practice(sender, args, prefix);
            case "stats" -> stats(sender, args, prefix);
            case "rating" -> rating(sender, args, prefix);
            case "leaderboard" -> leaderboard(sender, args, prefix);
            case "leave" -> {
                if (!(sender instanceof Player player)) {
                    playerOnly(prefix, sender);
                    return true;
                }
                if (!checkPermission(sender, "pvpcore.leave", prefix)) return true;
                plugin.matches().forfeit(player);
                plugin.training().stop(player);
                plugin.matchmaking().leaveQueue(player.getUniqueId());
            }
            default -> Messages.send(sender, prefix, "<red>Unknown subcommand. Use /pvpcore help.</red>");
        }
        return true;
    }

    private void reload(CommandSender sender, String prefix) {
        if (!checkPermission(sender, "pvpcore.admin.reload", prefix)) return;
        ConfigurationManager.ReloadResult result = plugin.configuration().reload();
        if (result.success()) {
            Messages.send(sender, prefix, "<green>Configuration reloaded.</green>");
        } else {
            Messages.send(sender, prefix, "<red>Reload failed (previous config kept):</red>");
            result.errors().forEach(error -> Messages.send(sender, "", "  <red>- " + error));
        }
    }

    private void admin(CommandSender sender, String[] args, String prefix) {
        if (!checkPermission(sender, "pvpcore.admin.debug", prefix)) return;
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "db";
        switch (action) {
            case "db" -> {
                DatabaseManager db = plugin.database();
                Messages.send(sender, prefix, "<gray>DB running=<yellow>" + db.isRunning()
                        + "</yellow> pendingTasks=<yellow>" + db.pendingTasks()
                        + "</yellow> cachedPlayers=<yellow>" + plugin.players().cachedCount() + "</yellow>");
                db.runAsync(() -> Messages.send(sender, prefix,
                        "<gray>Players in DB: <yellow>" + plugin.repository().db().countPlayers() + "</yellow>"));
            }
            case "arenas" -> Messages.send(sender, prefix, "<gray>Arenas configured=<yellow>"
                    + plugin.arenas().definitions().size() + "</yellow> active=<yellow>"
                    + plugin.arenas().activeCount() + "</yellow> activeMatches=<yellow>"
                    + plugin.matches().activeMatchCount() + "</yellow>");
            case "queues" -> Messages.send(sender, prefix, "<gray>Queued players=<yellow>"
                    + plugin.matchmaking().queuedCount() + "</yellow>");
            case "integrations" -> Messages.send(sender, prefix,
                    "<gray>OCM=<yellow>" + plugin.integration().isOcmAvailable()
                            + "</yellow> GrimAC=<yellow>" + plugin.integration().isGrimAcPresent()
                            + "</yellow> LuckPerms=<yellow>" + plugin.integration().isLuckPermsPresent()
                            + "</yellow>");
            default -> Messages.send(sender, prefix, "<red>Usage: /pvpcore admin [db|arenas|queues|integrations]</red>");
        }
    }

    private void queue(CommandSender sender, String[] args, String prefix) {
        if (!(sender instanceof Player player)) {
            playerOnly(prefix, sender);
            return;
        }
        if (!checkPermission(sender, "pvpcore.queue", prefix)) return;
        if (args.length < 2) {
            Messages.send(player, prefix, "<red>Usage: /pvpcore queue join <type> [legacy|modern] | leave</red>");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("leave")) {
            plugin.matchmaking().leaveQueue(player.getUniqueId());
            return;
        }
        if (!action.equals("join") || args.length < 3) {
            Messages.send(player, prefix, "<red>Usage: /pvpcore queue join <type> [legacy|modern]</red>");
            return;
        }
        CombatProfile profile = parseProfile(args.length > 3 ? args[3] : "modern");
        if (profile == null) {
            Messages.send(player, prefix, "<red>Combat style must be legacy or modern.</red>");
            return;
        }
        if (args[2].equalsIgnoreCase("KITPVP_FFA") || args[2].equalsIgnoreCase("FFA")) {
            plugin.matches().joinFfa(player, profile);
            return;
        }
        QueueType type = parseQueueType(args[2]);
        if (type == null || type == QueueType.DUELS_PRIVATE || type == QueueType.KITPVP_FFA
                || type == QueueType.TRAINING_COMBO || type == QueueType.TRAINING_AIM) {
            Messages.send(player, prefix, "<red>Unknown or non-queueable mode: " + args[2] + "</red>");
            return;
        }
        plugin.matchmaking().joinQueue(player, type, profile);
    }

    private void duel(CommandSender sender, String[] args, String prefix) {
        if (!(sender instanceof Player player)) {
            playerOnly(prefix, sender);
            return;
        }
        if (!checkPermission(sender, "pvpcore.duel", prefix)) return;
        if (args.length < 2) {
            Messages.send(player, prefix, "<red>Usage: /pvpcore duel <player> [legacy|modern] | accept | deny</red>");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (action.equals("accept")) {
            plugin.matchmaking().acceptChallenge(player);
            return;
        }
        if (action.equals("deny")) {
            plugin.matchmaking().denyChallenge(player);
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            Messages.send(player, prefix, "<red>Player not online.</red>");
            return;
        }
        CombatProfile profile = parseProfile(args.length > 2 ? args[2] : "modern");
        if (profile == null) {
            Messages.send(player, prefix, "<red>Combat style must be legacy or modern.</red>");
            return;
        }
        plugin.matchmaking().challenge(player, target, QueueType.DUELS_PRIVATE, profile);
    }

    private void party(CommandSender sender, String[] args, String prefix) {
        if (!(sender instanceof Player player)) {
            playerOnly(prefix, sender);
            return;
        }
        if (!checkPermission(sender, "pvpcore.party", prefix)) return;
        if (args.length < 2) {
            Messages.send(player, prefix,
                    "<red>Usage: /pvpcore party create|invite <player>|join <leader>|leave|disband</red>");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        UUID uuid = player.getUniqueId();
        switch (action) {
            case "create" -> {
                plugin.parties().create(uuid);
                Messages.send(player, prefix, "<green>Party created.</green>");
            }
            case "invite" -> {
                Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
                if (target == null) {
                    Messages.send(player, prefix, "<red>Player not online.</red>");
                    return;
                }
                boolean ok = plugin.parties().invite(uuid, target.getUniqueId());
                Messages.send(player, prefix, ok ? "<green>Invite sent.</green>"
                        : "<red>Cannot invite (no party, not leader, or party full).</red>");
            }
            case "join" -> {
                Player leader = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
                if (leader == null) {
                    Messages.send(player, prefix, "<red>Leader not online.</red>");
                    return;
                }
                boolean ok = plugin.parties().join(uuid, leader.getUniqueId()).isPresent();
                Messages.send(player, prefix, ok ? "<green>Joined party.</green>"
                        : "<red>No invite from that player.</red>");
            }
            case "leave" -> {
                plugin.parties().leave(uuid);
                Messages.send(player, prefix, "<gray>Left party.</gray>");
            }
            case "disband" -> {
                plugin.parties().disband(uuid);
                Messages.send(player, prefix, "<gray>Party disbanded.</gray>");
            }
            default -> Messages.send(player, prefix, "<red>Unknown party action.</red>");
        }
    }

    private void kit(CommandSender sender, String[] args, String prefix) {
        if (!(sender instanceof Player player)) {
            playerOnly(prefix, sender);
            return;
        }
        if (!checkPermission(sender, "pvpcore.kit", prefix)) return;
        var matchOpt = plugin.matches().matchOf(player.getUniqueId());
        GameMode mode = matchOpt.map(m -> m.queueType().mode()).orElse(GameMode.DUELS);
        CombatProfile profile = matchOpt.map(MatchRecord::combatProfile).orElse(CombatProfile.MODERN_1_9);
        KitDefinition kit = args.length > 1
                ? plugin.kits().kit(args[1]).orElse(null)
                : plugin.kits().defaultKit(mode, profile).orElse(null);
        if (kit == null || !kit.enabled()) {
            Messages.send(player, prefix, "<red>Kit not found: " + (args.length > 1 ? args[1] : "default") + "</red>");
            return;
        }
        if (!plugin.kits().canUse(player, kit)) {
            Messages.send(player, prefix, "<red>Kit is on cooldown.</red>");
            return;
        }
        if (matchOpt.isPresent()) {
            Messages.send(player, prefix, "<red>Use kit selection before the match starts.</red>");
            return;
        }
        plugin.kits().apply(player, kit);
        Messages.send(player, prefix, "<green>Equipped <yellow>" + kit.name() + "</yellow></green>");
    }

    private void practice(CommandSender sender, String[] args, String prefix) {
        if (!(sender instanceof Player player)) {
            playerOnly(prefix, sender);
            return;
        }
        if (!checkPermission(sender, "pvpcore.queue", prefix)) return;
        if (args.length < 2) {
            Messages.send(player, prefix, "<red>Usage: /pvpcore practice combo|aim [legacy|modern]</red>");
            return;
        }
        QueueType type = switch (args[1].toLowerCase(Locale.ROOT)) {
            case "combo" -> QueueType.TRAINING_COMBO;
            case "aim" -> QueueType.TRAINING_AIM;
            default -> null;
        };
        if (type == null) {
            Messages.send(player, prefix, "<red>Training type must be combo or aim.</red>");
            return;
        }
        CombatProfile profile = parseProfile(args.length > 2 ? args[2] : "legacy");
        if (profile == null) {
            Messages.send(player, prefix, "<red>Combat style must be legacy or modern.</red>");
            return;
        }
        plugin.training().start(player, type, profile);
    }

    private void stats(CommandSender sender, String[] args, String prefix) {
        if (!checkPermission(sender, "pvpcore.stats", prefix)) return;
        String targetName = args.length > 1 ? args[1]
                : (sender instanceof Player p ? p.getName() : null);
        if (targetName == null) {
            Messages.send(sender, prefix, "<red>Usage: /pvpcore stats [player]</red>");
            return;
        }
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            printStats(sender, online.getUniqueId(), online.getName(), prefix);
            return;
        }
        plugin.repository().db().runAsync(() -> {
            UUID uuid = Bukkit.getOfflinePlayer(targetName).getUniqueId();
            plugin.repository().db().loadPlayer(uuid)
                    .ifPresentOrElse(profile -> printStats(sender, profile.uuid(), profile.username(), prefix),
                            () -> Messages.send(sender, prefix, "<red>No profile found for " + targetName + ".</red>"));
        }).exceptionally(error -> {
            Messages.send(sender, prefix, "<red>Could not load stats.</red>");
            return null;
        });
    }

    private void printStats(CommandSender sender, UUID uuid, String name, String prefix) {
        Messages.send(sender, prefix, "<gray>Statistics for <yellow>" + name + "</yellow>:</gray>");
        for (GameMode mode : GameMode.values()) {
            PlayerStatRecord s = plugin.statistics().stats(uuid, mode);
            if (s.totalMatches() == 0 && s.kills() == 0 && s.deaths() == 0) continue;
            Messages.send(sender, "", "  <yellow>" + mode + "</yellow>: <gray>K/D "
                    + s.kills() + "/" + s.deaths() + " W/L " + s.wins() + "/" + s.losses()
                    + " streak " + s.killStreak() + " (best " + s.bestKillStreak() + ")</gray>");
        }
    }

    private void rating(CommandSender sender, String[] args, String prefix) {
        if (!checkPermission(sender, "pvpcore.stats", prefix)) return;
        String targetName = args.length > 1 ? args[1]
                : (sender instanceof Player p ? p.getName() : null);
        if (targetName == null) {
            Messages.send(sender, prefix, "<red>Usage: /pvpcore rating [player] [queue]</red>");
            return;
        }
        Player online = Bukkit.getPlayerExact(targetName);
        UUID uuid = online != null ? online.getUniqueId()
                : Bukkit.getOfflinePlayer(targetName).getUniqueId();
        QueueType filter = args.length > 2 ? parseQueueType(args[2]) : null;
        if (args.length > 2 && filter == null) {
            Messages.send(sender, prefix, "<red>Unknown queue: " + args[2] + "</red>");
            return;
        }
        for (QueueType queue : QueueType.values()) {
            if (!queue.ranked() || (filter != null && filter != queue)) continue;
            RatingSnapshot r = plugin.ranking().snapshot(uuid, queue);
            Messages.send(sender, "", "  <yellow>" + queue + "</yellow>: "
                    + r.rating() + " <gray>(" + r.tier() + ", " + r.provisionalMatches()
                    + " rated matches)</gray>");
        }
    }

    private void leaderboard(CommandSender sender, String[] args, String prefix) {
        if (!checkPermission(sender, "pvpcore.leaderboard", prefix)) return;
        QueueType queue = args.length > 1 ? parseQueueType(args[1]) : QueueType.DUELS_1V1;
        if (queue == null || !queue.ranked()) {
            Messages.send(sender, prefix, "<red>Unknown ranked queue: " + args[1] + "</red>");
            return;
        }
        Messages.send(sender, prefix, "<gold>Leaderboard — " + queue + "</gold>");
        List<LeaderboardEntry> entries = plugin.leaderboards().top(queue);
        if (entries.isEmpty()) {
            Messages.send(sender, "", "  <gray>No rated players yet.</gray>");
        }
        for (LeaderboardEntry e : entries) {
            Messages.send(sender, "", "  <yellow>#" + e.rank() + "</yellow> "
                    + e.username() + " <gray>" + e.rating() + " (" + e.tier() + ")</gray>");
        }
    }

    private static QueueType parseQueueType(String input) {
        String normalized = input.toUpperCase(Locale.ROOT).replace('-', '_');
        for (QueueType type : QueueType.values()) {
            if (type.name().equals(normalized)) return type;
        }
        return switch (normalized) {
            case "1V1", "DUELS_1V1" -> QueueType.DUELS_1V1;
            case "2V2", "DUELS_2V2" -> QueueType.DUELS_2V2;
            case "4V4", "DUELS_4V4" -> QueueType.DUELS_4V4;
            default -> null;
        };
    }

    private static CombatProfile parseProfile(String input) {
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "legacy", "1.8", "1_8", "old" -> CombatProfile.LEGACY_1_8;
            case "modern", "1.9", "1_9", "new" -> CombatProfile.MODERN_1_9;
            default -> null;
        };
    }

    private static boolean playerOnly(String prefix, CommandSender sender) {
        Messages.send(sender, prefix, "<red>This command can only be used by a player.</red>");
        return true;
    }

    private static boolean checkPermission(CommandSender sender, String node, String prefix) {
        if (sender.hasPermission(node) || sender.hasPermission("pvpcore.admin")) return true;
        Messages.send(sender, prefix, "<red>You do not have permission to use this command.</red>");
        return false;
    }

    private static void sendHelp(CommandSender sender, String prefix) {
        Messages.send(sender, prefix, "<gold>PvPCore commands:</gold>");
        Messages.send(sender, "", "  <yellow>/pvpcore queue join <type> [legacy|modern]</yellow> <gray>- join matchmaking</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore queue leave</yellow> <gray>- leave queue</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore duel <player> [legacy|modern]</yellow> <gray>- challenge</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore duel accept|deny</yellow> <gray>- respond</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore party create|invite|join|leave|disband</yellow>");
        Messages.send(sender, "", "  <yellow>/pvpcore kit [id]</yellow> <gray>- equip a kit</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore practice combo|aim [legacy|modern]</yellow> <gray>- training</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore stats [player]</yellow> <gray>- statistics</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore rating [player] [queue]</yellow> <gray>- ELO & tier</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore leaderboard [queue]</yellow> <gray>- top players</gray>");
        Messages.send(sender, "", "  <yellow>/pvpcore leave</yellow> <gray>- forfeit current match</gray>");
        Messages.send(sender, "", "  <gray>/pvpcore reload | /pvpcore admin [db|arenas|queues|integrations] (admin)</gray>");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return ROOT_SUBCOMMANDS.stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .filter(s -> !s.equals("reload") && !s.equals("admin")
                            || sender.hasPermission("pvpcore.admin"))
                    .toList();
        }
        String root = args[0].toLowerCase(Locale.ROOT);
        String partial = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> options = switch (root) {
            case "queue" -> args.length == 2
                    ? List.of("join", "leave")
                    : args.length == 3 ? List.of("DUELS_1V1", "DUELS_2V2", "DUELS_4V4",
                            "CRYSTAL_RANKED", "CRYSTAL_UNRANKED", "PRACTICE_RANKED",
                            "PRACTICE_UNRANKED", "KITPVP_FFA", "KITPVP_TEAM")
                    : List.of("legacy", "modern");
            case "duel" -> args.length == 2 ? List.of("accept", "deny") : List.of("legacy", "modern");
            case "party" -> args.length == 2 ? List.of("create", "invite", "join", "leave", "disband") : List.of();
            case "practice" -> args.length == 2 ? List.of("combo", "aim")
                    : List.of("legacy", "modern");
            case "admin" -> args.length == 2 ? List.of("db", "arenas", "queues", "integrations") : List.of();
            case "kit" -> args.length == 2
                    ? plugin.kits().kits().stream().map(KitDefinition::id).toList() : List.of();
            case "rating" -> args.length == 3
                    ? Stream.of(QueueType.values()).filter(QueueType::ranked).map(QueueType::name).toList()
                    : List.of();
            case "leaderboard" -> args.length == 2
                    ? Stream.of(QueueType.values()).filter(QueueType::ranked).map(QueueType::name).toList()
                    : List.of();
            default -> List.of();
        };
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(partial)).toList();
    }
}
