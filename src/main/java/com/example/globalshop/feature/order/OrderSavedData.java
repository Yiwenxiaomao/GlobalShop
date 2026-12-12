package com.example.globalshop.feature.order;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Every buy order on the server: somebody wants an item, and has put money aside for it.
 *
 * <h2>The money is not here, and that is deliberate</h2>
 * The reward in this file is a <em>record</em> of what was frozen, not the money itself. The money was
 * removed from the poster's wallet when the order was posted, using the economy's own
 * {@code removeBalance}, so the balance a player sees is already short of it. Keeping a second copy of
 * a balance in a SavedData is how two numbers that should be equal stop being equal.
 *
 * <h2>Who has accepted is persisted, and cleared on logout</h2>
 * An acceptance only means anything while the acceptor is online — a player who logs out has accepted
 * nothing. It is stored rather than kept in memory so that a server restart does not silently hand the
 * order back while the player is still standing there, and it is cleared when they leave.
 */
public class OrderSavedData extends SavedData {

    private static final String DATA_NAME = "globalshop_orders";

    /** One order. Mutable in exactly two places: who accepted it, and nothing else. */
    public static final class Order {

        private final UUID id;
        private final UUID poster;
        private final String posterName;
        /** The item wanted, as a single clean copy: the identity the escape matches against. */
        private final ItemStack wanted;
        private final int count;
        private final long reward;
        private final long postedAt;
        /** When this order stops being offered, in epoch milliseconds. */
        private final long expiresAt;
        @Nullable
        private UUID acceptedBy;
        @Nullable
        private String acceptedName;

        public Order(UUID id, UUID poster, String posterName, ItemStack wanted, int count,
                     long reward, long postedAt, long expiresAt) {
            this.id = id;
            this.poster = poster;
            this.posterName = posterName;
            this.wanted = wanted.copyWithCount(1);
            this.count = count;
            this.reward = reward;
            this.postedAt = postedAt;
            this.expiresAt = expiresAt;
        }

        public UUID id() {
            return id;
        }

        public UUID poster() {
            return poster;
        }

        public String posterName() {
            return posterName;
        }

        /** A copy: the caller may not mutate what the order is holding. */
        public ItemStack wanted() {
            return wanted.copy();
        }

        public int count() {
            return count;
        }

        public long reward() {
            return reward;
        }

        public long postedAt() {
            return postedAt;
        }

        /** When this order stops being offered, in epoch milliseconds. */
        public long expiresAt() {
            return expiresAt;
        }

        /** Whether this order has run out of time. A taken one never has. */
        public boolean hasExpired(long now) {
            return isOpen() && expiresAt > 0L && now >= expiresAt;
        }

        @Nullable
        public UUID acceptedBy() {
            return acceptedBy;
        }

        @Nullable
        public String acceptedName() {
            return acceptedName;
        }

        public boolean isOpen() {
            return acceptedBy == null;
        }

        public boolean isAcceptedBy(UUID playerId) {
            return acceptedBy != null && acceptedBy.equals(playerId);
        }

        public void accept(UUID playerId, String playerName) {
            this.acceptedBy = playerId;
            this.acceptedName = playerName;
        }

        public void release() {
            this.acceptedBy = null;
            this.acceptedName = null;
        }
    }

    private final Map<UUID, Order> orders = new LinkedHashMap<>();

    /** Every order, newest last. */
    public List<Order> all() {
        return List.copyOf(orders.values());
    }

    /** How many orders this player has posted. */
    public int countBy(UUID poster) {
        int total = 0;
        for (Order order : orders.values()) {
            if (order.poster().equals(poster)) {
                total++;
            }
        }
        return total;
    }

    /** Every order somebody is currently holding, for a logout. */
    public List<Order> acceptedBy(UUID playerId) {
        List<Order> held = new ArrayList<>();
        for (Order order : orders.values()) {
            if (order.isAcceptedBy(playerId)) {
                held.add(order);
            }
        }
        return held;
    }

    @Nullable
    public Order find(UUID id) {
        return orders.get(id);
    }

    public void put(Order order) {
        orders.put(order.id(), order);
        setDirty();
    }

    public boolean remove(UUID id) {
        if (orders.remove(id) != null) {
            setDirty();
            return true;
        }
        return false;
    }

    public void markDirty() {
        setDirty();
    }

    public int size() {
        return orders.size();
    }

    /**
     * Forgets every order.
     *
     * <p>For the self-test: the file is saved, so without this a second run would start with the first
     * run's orders — and with the money those orders froze still frozen.
     */
    public void clear() {
        if (!orders.isEmpty()) {
            orders.clear();
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Order order : orders.values()) {
            CompoundTag one = new CompoundTag();
            one.putUUID("id", order.id());
            one.putUUID("poster", order.poster());
            one.putString("posterName", order.posterName());
            one.put("wanted", order.wanted().save(new CompoundTag()));
            one.putInt("count", order.count());
            one.putLong("reward", order.reward());
            one.putLong("postedAt", order.postedAt());
            one.putLong("expiresAt", order.expiresAt());
            if (order.acceptedBy() != null) {
                one.putUUID("acceptedBy", order.acceptedBy());
                one.putString("acceptedName", order.acceptedName() == null ? "" : order.acceptedName());
            }
            list.add(one);
        }
        tag.put("orders", list);
        return tag;
    }

    /** How long an order is offered, from the config. Zero means it never runs out. */
    public static long expiryMillis() {
        return com.example.globalshop.Config.orderExpiryHours() * 3_600_000L;
    }

    public static OrderSavedData load(CompoundTag tag) {
        OrderSavedData data = new OrderSavedData();
        ListTag list = tag.getList("orders", CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag one = list.getCompound(i);
            // An order with no id, no poster or nothing it wants could never be delivered or
            // cancelled, so it is dropped rather than kept as an entry that always fails.
            if (!one.hasUUID("id") || !one.hasUUID("poster") || !one.contains("wanted")) {
                continue;
            }
            ItemStack wanted = ItemStack.of(one.getCompound("wanted"));
            if (wanted.isEmpty() || one.getInt("count") <= 0) {
                continue;
            }
            // An order written before expiry existed has no stamp. It is given one from when it was
            // posted rather than read as zero, which would have meant "never" and left it on the board
            // for good — the exact thing this feature is for.
            long postedAt = one.getLong("postedAt");
            long expiresAt = one.contains("expiresAt") ? one.getLong("expiresAt")
                    : postedAt + expiryMillis();
            Order order = new Order(one.getUUID("id"), one.getUUID("poster"),
                    one.getString("posterName"), wanted, one.getInt("count"), one.getLong("reward"),
                    postedAt, expiresAt);
            if (one.hasUUID("acceptedBy")) {
                order.accept(one.getUUID("acceptedBy"), one.getString("acceptedName"));
            }
            data.orders.put(order.id(), order);
        }
        return data;
    }

    public static OrderSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(OrderSavedData::load, OrderSavedData::new, DATA_NAME);
    }
}
