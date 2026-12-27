package com.pvpcore.command;

import com.pvpcore.PvPCorePlugin;
import com.pvpcore.arena.ArenaManager;
import com.pvpcore.arena.ArenaValidator;
import com.pvpcore.kit.KitManager;
import com.pvpcore.kit.KitValidator;
import com.pvpcore.model.*;
import com.pvpcore.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Read-only inspection and controlled reload commands for arenas and kits. */
public final class PvPAdminCommand implements CommandExecutor, TabCompleter {
    private final PvPCorePlugin plugin;

    public PvPAdminCommand(PvPCorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String prefix = plugin.configuration().settings().prefix();
        if (args.length == 0) {
            sendHelp(sender, prefix);
            return true;
        }
        String group = args[0].toLowerCase(Locale.ROOT);
        switch (group) {
            case "arena" -> arena(sender, args, prefix);
            case "kit" -> kit(sender, args, prefix);
            default -> sendHelp(sender, prefix);
        }
        return true;
    }

    private void arena(CommandSender sender, String[] args, String prefix) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        ArenaManager manager = plugin.arenas();
        switch (action) {
            case "list" -> {
                if (!permitted(sender, "pvpcore.arena.view", prefix)) return;
                Messages.send(sender, prefix, "<gold>Arenas (" + manager.definitions().size()
                        + " valid, " + manager.activeCount() + " allocated):</gold>");
                for (ArenaManager.ArenaStatus status : manager.status()) {
                    Messages.send(sender, "", "  <yellow>" + status.id() + "</yellow> <gray>"
                            + status.mode() + " " + status.profile() + " " + status.state()
                            + " formats=" + status.supportedFormats() + " spawns="
                            + status.validSpawns() + " occupancy=" + status.occupancy() + "</gray>");
                }
            }
            case "info" -> {
                if (!permitted(sender, "pvpcore.arena.view", prefix)) return;
                if (args.length < 3) {
                    Messages.send(sender, prefix, "<red>Usage: /pvp arena info <name></red>");
                    return;
                }
                var defOpt = manager.definition(args[2]);
                if (defOpt.isEmpty()) {
                    Messages.send(sender, prefix, "<red>Arena not found or invalid: " + args[2] + "</red>");
                    return;
                }
                var def = defOpt.get();
                Messages.send(sender, prefix, "<gold>Arena <yellow>" + def.id() + "</yellow></gold>");
                Messages.send(sender, "", "  <gray>name=" + def.name() + " mode=" + def.mode()
                        + " combat=" + def.combatProfile() + " world=" + def.worldName()
                        + " enabled=" + def.enabled() + " reset=" + def.resetPolicy() + "</gray>");
                Messages.send(sender, "", "  <gray>bounds=(" + def.minX() + "," + def.minY() + ","
                        + def.minZ() + ")..(" + def.maxX() + "," + def.maxY() + "," + def.maxZ() + ")"
                        + " spawns=" + def.spawns().size() + " formats=" + def.supportedFormats()
                        + " worldLoaded=" + (Bukkit.getWorld(def.worldName()) != null) + "</gray>");
            }
            case "validate" -> {
                if (!permitted(sender, "pvpcore.arena.admin.validate", prefix)) return;
                if (args.length > 2) {
                    var defOpt = manager.definition(args[2]);
                    if (defOpt.isEmpty()) {
                        Messages.send(sender, prefix, "<red>Arena not found or invalid: " + args[2] + "</red>");
                        return;
                    }
                    var result = ArenaValidator.validate(defOpt.get(),
                            plugin.configuration().settings().legacyCrystalEnabled());
                    Messages.send(sender, prefix, result.valid()
                            ? "<green>Arena " + args[2] + " is valid.</green>"
                            : "<red>Arena invalid: " + String.join("; ", result.errors()) + "</red>");
                    return;
                }
                List<String> errors = manager.lastValidationErrors();
                Messages.send(sender, prefix, errors.isEmpty()
                        ? "<green>All loaded arenas passed startup validation.</green>"
                        : "<red>Validation errors during last load (" + errors.size() + "):</red>");
                errors.forEach(error -> Messages.send(sender, "", "  <red>- " + error));
            }
            case "reload" -> {
                if (!permitted(sender, "pvpcore.arena.admin.reload", prefix)) return;
                List<String> errors = manager.reload();
                Messages.send(sender, prefix, "<green>Arenas reloaded: " + manager.definitions().size()
                        + " valid, " + errors.size() + " rejected.</green>");
                errors.forEach(error -> Messages.send(sender, "", "  <red>- " + error));
            }
            default -> Messages.send(sender, prefix,
                    "<red>Usage: /pvp arena list|info <name>|validate [name]|reload</red>");
        }
    }

    private void kit(CommandSender sender, String[] args, String prefix) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        KitManager manager = plugin.kits();
        switch (action) {
            case "list" -> {
                if (!permitted(sender, "pvpcore.kit.view", prefix)) return;
                Messages.send(sender, prefix, "<gold>Kits (" + manager.kits().size() + "):</gold>");
                for (KitDefinition kit : manager.kits()) {
                    Messages.send(sender, "", "  <yellow>" + kit.id() + "</yellow> <gray>"
                            + kit.name() + " modes=" + kit.modes() + " combat=" + kit.combatProfile()
                            + " permission=" + kit.permission() + " cooldown=" + kit.cooldownSeconds()
                            + "s enabled=" + kit.enabled() + "</gray>");
                }
            }
            case "info" -> {
                if (!permitted(sender, "pvpcore.kit.view", prefix)) return;
                if (args.length < 3) {
                    Messages.send(sender, prefix, "<red>Usage: /pvp kit info <name></red>");
                    return;
                }
                var defOpt = manager.kit(args[2]);
                if (defOpt.isEmpty()) {
                    Messages.send(sender, prefix, "<red>Kit not found or invalid: " + args[2] + "</red>");
                    return;
                }
                var kit = defOpt.get();
                Messages.send(sender, prefix, "<gold>Kit <yellow>" + kit.id() + "</yellow></gold>");
                Messages.send(sender, "", "  <gray>name=" + kit.name() + " modes=" + kit.modes()
                        + " combat=" + kit.combatProfile() + " permission=" + kit.permission()
                        + " cooldown=" + kit.cooldownSeconds() + "s</gray>");
                Messages.send(sender, "", "  <gray>items=" + kit.items().size()
                        + " armor=" + kit.armor().size() + " offhand=" + kit.offhand().size()
                        + " potion-effects=" + kit.potionEffects() + "</gray>");
            }
            case "reload" -> {
                if (!permitted(sender, "pvpcore.kit.admin.reload", prefix)) return;
                List<String> errors = manager.reload();
                Messages.send(sender, prefix, "<green>Kits reloaded: " + manager.kits().size()
                        + " valid, " + errors.size() + " rejected.</green>");
                errors.forEach(error -> Messages.send(sender, "", "  <red>- " + error));
            }
            default -> Messages.send(sender, prefix,
                    "<red>Usage: /pvp kit list|info <name>|reload</red>");
        }
    }

    private static boolean permitted(CommandSender sender, String node, String prefix) {
        if (sender.hasPermission(node) || sender.hasPermission("pvpcore.admin")) return true;
        Messages.send(sender, prefix, "<red>Missing permission: " + node + "</red>");
        return false;
    }

    private static void sendHelp(CommandSender sender, String prefix) {
        Messages.send(sender, prefix, "<gold>/pvp commands:</gold>");
        Messages.send(sender, "", "  <yellow>/pvp arena list|info <name>|validate [name]|reload</yellow>");
        Messages.send(sender, "", "  <yellow>/pvp kit list|info <name>|reload</yellow>");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("arena", "kit");
        String group = args[0].toLowerCase(Locale.ROOT);
        String partial = args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> options = switch (group) {
            case "arena" -> args.length == 2
                    ? List.of("list", "info", "validate", "reload")
                    : args.length == 3 ? plugin.arenas().definitions().stream()
                            .map(ArenaDefinition::id).toList() : List.of();
            case "kit" -> args.length == 2
                    ? List.of("list", "info", "reload")
                    : args.length == 3 ? plugin.kits().kits().stream()
                            .map(KitDefinition::id).toList() : List.of();
            default -> List.of();
        };
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(partial)).toList();
    }
}
