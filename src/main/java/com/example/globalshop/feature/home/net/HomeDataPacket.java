package com.example.globalshop.feature.home.net;

import com.example.globalshop.feature.home.HomeSavedData;
import com.example.globalshop.feature.home.HomeService;
import com.example.globalshop.feature.home.HomeServices;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkEvent;

/**
 * Server to client: the homes a player has, and the countdown if one is running.
 *
 * <p>Sent on opening the window and whenever the list changes. The countdown is carried too, so a
 * client that opens the window mid-wait shows the right number of seconds rather than starting from
 * five.
 *
 * @param homes       the homes, in the order they were set
 * @param pendingName the home being travelled to, or an empty string
 * @param secondsLeft whole seconds left on that countdown, or zero
 */
public record HomeDataPacket(List<Entry> homes, String pendingName, int secondsLeft) {

    /** One home, as the window needs it: a name and where it is. */
    public record Entry(String name, String dimension, int x, int y, int z) {

        public static Entry of(HomeSavedData.Home home) {
            return new Entry(home.name(), home.dimension(), (int) Math.floor(home.x()),
                    (int) Math.floor(home.y()), (int) Math.floor(home.z()));
        }
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(homes.size());
        for (Entry entry : homes) {
            buf.writeUtf(entry.name(), HomeService.MAX_NAME_LENGTH);
            buf.writeUtf(entry.dimension(), 128);
            buf.writeInt(entry.x());
            buf.writeInt(entry.y());
            buf.writeInt(entry.z());
        }
        buf.writeUtf(pendingName, HomeService.MAX_NAME_LENGTH);
        buf.writeVarInt(secondsLeft);
    }

    public static HomeDataPacket decode(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<Entry> homes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            homes.add(new Entry(buf.readUtf(HomeService.MAX_NAME_LENGTH), buf.readUtf(128),
                    buf.readInt(), buf.readInt(), buf.readInt()));
        }
        return new HomeDataPacket(homes, buf.readUtf(HomeService.MAX_NAME_LENGTH), buf.readVarInt());
    }

    public static void handle(HomeDataPacket message, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                // Every send is the answer to something the player just did, so opening is right.
                // There is no periodic refresh for homes, and nothing on the screen is worth
                // preserving across one.
                com.example.globalshop.core.client.ClientScreens.showHomes(message);
            }
        });
        context.setPacketHandled(true);
    }

    /** Builds the list for one viewer. Server side only. */
    public static HomeDataPacket build(HomeService homes, ServerPlayer viewer) {
        List<Entry> entries = new ArrayList<>();
        for (HomeSavedData.Home home : homes.homesOf(viewer.getUUID())) {
            entries.add(Entry.of(home));
        }
        HomeService.Pending pending = homes.pendingOf(viewer.getUUID());
        return new HomeDataPacket(entries, pending == null ? "" : pending.name(),
                pending == null ? 0 : homes.secondsLeft(viewer.getUUID()));
    }

    /** Sends the current list, for a command or a window that is already open. */
    public static void send(ServerPlayer player) {
        com.example.globalshop.core.network.ModNetwork.sendToPlayer(player,
                build(HomeServices.get(player), player));
    }
}
