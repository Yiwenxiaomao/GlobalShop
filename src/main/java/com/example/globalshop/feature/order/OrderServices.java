package com.example.globalshop.feature.order;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * One order service per running server, the same pattern as every other feature here.
 */
public final class OrderServices {

    private static final Map<MinecraftServer, OrderService> SERVICES = new WeakHashMap<>();

    private OrderServices() {
    }

    public static synchronized OrderService get(MinecraftServer server) {
        return SERVICES.computeIfAbsent(server, OrderService::new);
    }

    public static OrderService get(ServerPlayer player) {
        return get(player.getServer());
    }

    public static synchronized void release(MinecraftServer server) {
        SERVICES.remove(server);
    }
}
