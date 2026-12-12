package com.example.globalshop.feature.order.net;

import com.example.globalshop.feature.order.OrderResult;
import com.example.globalshop.feature.order.OrderService;
import com.example.globalshop.feature.order.OrderServices;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

/**
 * Client to server: everything the order board can ask for.
 *
 * <p>The item in a POST is whatever the client says it wants. That is safe in a way it would not be
 * elsewhere: nothing changes hands when an order is posted, so the worst a lie achieves is an order
 * asking for something nobody has, which nobody will ever deliver. Every other action names an order
 * by id and the server re-checks who is allowed to do it.
 */
public class OrderActionPacket {

    // 0 was the action that opened the board window. It is not reused: a number that once meant
    // something, meaning something else, is how a stale client gets an answer it cannot interpret.
    /** Posts a new order. */
    public static final int POST = 1;
    /** Takes an open order. */
    public static final int ACCEPT = 2;
    /** Hands the order back to the board. */
    public static final int GIVE_UP = 3;
    /** Hands over the goods and takes the reward. */
    public static final int DELIVER = 4;
    /** Takes an open order back off the board, refunding the reward. */
    public static final int CANCEL = 5;
    /**
     * Sends the board without opening it.
     *
     * <p>What the market's grid asks for when it is built: it wants the numbers to draw, and a window
     * appearing over the market would be a worse answer than no answer.
     */
    public static final int LIST = 6;

    private final int action;
    private final UUID orderId;
    private final ItemStack wanted;
    private final int count;
    private final long reward;

    private OrderActionPacket(int action, UUID orderId, ItemStack wanted, int count, long reward) {
        this.action = action;
        this.orderId = orderId;
        this.wanted = wanted == null ? ItemStack.EMPTY : wanted;
        this.count = count;
        this.reward = reward;
    }

    /** An action about an order that already exists. */
    public static OrderActionPacket of(int action, UUID orderId) {
        return new OrderActionPacket(action, orderId, ItemStack.EMPTY, 0, 0L);
    }

    /** Asking for the board. */
    public static OrderActionPacket list() {
        return new OrderActionPacket(LIST, null, ItemStack.EMPTY, 0, 0L);
    }

    /** Posting a new order. */
    public static OrderActionPacket post(ItemStack wanted, int count, long reward) {
        return new OrderActionPacket(POST, null, wanted, count, reward);
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(action);
        buf.writeBoolean(orderId != null);
        if (orderId != null) {
            buf.writeUUID(orderId);
        }
        buf.writeItem(wanted);
        buf.writeVarInt(count);
        buf.writeLong(reward);
    }

    public static OrderActionPacket decode(FriendlyByteBuf buf) {
        int action = buf.readVarInt();
        UUID orderId = buf.readBoolean() ? buf.readUUID() : null;
        return new OrderActionPacket(action, orderId, buf.readItem(), buf.readVarInt(),
                buf.readLong());
    }

    public static void handle(OrderActionPacket message, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> {
            ServerPlayer sender = context.getSender();
            if (sender == null) {
                return;
            }
            OrderService orders = OrderServices.get(sender);
            OrderResult result = switch (message.action) {
                case POST -> orders.post(sender, message.wanted, message.count, message.reward);
                case ACCEPT -> orders.accept(sender, message.orderId);
                case GIVE_UP -> orders.giveUp(sender, message.orderId);
                case DELIVER -> orders.deliver(sender, message.orderId,
                        OrderService.poolsFor(sender));
                case CANCEL -> orders.cancel(sender, message.orderId);
                default -> OrderResult.SUCCESS;
            };
            if (!result.isSuccess()) {
                sender.sendSystemMessage(Component.translatable(result.translationKey()));
            }
            if (message.action == LIST) {
                // A question, not a change: answered, and nobody else is disturbed.
                OrderDataPacket.send(sender);
                return;
            }
            // Anything that changes the board goes to everybody: anybody may be looking at it from the
            // market's grid, and a board nobody hears about is a board that shows stale orders.
            broadcast();
        });
        context.setPacketHandled(true);
    }

    /** Sends the current board to everyone. */
    private static void broadcast() {
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server
                .ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            OrderDataPacket.send(player);
        }
    }
}
