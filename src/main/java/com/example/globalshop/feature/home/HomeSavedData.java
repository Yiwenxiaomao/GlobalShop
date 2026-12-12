package com.example.globalshop.feature.home;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Where each player's homes are.
 *
 * <h2>Identity</h2>
 * Keyed by {@link UUID}, like every other feature here, so renaming a player cannot hand their homes
 * to somebody else and an offline player keeps them.
 *
 * <h2>What a home is</h2>
 * A name, a dimension and an exact position, including which way the player was facing. A home that
 * is a block position would drop the player facing north every time, which is not where they left.
 *
 * <p>The dimension is stored as its resource location rather than as a number, because a number is
 * only meaningful to the version of the game that wrote it.
 */
public class HomeSavedData extends SavedData {

    private static final String DATA_NAME = "globalshop_homes";

    /** One home. Immutable: a home is replaced or removed, never edited in place. */
    public record Home(String name, String dimension, double x, double y, double z,
                       float yaw, float pitch) {

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", name);
            tag.putString("dim", dimension);
            tag.putDouble("x", x);
            tag.putDouble("y", y);
            tag.putDouble("z", z);
            tag.putFloat("yaw", yaw);
            tag.putFloat("pitch", pitch);
            return tag;
        }

        public static Home load(CompoundTag tag) {
            return new Home(tag.getString("name"), tag.getString("dim"), tag.getDouble("x"),
                    tag.getDouble("y"), tag.getDouble("z"), tag.getFloat("yaw"),
                    tag.getFloat("pitch"));
        }
    }

    private final Map<UUID, List<Home>> homes = new HashMap<>();

    /** One player's homes, in the order they were set. Empty rather than null when there are none. */
    public List<Home> homesOf(UUID playerId) {
        return List.copyOf(homes.getOrDefault(playerId, List.of()));
    }

    /** The home with this name, ignoring case, or null. */
    @Nullable
    public Home find(UUID playerId, String name) {
        for (Home home : homes.getOrDefault(playerId, List.of())) {
            if (home.name().equalsIgnoreCase(name)) {
                return home;
            }
        }
        return null;
    }

    public int count(UUID playerId) {
        return homes.getOrDefault(playerId, List.of()).size();
    }

    /** Adds a home, or replaces the one that already has this name. */
    public void put(UUID playerId, Home home) {
        List<Home> list = homes.computeIfAbsent(playerId, id -> new ArrayList<>());
        list.removeIf(existing -> existing.name().equalsIgnoreCase(home.name()));
        list.add(home);
        setDirty();
    }

    /** @return whether a home was removed. */
    public boolean remove(UUID playerId, String name) {
        List<Home> list = homes.get(playerId);
        if (list == null) {
            return false;
        }
        boolean removed = list.removeIf(home -> home.name().equalsIgnoreCase(name));
        if (removed) {
            if (list.isEmpty()) {
                homes.remove(playerId);
            }
            setDirty();
        }
        return removed;
    }

    /**
     * Forgets a player's homes.
     *
     * <p>For an operator putting right a mistake, and for the self-test: the file is saved, so
     * without this a second run of the suite would start with the first run's homes.
     */
    public void clear(UUID playerId) {
        if (homes.remove(playerId) != null) {
            setDirty();
        }
    }

    /** Every player with homes, for a diagnostic. */
    public Map<UUID, List<Home>> all() {
        return homes;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        CompoundTag stored = new CompoundTag();
        for (Map.Entry<UUID, List<Home>> entry : homes.entrySet()) {
            ListTag list = new ListTag();
            for (Home home : entry.getValue()) {
                list.add(home.save());
            }
            stored.put(entry.getKey().toString(), list);
        }
        tag.put("homes", stored);
        return tag;
    }

    public static HomeSavedData load(CompoundTag tag) {
        HomeSavedData data = new HomeSavedData();
        CompoundTag stored = tag.getCompound("homes");
        for (String key : stored.getAllKeys()) {
            try {
                UUID playerId = UUID.fromString(key);
                ListTag list = stored.getList(key, CompoundTag.TAG_COMPOUND);
                List<Home> homes = new ArrayList<>(list.size());
                for (int i = 0; i < list.size(); i++) {
                    Home home = Home.load(list.getCompound(i));
                    // A home with no name or no dimension could not be travelled to, so it is
                    // dropped rather than kept as an entry that always fails.
                    if (!home.name().isBlank() && !home.dimension().isBlank()) {
                        homes.add(home);
                    }
                }
                if (!homes.isEmpty()) {
                    data.homes.put(playerId, homes);
                }
            } catch (IllegalArgumentException notAUuid) {
                // One damaged entry is dropped rather than the whole file.
            }
        }
        return data;
    }

    public static HomeSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(HomeSavedData::load, HomeSavedData::new, DATA_NAME);
    }
}
