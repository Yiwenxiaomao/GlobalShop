package com.example.globalshop.feature.home.net;

import com.example.globalshop.feature.home.HomeResult;
import com.example.globalshop.feature.home.HomeService;
import com.example.globalshop.feature.home.HomeServices;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/**
 * Client to server: everything the homes window can ask for.
 *
 * <p>One packet for five actions, the way the other windows do it. Only the name travels; the
 * position is the server's business, and it looks the home up itself — so a client cannot travel to
 * somewhere it was never given, and cannot travel to somebody else's home by guessing.
 */
public class HomeActionPacket {

    /** Opens the window. */
    public static final int OPEN = 0;
    /** Travel to a named home, starting the countdown. */
    public static final int TRAVEL = 1;
    /** Set a home where the player stands. */
    public static final int SET = 2;
    /** Remove a home by name. */
    public static final int DELETE = 3;
    /** Give up on a countdown that is running. */
    public static final int CANCEL = 4;

    public static final int MAX_NAME_TEXT = 32;

    private final int action;
    private final String name;

    public HomeActionPacket(int action, String name) {
        this.action = action;
        this.name = name == null ? "" : name;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(action);
        buf.writeUtf(name, MAX_NAME_TEXT);
    }

    public static HomeActionPacket decode(FriendlyByteBuf buf) {
        return new HomeActionPacket(buf.readVarInt(), buf.readUtf(MAX_NAME_TEXT));
    }

    public static void handle(HomeActionPacket message, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> {
            ServerPlayer sender = context.getSender();
            if (sender == null) {
                return;
            }
            HomeService homes = HomeServices.get(sender);
            switch (message.action) {
                case TRAVEL -> report(sender, homes.beginTeleport(sender, message.name));
                case SET -> {
                    // setHome speaks for itself, including the confirmation, because it knows the
                    // name it settled on when none was given.
                    homes.setHome(sender, message.name);
                }
                case DELETE -> report(sender, homes.deleteHome(sender, message.name));
                case CANCEL -> {
                    homes.cancel(sender.getUUID());
                    sender.sendSystemMessage(Component.translatable("globalshop.home.cancelled"));
                }
                default -> {
                    // Opening: nothing to decide, the reply below carries the list.
                }
            }
            HomeDataPacket.send(sender);
        });
        context.setPacketHandled(true);
    }

    /** Says why something was refused. Success speaks for itself, or not at all. */
    private static void report(ServerPlayer player, HomeResult result) {
        if (!result.isSuccess()) {
            player.sendSystemMessage(Component.translatable(result.translationKey()));
        }
    }
}
