package com.example.globalshop.feature.home;

import com.example.globalshop.Config;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;

/**
 * Homes: setting them, listing them, and travelling to one.
 *
 * <h2>The countdown is decided here, not on the client</h2>
 * A player asks to travel, and five seconds later they arrive — unless they moved. Whether they moved
 * is a question about a position, and a client that wanted to travel while running could simply say it
 * had stood still. So the countdown lives on this side, and the window only draws the seconds it is
 * told about.
 *
 * <h2>What counts as moving</h2>
 * More than {@link #CANCEL_DISTANCE} blocks from where the countdown started. A tolerance rather than
 * an exact comparison, because a player standing still is not always reported at exactly the same
 * coordinates twice — and because a rule that cancels when you flinch is a rule nobody can use.
 */
public class HomeService {

    /** How far a player may drift during the countdown before it is cancelled, in blocks. */
    public static final double CANCEL_DISTANCE = 0.5D;

    /** The most characters a home's name may have. */
    public static final int MAX_NAME_LENGTH = 16;

    /** A teleport waiting for its countdown, with everything needed to decide about it. */
    public record Pending(String name, ResourceKey<Level> dimension, double x, double y, double z,
                          float yaw, float pitch, double fromX, double fromY, double fromZ,
                          long dueAtTick) {
    }

    private final MinecraftServer server;
    private final Map<UUID, Pending> pending = new HashMap<>();

    public HomeService(MinecraftServer server) {
        this.server = server;
    }

    private HomeSavedData data() {
        return HomeSavedData.get(server);
    }

    public int maxHomes() {
        return Config.homeMaxCount();
    }

    public int countdownTicks() {
        return Config.homeTeleportSeconds() * 20;
    }

    // ------------------------------------------------------------------
    // Setting and removing
    // ------------------------------------------------------------------

    /**
     * Sets a home where the player is standing, or moves an existing one of the same name.
     *
     * <p>Replacing by name is what makes this usable from a command with no arguments: the first
     * {@code /sethome} names itself, and a later one with the same name moves it rather than refusing.
     */
    public HomeResult setHome(ServerPlayer player, String requestedName) {
        HomeSavedData data = data();
        // Declared outside the lock: the name is needed after it, for the confirmation.
        String name = requestedName == null ? "" : requestedName.trim();
        synchronized (data) {
            if (name.isEmpty()) {
                name = nextFreeName(data, player.getUUID());
            }
            HomeResult valid = validateName(name);
            if (valid != null) {
                send(player, valid, name);
                return valid;
            }
            boolean replacing = data.find(player.getUUID(), name) != null;
            if (!replacing && data.count(player.getUUID()) >= maxHomes()) {
                send(player, HomeResult.TOO_MANY_HOMES, name);
                return HomeResult.TOO_MANY_HOMES;
            }
            data.put(player.getUUID(), new HomeSavedData.Home(name,
                    player.level().dimension().location().toString(),
                    player.getX(), player.getY(), player.getZ(), player.getYRot(),
                    player.getXRot()));
        }
        // Setting a home said nothing at all before, because the helper returns early on success.
        player.sendSystemMessage(Component.translatable("globalshop.home.set", name));
        return HomeResult.SUCCESS;
    }

    /** Removes a home by name. */
    public HomeResult deleteHome(ServerPlayer player, String name) {
        HomeSavedData data = data();
        boolean removed;
        synchronized (data) {
            removed = data.remove(player.getUUID(), name);
        }
        HomeResult result = removed ? HomeResult.SUCCESS : HomeResult.HOME_NOT_FOUND;
        send(player, result, name);
        return result;
    }

