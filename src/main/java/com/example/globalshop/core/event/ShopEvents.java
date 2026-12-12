package com.example.globalshop.core.event;

import com.example.globalshop.Config;
import com.example.globalshop.GlobalShop;
import com.example.globalshop.core.command.MoneyCommand;
import com.example.globalshop.core.command.ServerShopCommand;
import com.example.globalshop.core.command.ShopCommand;
import com.example.globalshop.api.economy.EconomyServices;
import com.example.globalshop.core.servershop.ServerShopService;
import com.example.globalshop.core.servershop.ServerShopServices;
import com.example.globalshop.core.market.ShopService;
import com.example.globalshop.core.market.ShopServices;
import com.example.globalshop.test.SelfTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import com.example.globalshop.feature.bank.BankServices;
import com.example.globalshop.feature.pvp.PvpServices;
import com.example.globalshop.feature.teleport.TeleportServices;
import com.example.globalshop.feature.title.TitleServices;
import com.example.globalshop.api.feature.net.FeaturePlacesDataPacket;
import com.example.globalshop.core.social.SocialService;
import com.example.globalshop.core.social.SocialServices;

/**
 * Server-side wiring: commands, first-login account creation, mailbox delivery and
 * lifecycle cleanup.
 *
 * <p>Everything here is server-only. Registered on the Forge event bus, which only
 * fires server events for these types, so a client never runs this code in a way
 * that could touch authoritative data.
 */
public final class ShopEvents {

    /** Set {@code -Dglobalshop.selftest=true} to run the built-in checks and stop the server. */
    public static final String SELFTEST_PROPERTY = "globalshop.selftest";

