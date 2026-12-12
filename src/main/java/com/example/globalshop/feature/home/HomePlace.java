package com.example.globalshop.feature.home;

import com.example.globalshop.api.feature.FeaturePlace;
import com.example.globalshop.api.feature.FeaturePlaces;
import com.example.globalshop.feature.home.net.HomeDataPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The homes claim page two's first place.
 *
 * <h2>Why this file exists at all</h2>
 * The place registry is part of the API, and until now nothing in GlobalShop's own code used it — the
 * only callers were an example in a comment and the self-test. A feature that registers itself is also
 * the proof that the API works: if this ever stops compiling, the api package has changed in a way
 * that would break somebody else's addon.
 *
 * <p>Registering here rather than from the API side keeps the dependency pointing the right way: the
 * feature knows about the api, and the api knows about nothing.
 */
public final class HomePlace {

    /** Page two's first place: top-left of the grid. */
    public static final int INDEX = 0;

    private HomePlace() {
    }

    /** Called once, during mod setup, on both sides, before anybody can log in. */
    public static void register() {
        boolean claimed = FeaturePlaces.register(INDEX, new FeaturePlace() {
            @Override
            public Component title() {
                return Component.translatable("globalshop.home.place");
            }

            @Override
            public ItemStack icon() {
                return new ItemStack(Items.RED_BED);
            }

            @Override
            public void use(ServerPlayer player) {
                // The reply opens the window: this is a player asking to see it, not a window
                // being told its numbers changed.
                HomeDataPacket.send(player);
            }
        });
        if (!claimed) {
            // Only reachable if something else took index 0 before us, which would be an addon
            // registering during the same setup. Said out loud rather than swallowed: a home button
            // that silently is not there is hard to diagnose.
            com.example.globalshop.GlobalShop.LOGGER.warn(
                    "globalshop: page two's first place was already taken; the homes window will"
                            + " not be reachable from the column");
        }
    }
}
