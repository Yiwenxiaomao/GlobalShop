package com.example.globalshop.feature.order.net;

import com.example.globalshop.feature.order.OrderSavedData.Order;
import com.example.globalshop.feature.order.OrderService;
import com.example.globalshop.feature.order.OrderServices;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.network.NetworkEvent;

/**
 * Server to client: the whole order board.
 *
 * <p>Who may do what is <em>not</em> decided here and not decided by the screen. The row carries both
 * ids so the screen can grey a button, but every action is re-checked against the order itself on the
 * server — a client that ignored the greyed-out state would be told the order was already taken.
 *
 * @param rows       every order, newest last
 * @param remaining  how many more this viewer may post, for the footer
 * @param mine       how many this viewer has posted
 */
public record OrderDataPacket(List<Row> rows, int remaining, int mine) {

    /**
     * One order, as the board needs to draw it.
     *
     * @param acceptedBy the taker's id, or null while the order is open
     */
    public record Row(UUID id, ItemStack wanted, int count, long reward, String posterName,
                      UUID poster, UUID acceptedBy, String acceptedName) {

        public static Row of(Order order) {
            return new Row(order.id(), order.wanted(), order.count(), order.reward(),
                    order.posterName(), order.poster(), order.acceptedBy(),
                    order.acceptedName() == null ? "" : order.acceptedName());
        }

        public boolean isOpen() {
            return acceptedBy == null;
        }
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(rows.size());
        for (Row row : rows) {
            buf.writeUUID(row.id());
            buf.writeItem(row.wanted());
            buf.writeVarInt(row.count());
            buf.writeLong(row.reward());
            buf.writeUtf(row.posterName(), 32);
            buf.writeUUID(row.poster());
            buf.writeBoolean(row.acceptedBy() != null);
            if (row.acceptedBy() != null) {
                buf.writeUUID(row.acceptedBy());
                buf.writeUtf(row.acceptedName(), 32);
            }
        }
        buf.writeVarInt(remaining);
        buf.writeVarInt(mine);
    }

    public static OrderDataPacket decode(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<Row> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID id = buf.readUUID();
            ItemStack wanted = buf.readItem();
            int amount = buf.readVarInt();
            long reward = buf.readLong();
            String posterName = buf.readUtf(32);
            UUID poster = buf.readUUID();
            UUID acceptedBy = buf.readBoolean() ? buf.readUUID() : null;
            String acceptedName = acceptedBy == null ? "" : buf.readUtf(32);
            rows.add(new Row(id, wanted, amount, reward, posterName, poster, acceptedBy,
                    acceptedName));
        }
        return new OrderDataPacket(rows, buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(OrderDataPacket message, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                // Kept, not opened: the market's grid draws orders from this, and there is no board
                // window any more for it to open.
                com.example.globalshop.feature.order.client.ClientOrders.accept(message);
            }
        });
        context.setPacketHandled(true);
    }

    /** Builds the board for one viewer. Server side only. */
    public static OrderDataPacket build(OrderService orders, ServerPlayer viewer) {
        List<Row> rows = new ArrayList<>();
        for (Order order : orders.orders()) {
            rows.add(Row.of(order));
        }
        return new OrderDataPacket(rows, orders.remainingFor(viewer.getUUID()),
                OrderService.MAX_OPEN_PER_PLAYER - orders.remainingFor(viewer.getUUID()));
    }

    /** Sends the board to one player. */
    public static void send(ServerPlayer player) {
        com.example.globalshop.core.network.ModNetwork.sendToPlayer(player,
                build(OrderServices.get(player), player));
    }
}
