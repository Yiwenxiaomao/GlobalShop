package com.example.globalshop.feature.order.client;

import com.example.globalshop.feature.order.net.OrderDataPacket;
import java.util.ArrayList;
import java.util.List;

/**
 * The client's copy of the order board.
 *
 * <p>Kept so the market's grid can draw orders without a board window being open. The market asks for
 * the list when it is built; the answer fills this and nothing else happens.
 */
public final class ClientOrders {

    private static List<OrderDataPacket.Row> rows = List.of();
    private static int remaining;
    private static int mine;

    private ClientOrders() {
    }

    /** Replaces the copy. Called whenever the server sends the board. */
    public static void accept(OrderDataPacket packet) {
        rows = new ArrayList<>(packet.rows());
        remaining = packet.remaining();
        mine = packet.mine();
    }

    public static List<OrderDataPacket.Row> rows() {
        return rows;
    }

    /** How many more this viewer may post. */
    public static int remaining() {
        return remaining;
    }

    /** How many this viewer has posted. */
    public static int mine() {
        return mine;
    }

    /** Forgets everything, for a disconnect. */
    public static void clear() {
        rows = List.of();
        remaining = 0;
        mine = 0;
    }
}
