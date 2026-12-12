package com.example.globalshop.feature.home;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * One home service per running server, the same pattern as every other feature here.
 */
public final class HomeServices {

    private static final Map<MinecraftServer, HomeService> SERVICES = new WeakHashMap<>();

    private HomeServices() {
    }

    public static synchronized HomeService get(MinecraftServer server) {
        return SERVICES.computeIfAbsent(server, HomeService::new);
    }

    public static HomeService get(ServerPlayer player) {
        return get(player.getServer());
    }

    public static synchronized void release(MinecraftServer server) {
        SERVICES.remove(server);
    }
}
