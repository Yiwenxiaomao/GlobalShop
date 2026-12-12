package com.example.globalshop.feature.order;

import com.example.globalshop.api.economy.EconomyService;
import com.example.globalshop.api.economy.EconomyServices;
import com.example.globalshop.api.economy.TransactionResult;
import com.example.globalshop.core.market.ContainerPool;
import com.example.globalshop.core.market.ItemPool;
import com.example.globalshop.core.market.ItemStacks;
import com.example.globalshop.feature.order.OrderSavedData.Order;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Buy orders: somebody wants an item badly enough to pay for it up front.
 *
 * <h2>The money is frozen, not promised</h2>
 * Posting an order takes the reward out of the poster's wallet immediately, with the economy's own
 * {@code removeBalance}. It is not a flag on the order and not a note that they owe it: it is gone
 * from the balance they can see and spend. Delivery pays the acceptor with {@code addBalance}. Nothing
 * in between has to remember to be careful, because there is no moment at which the poster could
 * spend the same money twice.
 *
 * <h2>An acceptance lasts as long as the acceptor is online</h2>
 * A player who logs out has accepted nothing, so their acceptances are released when they leave. The
 * alternative — an order held forever by somebody who is never coming back — is a frozen reward that
 * nobody can ever earn and a poster who can never get their money back either. They may also give up
 * by hand, which does the same thing on purpose.
 *
 * <h2>Delivery, or nothing</h2>
 * The whole amount in one go. The item check is the market's own escrow helper, which takes nothing at
 * all rather than part of what it was asked for when the inventory is short — so a delivery cannot
 * half-happen, and the reward cannot be paid for goods that were never handed over.
 *
 * <h2>Lock order</h2>
 * This service takes its own data lock and then the economy's, which is the same direction the bank
 * uses. Nothing inside the economy can call the order board, so the pair cannot deadlock.
 */
public class OrderService {

    /** How many orders one player may have open at once. */
    public static final int MAX_OPEN_PER_PLAYER = 8;

    private final MinecraftServer server;

    public OrderService(MinecraftServer server) {
        this.server = server;
    }

    private OrderSavedData data() {
        return OrderSavedData.get(server);
    }

    private EconomyService economy() {
        return EconomyServices.get(server);
    }

    // ------------------------------------------------------------------
    // Posting
    // ------------------------------------------------------------------

    /**
     * Posts an order for {@code wanted} × {@code count}, freezing {@code reward} out of the wallet.
     *
     * <p>The wallet is charged first and the order written second. If the charge fails there is nothing
     * to write; if it succeeds, writing an entry cannot fail. The other order would leave a moment in
     * which an order existed with no money behind it.
     *
     * @param wanted a copy of the item the poster is asking for; only its identity is used
     */
    public OrderResult post(ServerPlayer poster, ItemStack wanted, int count, long reward) {
        if (wanted.isEmpty()) {
            return OrderResult.INVALID_ITEM;
        }
        if (count <= 0 || count > 64 * 1024) {
            return OrderResult.INVALID_COUNT;
        }
        if (reward <= 0L) {
            return OrderResult.INVALID_REWARD;
        }
        OrderSavedData data = data();
        synchronized (data) {
            if (data.countBy(poster.getUUID()) >= MAX_OPEN_PER_PLAYER) {
                return OrderResult.TOO_MANY_ORDERS;
            }
        }
        // Charged outside the lock: the economy has its own, and holding this one across a call into
        // it is how the bank was made to wait on the market in an earlier version of this mod.
        TransactionResult paid = economy().removeBalance(poster.getUUID(), reward);
        if (!paid.isSuccess()) {
            return paid == TransactionResult.INSUFFICIENT_FUNDS
                    ? OrderResult.INSUFFICIENT_FUNDS : OrderResult.INVALID_REWARD;
        }
        synchronized (data) {
            long now = System.currentTimeMillis();
            data.put(new Order(UUID.randomUUID(), poster.getUUID(),
                    poster.getGameProfile().getName(), wanted, count, reward, now,
                    OrderSavedData.expiryMillis() <= 0L ? 0L
                            : now + OrderSavedData.expiryMillis()));
        }
        return OrderResult.SUCCESS;
    }

    /** Every order, newest last. */
    public List<Order> orders() {
        OrderSavedData data = data();
        synchronized (data) {
            return data.all();
        }
    }

    /** How many this player may still post. */
    public int remainingFor(UUID poster) {
        OrderSavedData data = data();
        synchronized (data) {
            return Math.max(0, MAX_OPEN_PER_PLAYER - data.countBy(poster));
        }
    }

    // ------------------------------------------------------------------
    // Accepting, giving up, cancelling
    // ------------------------------------------------------------------

    /** Takes an open order. */
    public OrderResult accept(ServerPlayer taker, UUID orderId) {
        OrderSavedData data = data();
        synchronized (data) {
            Order order = data.find(orderId);
            if (order == null) {
                return OrderResult.ORDER_NOT_FOUND;
            }
            if (order.poster().equals(taker.getUUID())) {
                return OrderResult.OWN_ORDER;
            }
            if (!order.isOpen()) {
                return OrderResult.ALREADY_TAKEN;
            }
            order.accept(taker.getUUID(), taker.getGameProfile().getName());
            data.markDirty();
        }
        return OrderResult.SUCCESS;
    }

