package com.pvpcore.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;

/** Central MiniMessage formatting helper. */
public final class Messages {
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    private Messages() {
    }

    public static Component parse(String input) {
        return MINI_MESSAGE.deserialize(input);
    }

    public static void send(CommandSender sender, String prefix, String message) {
        sender.sendMessage(parse(prefix + message));
    }
}