    private ShopEvents() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        MoneyCommand.register(event.getDispatcher());
        com.example.globalshop.core.command.HomeCommand.register(event.getDispatcher());
        // The build context is Forge's registry view; the item argument type needs it to
        // resolve what an operator types, so it has to reach the server shop's subtree too.
        ShopCommand.register(event.getDispatcher(), event.getBuildContext());
    }

    /**
     * Creates the account on first sight and hands over anything owed.
     *
     * <p>{@code ensureAccount} never re-applies the starting balance to an account
     * that already exists, so logging in repeatedly cannot farm money.
     */
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        // Which of page two's places have been claimed. Sent here because registration happens
        // during mod setup, long before any player exists: by the time somebody logs in the list is
        // final, and one send is simpler than a reply to the window's own open action.
        if (event.getEntity() instanceof ServerPlayer player) {
            com.example.globalshop.api.feature.net.FeaturePlacesDataPacket.send(player);
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        EconomyServices.get(server).ensureAccount(
                player.getUUID(), player.getGameProfile().getName(), Config.initialBalance());

        int delivered = ShopServices.get(server).deliverMail(player);
        if (delivered > 0) {
            player.sendSystemMessage(Component.translatable("globalshop.command.claimed", delivered));
        }

        // What sold while they were away, with the amount after the shop's commission. This is
        // the sign-in half of the notification: an online seller is told the moment a sale
        // happens, and everyone else is told here.
        ShopServices.get(server).deliverNotices(player);

        // Private messages that arrived while they were away. The notice names where to read them:
        // a message the player cannot find is the same as one that was never delivered. Announced
        // once per message, so logging in five times does not mean being told five times.
        com.example.globalshop.core.social.SocialService social =
                com.example.globalshop.core.social.SocialServices.get(server);
        social.announceOnLogin(player);

        // An offer only exists while its window is open, and closing the window hands the item back.
        // If the server stopped before that could happen, this is where it finds its way home.
        social.withdrawAll(player);

        // VIP is bought by the period. A member whose time ran out while they were away is charged
        // again here if they asked for it — or told why not, if they can no longer afford it.
        ShopServices.get(server).renewDueVips();
    }

    /** How often the auto-renew sweep runs, in ticks. Five minutes. */
    private static final int RENEW_CHECK_TICKS = 20 * 60 * 5;

    private static int renewTickCounter;

    /**
     * Sweeps for lapsed auto-renewing memberships while the server runs.
     *
     * <p>Without this, a member who stayed logged in across their lapse would quietly drop to the
     * ordinary listing limit and only find out by counting their lots.
     */
    @SubscribeEvent
    public static void onServerTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END) {
            return;
        }
        // Before the counter: the rest of this handler runs once every five minutes, and a home
        // countdown is five seconds long. Behind that gate it would never finish.
        MinecraftServer current = net.minecraftforge.server.ServerLifecycleHooks
                .getCurrentServer();
        if (current != null) {
            com.example.globalshop.feature.home.HomeServices.get(current).tick();
        }

        if (++renewTickCounter < RENEW_CHECK_TICKS) {
            return;
        }
        // Orders that nobody took are taken down and their rewards returned. On this sweep rather than
        // one of its own: five minutes of granularity on a day-long limit is nothing, and one timer is
        // easier to reason about than two.
        net.minecraft.server.MinecraftServer ticking = net.minecraftforge.server
                .ServerLifecycleHooks.getCurrentServer();
        if (ticking != null) {
            int expired = com.example.globalshop.feature.order.OrderServices.get(ticking)
                    .expireDue(System.currentTimeMillis());
            if (expired > 0) {
                com.example.globalshop.GlobalShop.LOGGER.info(
                        "globalshop: {} order(s) expired and their rewards returned", expired);
            }
        }
        renewTickCounter = 0;
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            ShopServices.get(server).renewDueVips();
            // Deposit and loan interest, on the same cadence. Whole days are what get paid, so a few
            // minutes of delay costs nothing and this way it happens whether or not anybody is
            // looking at the window — which is the point of interest.
            com.example.globalshop.feature.bank.BankService bank =
                    com.example.globalshop.feature.bank.BankServices.get(server);
            bank.accrueAll();
            // And say so, so an open bank window shows the interest that was just paid. The client
            // updates a window that is open and ignores this otherwise, so it costs nothing for the
            // players who are not looking.
            for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
                com.example.globalshop.core.network.ModNetwork.sendToPlayer(viewer,
                        com.example.globalshop.feature.bank.net.BankDataPacket.refresh(bank, viewer));
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server != null) {
            // Drop the anti-flood throttle state for a player who is gone.
            ShopServices.get(server).forget(player.getUUID());
            // And any teleport request they were on either end of, so nobody is left waiting on
            // somebody who has logged out for a request that can no longer be carried out.
            com.example.globalshop.feature.teleport.TeleportServices.get(server)
                    .forgetPlayer(player.getUUID());
            // And end any duel they were in, so the other side is not stuck in one with somebody
            // who is no longer there.
            com.example.globalshop.feature.pvp.PvpServices.get(server).forgetPlayer(player.getUUID());
            // And hand back every order they had taken. An acceptance lasts as long as the acceptor
            // is here; a player who has logged out has accepted nothing, and an order held forever by
            // somebody who is not coming back is a frozen reward nobody can ever earn.
            int released = com.example.globalshop.feature.order.OrderServices.get(server)
                    .releaseAllHeldBy(player.getUUID());
            if (released > 0) {
                com.example.globalshop.GlobalShop.LOGGER.info(
                        "globalshop: released {} order(s) held by {}", released,
                        player.getGameProfile().getName());
            }
        }
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();

        // Applies the server shop's time settings and stocks the built-in lines on a fresh
        // save. Done before the self test so the test sees the same state a real server would.
        ServerShopService serverShop = ServerShopServices.get(server);
        serverShop.onServerStarted();
        GlobalShop.LOGGER.info("globalshop: server shop loaded with {} product(s), daily recycle limit {}",
                serverShop.size(), serverShop.dailyLimit());

        if (Boolean.getBoolean(SELFTEST_PROPERTY)) {
            GlobalShop.LOGGER.info("globalshop: running self test because -D{}=true", SELFTEST_PROPERTY);
            CommandSourceStack source = server.createCommandSourceStack();
            int failures = SelfTest.run(source);
            GlobalShop.LOGGER.info("globalshop: self test finished with {} failure(s); stopping server", failures);
            server.halt(false);
        } else {
            ShopService.MarketSummary summary = ShopServices.get(server).summary();
            GlobalShop.LOGGER.info("globalshop: market loaded with {} listing(s) and {} log entr(ies)",
                    summary.listings(), summary.logEntries());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        MinecraftServer server = event.getServer();
        // Drop the per-server caches so nothing survives into the next world load.
        ShopServices.release(server);
        ServerShopServices.release(server);
        com.example.globalshop.feature.title.TitleServices.release(server);
        com.example.globalshop.feature.teleport.TeleportServices.release(server);
        com.example.globalshop.feature.pvp.PvpServices.release(server);
        com.example.globalshop.feature.bank.BankServices.release(server);
        com.example.globalshop.feature.home.HomeServices.release(server);
        EconomyServices.release(server);
    }

    /**
     * Stops players hurting each other unless they are duelling.
     *
     * <p>This is what "PvP is off by default" means in practice: not a label, but damage that does not
     * happen. Only player against player is touched — everything else in the world is left alone —
     * and a server that wants ordinary PvP back can turn {@code pvpRequiresDuel} off, after which
     * this always allows the hit.
     */
    @SubscribeEvent
    public static void onLivingAttack(net.minecraftforge.event.entity.living.LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        if (!(event.getSource().getEntity() instanceof ServerPlayer attacker)) {
            return;
        }
        if (!com.example.globalshop.feature.pvp.PvpServices.get(victim)
                .damageAllowed(attacker.getUUID(), victim.getUUID())) {
            event.setCanceled(true);
        }
    }

    /** Settles a duel: the player who died pays their share of the stake, and the duel ends. */
    @SubscribeEvent
    public static void onLivingDeath(net.minecraftforge.event.entity.living.LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer loser) {
            com.example.globalshop.feature.pvp.PvpServices.get(loser).settleDeath(loser);
        }
    }

    /**
     * Puts a player's custom title in front of their name, in brackets.
     *
     * <p>Hooked on the display name rather than by rewriting chat text. The display name is what
     * already names a player in chat, in the tab list and everywhere else, so one hook covers all of
     * them and there is no chat formatting to get wrong.
     *
     * <p>Fires on both sides, so it is guarded to the server: the client has no title book, and the
     * title it renders arrives in the name the server sent.
     */
    @SubscribeEvent
    public static void onNameFormat(PlayerEvent.NameFormat event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        event.setDisplayname(com.example.globalshop.feature.title.TitleServices.get(player)
                .decorate(player, event.getDisplayname()));
    }
}