    /** @return null when the name is acceptable, or the reason it is not. */
    private HomeResult validateName(String name) {
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            return HomeResult.INVALID_NAME;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            // Letters, digits, underscore and dash: what a command argument will accept, and what a
            // name has any business being.
            if (!Character.isLetterOrDigit(c) && c != '_' && c != '-') {
                return HomeResult.INVALID_NAME;
            }
        }
        return null;
    }

    /**
     * The first {@code 1}, {@code 2}… that is not taken, for a command with no argument.
     *
     * <p>Bare numbers rather than {@code home1}: a player who set three homes by standing in three
     * places has homes called 1, 2 and 3, and typing {@code /home 2} is what that looks like. The word
     * was never doing any work — the command is already called home.
     */
    private String nextFreeName(HomeSavedData data, UUID playerId) {
        for (int i = 1; i <= maxHomes() + 1; i++) {
            String candidate = Integer.toString(i);
            if (data.find(playerId, candidate) == null) {
                return candidate;
            }
        }
        return Integer.toString(maxHomes() + 1);
    }

    /** Every home this player has, in the order they were set. */
    public List<HomeSavedData.Home> homesOf(UUID playerId) {
        HomeSavedData data = data();
        synchronized (data) {
            return data.homesOf(playerId);
        }
    }

    // ------------------------------------------------------------------
    // Travelling
    // ------------------------------------------------------------------

    /**
     * Starts the countdown.
     *
     * <p>Nothing is moved here. The player is told how long it will take, and the countdown is judged
     * on the tick — see {@link #tickAt}.
     */
    public HomeResult beginTeleport(ServerPlayer player, String name) {
        HomeSavedData data = data();
        HomeSavedData.Home home;
        synchronized (data) {
            if (data.count(player.getUUID()) == 0) {
                return HomeResult.NO_HOMES;
            }
            home = data.find(player.getUUID(), name);
        }
        if (home == null) {
            return HomeResult.HOME_NOT_FOUND;
        }
        ResourceKey<Level> dimension = dimensionOf(home.dimension());
        if (dimension == null || server.getLevel(dimension) == null) {
            // The world is not loaded, so there is nowhere to arrive. Refused before the countdown
            // rather than after it, so a player is not made to wait for a failure.
            return HomeResult.DIMENSION_MISSING;
        }
        if (pending.containsKey(player.getUUID())) {
            return HomeResult.ALREADY_PENDING;
        }
        pending.put(player.getUUID(), new Pending(home.name(), dimension, home.x(), home.y(),
                home.z(), home.yaw(), home.pitch(), player.getX(), player.getY(), player.getZ(),
                server.getTickCount() + countdownTicks()));
        say(player, Component.translatable("globalshop.home.count_start", home.name()));
        // Said here rather than only drawn in the window: a player travelling by command has no
        // window, and this is the one thing they need to know before it is too late.
        say(player, Component.translatable("globalshop.home.countdown_hint"));
        player.playNotifySound(SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 0.7F, 1.2F);
        return HomeResult.SUCCESS;
    }

    /** Cancels a countdown, whatever the reason. */
    public void cancel(UUID playerId) {
        pending.remove(playerId);
    }

    /** @return the countdown this player is waiting on, or null. */
    public Pending pendingOf(UUID playerId) {
        return pending.get(playerId);
    }

    /** How many seconds are left, rounded up, or 0 when there is no countdown. */
    public int secondsLeft(UUID playerId) {
        Pending waiting = pending.get(playerId);
        if (waiting == null) {
            return 0;
        }
        long left = waiting.dueAtTick() - server.getTickCount();
        return left <= 0 ? 0 : (int) ((left + 19) / 20);
    }

    /** Runs the countdown for every player, on the server tick. */
    public void tick() {
        tickAt(server.getTickCount());
    }

    /**
     * The countdown, as of a given tick.
     *
     * <p>Takes the tick rather than reading it, so a test can drive the whole thing without waiting
     * five real seconds — the same seam the bank's interest needed, and for the same reason.
     */
    public void tickAt(long tickCount) {
        if (pending.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Pending> entry : List.copyOf(pending.entrySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                // They logged out while waiting. Nothing to cancel out loud, and they will not be
                // teleported by a countdown they can no longer see.
                pending.remove(entry.getKey());
                continue;
            }
            Pending waiting = entry.getValue();
            double moved = Math.sqrt(player.distanceToSqr(waiting.fromX(), waiting.fromY(),
                    waiting.fromZ()));
            if (moved > CANCEL_DISTANCE) {
                pending.remove(entry.getKey());
                say(player, Component.translatable("globalshop.home.moved_cancelled",
                        waiting.name()));
                player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS,
                        0.7F, 0.8F);
                continue;
            }
            long left = waiting.dueAtTick() - tickCount;
            if (left > 0L && left % 20L == 0L) {
                // No state to keep: a whole second is a tick count divisible by twenty, and the tick
                // is the only thing that needs to know. A server that skips a tick skips a number,
                // which is a fair price for not carrying a second map keyed the same way.
                say(player, Component.translatable("globalshop.home.count_number", left / 20L));
                player.playNotifySound(SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS,
                        0.5F, 1.6F);
            }
            if (tickCount >= waiting.dueAtTick()) {
                pending.remove(entry.getKey());
                arrive(player, waiting);
            }
        }
    }

    /** Puts the player at the home, or says why it could not. */
    private void arrive(ServerPlayer player, Pending waiting) {
        ServerLevel level = server.getLevel(waiting.dimension());
        if (level == null) {
            player.sendSystemMessage(Component.translatable(
                    HomeResult.DIMENSION_MISSING.translationKey()));
            return;
        }
        BlockPos pos = BlockPos.containing(waiting.x(), waiting.y(), waiting.z());
        if (!level.isInWorldBounds(pos)) {
            player.sendSystemMessage(Component.translatable(
                    HomeResult.POSITION_INVALID.translationKey()));
            return;
        }
        player.teleportTo(level, waiting.x(), waiting.y(), waiting.z(), waiting.yaw(),
                waiting.pitch());
        say(player, Component.translatable("globalshop.home.arrived", waiting.name()));
        player.playNotifySound(SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.PLAYERS,
                0.8F, 1.0F);
    }

    /** The dimension key for a stored resource location, or null when it cannot be read. */
    public static ResourceKey<Level> dimensionOf(String stored) {
        try {
            ResourceLocation location = ResourceLocation.tryParse(stored);
            return location == null ? null
                    : ResourceKey.create(Registries.DIMENSION, location);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    /**
     * Says something to the player, in the colour this feature uses for all of it.
     *
     * <p>One colour for the whole journey — the start, each second, the arrival and the cancellation.
     * A countdown that changed colour partway through would read as two different things happening.
     */
    private void say(ServerPlayer player, Component message) {
        player.sendSystemMessage(message.copy().withStyle(ChatFormatting.AQUA));
    }

    /** Tells the player what happened, for the results that carry a name. */
    private void send(ServerPlayer player, HomeResult result, String name) {
        if (result.isSuccess()) {
            return;
        }
        player.sendSystemMessage(Component.translatable(result.translationKey(), name));
    }

    /** Drops a player's countdown, for a logout or a shutdown. */
    public void forgetPlayer(UUID playerId) {
        pending.remove(playerId);
    }

    /**
     * Forgets everything.
     *
     * <p>For the self-test, which must not leave a countdown running into the next run.
     */
    public void clear() {
        pending.clear();
    }
}