    /** Gives an order back, either by the acceptor or because they left. */
    public OrderResult giveUp(ServerPlayer taker, UUID orderId) {
        OrderSavedData data = data();
        synchronized (data) {
            Order order = data.find(orderId);
            if (order == null) {
                return OrderResult.ORDER_NOT_FOUND;
            }
            if (order.isOpen()) {
                return OrderResult.NOT_TAKEN;
            }
            if (!order.isAcceptedBy(taker.getUUID())) {
                return OrderResult.NOT_YOURS;
            }
            order.release();
            data.markDirty();
        }
        return OrderResult.SUCCESS;
    }

    /**
     * Refunds an order nobody is holding.
     *
     * <p>Refused while somebody is holding it, because the reward is not the poster's to take back
     * while another player is working on it. The acceptor logging out returns it to open, and then it
     * can be cancelled.
     */
    public OrderResult cancel(ServerPlayer poster, UUID orderId) {
        OrderSavedData data = data();
        Order order;
        synchronized (data) {
            order = data.find(orderId);
            if (order == null) {
                return OrderResult.ORDER_NOT_FOUND;
            }
            if (!order.poster().equals(poster.getUUID())) {
                return OrderResult.NOT_YOURS;
            }
            if (!order.isOpen()) {
                return OrderResult.ALREADY_TAKEN;
            }
            if (!data.remove(orderId)) {
                return OrderResult.ORDER_NOT_FOUND;
            }
        }
        // Outside the lock, for the same reason posting is: the economy takes its own.
        TransactionResult refunded = economy().addBalance(poster.getUUID(), order.reward());
        if (!refunded.isSuccess()) {
            // Nothing else has happened to the order, so putting it back is the honest repair: a
            // cancellation that failed to refund must not also destroy the record of what is owed.
            synchronized (data) {
                data.put(order);
            }
            return OrderResult.INVALID_REWARD;
        }
        return OrderResult.SUCCESS;
    }

    // ------------------------------------------------------------------
    // Delivering
    // ------------------------------------------------------------------

    /**
     * Hands over the goods and takes the reward.
     *
     * <p>The items are taken from the pools first, and the money is paid second. The escrow helper
     * either takes the whole amount or nothing at all, so by the time the reward moves, the goods have
     * already changed hands and the payment cannot fail.
     *
     * @param pools where the goods are taken from, in priority order — the market's own pools, so a
     *              delivery can never reach the armour slots
     */
    public OrderResult deliver(ServerPlayer taker, UUID orderId, List<ItemPool> pools) {
        OrderSavedData data = data();
        Order order;
        synchronized (data) {
            order = data.find(orderId);
            if (order == null) {
                return OrderResult.ORDER_NOT_FOUND;
            }
            if (order.isOpen()) {
                return OrderResult.NOT_TAKEN;
            }
            if (!order.isAcceptedBy(taker.getUUID())) {
                return OrderResult.NOT_YOURS;
            }
            if (!ItemStacks.escrow(order.wanted(), order.count(), pools)) {
                return OrderResult.NOT_ENOUGH_ITEMS;
            }
            data.remove(orderId);
        }
        economy().addBalance(taker.getUUID(), order.reward());
        return OrderResult.SUCCESS;
    }

    /** The pools a delivery draws from: the player's own inventory, armour and offhand excluded. */
    public static List<ItemPool> poolsFor(ServerPlayer player) {
        return List.of(new ContainerPool(player.getInventory()));
    }

    // ------------------------------------------------------------------
    // Leaving
    // ------------------------------------------------------------------

    /**
     * Releases everything this player was holding.
     *
     * <p>Called when they log out. An acceptance is a claim on work while its holder is here; when they
     * are not, the order goes back to the board for somebody who is.
     *
     * @return how many orders were released
     */
    public int releaseAllHeldBy(UUID playerId) {
        OrderSavedData data = data();
        synchronized (data) {
            List<Order> held = data.acceptedBy(playerId);
            for (Order order : held) {
                order.release();
            }
            if (!held.isEmpty()) {
                data.markDirty();
            }
            return held.size();
        }
    }

    /**
     * Takes down every order that has run out of time, and pays the poster back.
     *
     * <p>Runs on the same five-minute sweep as the VIP renewal. The refund is by id, so a poster who is
     * offline is paid the moment they next look — and the money never sits in a state where no wallet
     * holds it and no order is offering it.
     *
     * @param now the wall clock, passed in so a test does not have to wait a day
     * @return how many orders were taken down
     */
    public int expireDue(long now) {
        OrderSavedData data = data();
        List<Order> due = new java.util.ArrayList<>();
        synchronized (data) {
            for (Order order : data.all()) {
                if (order.hasExpired(now)) {
                    due.add(order);
                }
            }
            for (Order order : due) {
                data.remove(order.id());
            }
        }
        for (Order order : due) {
            // Outside the lock: the economy takes its own, and this is the direction the bank uses.
            economy().addBalance(order.poster(), order.reward());
        }
        return due.size();
    }

    /** How many orders are due to expire, without touching them. */
    public int countDue(long now) {
        OrderSavedData data = data();
        int due = 0;
        synchronized (data) {
            for (Order order : data.all()) {
                if (order.hasExpired(now)) {
                    due++;
                }
            }
        }
        return due;
    }

    /**
     * Forgets every order.
     *
     * <p>For the self-test. It does not refund: a test that clears the board is responsible for the
     * money it froze, and a helper that quietly invented balances would hide exactly the mistakes it
     * exists to catch.
     */
    public void clear() {
        OrderSavedData data = data();
        synchronized (data) {
            data.clear();
        }
    }
}
