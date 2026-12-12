package com.example.globalshop.core.command;

import com.example.globalshop.feature.home.HomeSavedData;
import com.example.globalshop.feature.home.HomeService;
import com.example.globalshop.feature.home.HomeServices;
import com.example.globalshop.feature.home.net.HomeDataPacket;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /home} and {@code /sethome}.
 *
 * <h2>Why /home with no name lists rather than travels</h2>
 * A player with six homes and no arguments has not said which one. Travelling to the first would be a
 * guess, and a guess that moves somebody is a bad one. So it lists them, and each line is clickable —
 * the same trick the teleport requests use, and for the same reason: the command a click runs is the
 * command a player could have typed, so the two cannot drift apart.
 *
 * <p>Once the homes window exists it is the better way to choose, and this stays as the way to use the
 * feature without one — from a chat line, or before anybody has opened a menu.
 */
public final class HomeCommand {

    private HomeCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("sethome")
                .executes(context -> set(context, ""))
                .then(Commands.argument("name", StringArgumentType.word())
                        .executes(context -> set(context,
                                StringArgumentType.getString(context, "name")))));
        dispatcher.register(Commands.literal("home")
                .executes(HomeCommand::list)
                .then(Commands.argument("name", StringArgumentType.word())
                        .executes(context -> travel(context,
                                StringArgumentType.getString(context, "name")))));
    }

    private static int set(CommandContext<CommandSourceStack> context, String name) {
        ServerPlayer player = player(context);
        if (player == null) {
            return 0;
        }
        // setHome reports its own outcome, including the name it chose, so this does not repeat it.
        // No window is opened or refreshed: a command that opens a screen takes the player's hands
        // off the keyboard, and this one is used from the keyboard.
        HomeServices.get(player).setHome(player, name);
        return 1;
    }

    private static int travel(CommandContext<CommandSourceStack> context, String name) {
        ServerPlayer player = player(context);
        if (player == null) {
            return 0;
        }
        var result = HomeServices.get(player).beginTeleport(player, name);
        if (!result.isSuccess()) {
            player.sendSystemMessage(Component.translatable(result.translationKey()));
            return 0;
        }
        // The start, each second, the arrival and the warning all come from the service as chat
        // lines. Nothing is opened: /home is the route for somebody who is not looking at a window.
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = player(context);
        if (player == null) {
            return 0;
        }
        HomeService homes = HomeServices.get(player);
        var list = homes.homesOf(player.getUUID());
        if (list.isEmpty()) {
            player.sendSystemMessage(Component.translatable("globalshop.home.none"));
            return 0;
        }
        player.sendSystemMessage(Component.translatable("globalshop.home.list_header",
                list.size(), homes.maxHomes()));
        for (HomeSavedData.Home home : list) {
            // Clickable, so choosing one does not mean typing its name from a list.
            net.minecraft.network.chat.MutableComponent line =
                    Component.literal("  " + home.name() + "  ")
                    .withStyle(style -> style
                            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                    "/home " + home.name()))
                            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                    Component.translatable("globalshop.home.click_to_travel"))));
            player.sendSystemMessage(line.append(Component.literal(
                    "(" + shortDimension(home.dimension()) + " "
                            + (int) Math.floor(home.x()) + " "
                            + (int) Math.floor(home.y()) + " "
                            + (int) Math.floor(home.z()) + ")")
                    .withStyle(net.minecraft.ChatFormatting.GRAY)));
        }
        return list.size();
    }

    /** {@code minecraft:overworld} reads as {@code overworld}. */
    private static String shortDimension(String stored) {
        int colon = stored.indexOf(':');
        return colon < 0 ? stored : stored.substring(colon + 1);
    }

    private static ServerPlayer player(CommandContext<CommandSourceStack> context) {
        return context.getSource().getPlayer();
    }
}
