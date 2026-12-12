package com.example.globalshop.feature.home.client;

import com.example.globalshop.core.network.ModNetwork;
import com.example.globalshop.feature.home.net.HomeActionPacket;
import com.example.globalshop.feature.home.net.HomeDataPacket;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The homes window: what you have, and the way to one of them.
 *
 * <h2>Two states, one screen</h2>
 * A list, and — once a home has been chosen — a question. The question is drawn over the list rather
 * than in a screen of its own, so that answering "no" leaves the player exactly where they were, and
 * so that the moment of hesitation still shows them what they are choosing between.
 *
 * <h2>The countdown is drawn, not decided</h2>
 * The seconds come from the server, and this screen subtracts the time since the packet arrived. That
 * is the same trick the teleport window uses. Nothing here decides whether the player moved — that
 * answer belongs on the server, where a client cannot lie about it.
 */
public class HomeScreen extends Screen {

    private static final int WIN_W = 300;
    private static final int ROW_H = 22;
    private static final int HEADER_Y = 8;
    /** How far the two row buttons are inset from the right edge, and so where the text must stop. */
    private static final int ROW_BUTTON_INSET = 154;
    /**
     * Room under the last row for the countdown line and the footer button.
     *
     * <p>Reserved whether or not a countdown is running, so the window does not change size while the
     * player is looking at it. The countdown used to be placed from the bottom edge instead, which
     * put it straight through the only home a player had.
     */
    private static final int FOOTER_H = 40;
    /** The gap between the last row and the countdown line. */
    private static final int COUNTDOWN_GAP = 2;
    private static final int FIRST_ROW_Y = 34;
    private static final int C_TITLE = 0xFFFFD54F;
    private static final int C_TEXT = 0xFFEEEEEE;
    private static final int C_DIM = 0xFF9E9E9E;
    private static final int C_PANEL = 0xF0121218;
    private static final int C_OVERLAY = 0xB0000000;
    private static final int C_GOOD = 0xFF7FD07F;

    private HomeDataPacket data;
    private int left;
    private int top;
    private int winH;

    /** When the figures arrived, so the countdown can be drawn counting itself down. */
    private long arrivedAt;

    /** The home the player has been asked about, or null when no question is on screen. */
    private String asking;

    public HomeScreen(HomeDataPacket data) {
        super(Component.translatable("globalshop.home.window"));
        apply(data);
    }

    /** Takes fresh figures without being rebuilt. */
    public void apply(HomeDataPacket fresh) {
        this.data = fresh;
        this.arrivedAt = System.currentTimeMillis();
        if (this.minecraft != null) {
            rebuild();
        }
    }

    @Override
    protected void init() {
        rebuild();
    }

    /** Lays the widgets out for whichever state the screen is in. */
    private void rebuild() {
        clearWidgets();
        winH = FIRST_ROW_Y + Math.max(1, data.homes().size()) * ROW_H + FOOTER_H;
        left = (this.width - WIN_W) / 2;
        top = Math.max(4, (this.height - winH) / 2);

        if (asking != null) {
            // The question. Two buttons in the middle of it, and nothing else to press.
            int centre = left + WIN_W / 2;
            int y = top + winH / 2;
            addRenderableWidget(Button.builder(Component.translatable("globalshop.home.confirm_yes"),
                            b -> answer(true))
                    .bounds(centre - 104, y, 100, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("globalshop.home.confirm_no"),
                            b -> answer(false))
                    .bounds(centre + 4, y, 100, 20).build());
            return;
        }

        for (int i = 0; i < data.homes().size(); i++) {
            HomeDataPacket.Entry home = data.homes().get(i);
            int y = top + FIRST_ROW_Y + i * ROW_H;
            addRenderableWidget(Button.builder(Component.translatable("globalshop.home.travel"),
                            b -> ask(home.name()))
                    .bounds(left + WIN_W - ROW_BUTTON_INSET, y, 70, 18).build());
            addRenderableWidget(Button.builder(Component.translatable("globalshop.home.delete"),
                            b -> send(HomeActionPacket.DELETE, home.name()))
                    .bounds(left + WIN_W - 80, y, 70, 18).build());
        }
        // One button in the footer, not two: setting a home is a command, and a button that
        // duplicates a command is one more thing for a player to have to understand.
        addRenderableWidget(Button.builder(Component.translatable("globalshop.home.close"),
                        b -> onClose())
                .bounds(left + 40, top + winH - 26, WIN_W - 80, 18).build());
    }

    private void ask(String name) {
        asking = name;
        rebuild();
    }

    private void answer(boolean yes) {
        if (yes) {
            send(HomeActionPacket.TRAVEL, asking);
        }
        asking = null;
        rebuild();
    }

    private void send(int action, String name) {
        ModNetwork.sendToServer(new HomeActionPacket(action, name));
    }

    /** Turns the packet's "seconds left" into the seconds left right now. */
    private long live(int secondsAtBuild) {
        long elapsed = (System.currentTimeMillis() - arrivedAt) / 1000L;
        return Math.max(0L, secondsAtBuild - elapsed);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + WIN_W, top + winH, C_PANEL);
        graphics.renderOutline(left, top, WIN_W, winH, 0xFF7A7A7A);
        graphics.drawCenteredString(this.font, this.title, left + WIN_W / 2, top + HEADER_Y, C_TITLE);

        List<HomeDataPacket.Entry> homes = data.homes();
        if (homes.isEmpty()) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("globalshop.home.none"),
                    left + WIN_W / 2, top + FIRST_ROW_Y + 6, C_DIM);
        }
        for (int i = 0; i < homes.size(); i++) {
            HomeDataPacket.Entry home = homes.get(i);
            int y = top + FIRST_ROW_Y + i * ROW_H;
            graphics.drawString(this.font, home.name(), left + 10, y + 5, C_TEXT, false);
            // Clipped to the room left of the buttons. The audit found this by drawing a long
            // position and a button in the same place; without the clip the text wrote through it.
            int nameWidth = this.font.width(home.name());
            int room = (WIN_W - ROW_BUTTON_INSET - 6) - 10 - nameWidth - 8;
            graphics.drawString(this.font,
                    this.font.plainSubstrByWidth(where(home), Math.max(0, room)),
                    left + 10 + nameWidth + 8, y + 5, C_DIM, false);
        }

        if (!data.pendingName().isEmpty()) {
            // Below the rows, where nothing is drawn over anything. The "do not move" warning is in
            // chat instead — it belongs to whoever is travelling, not to this window.
            graphics.drawCenteredString(this.font,
                    Component.translatable("globalshop.home.countdown", data.pendingName(),
                            live(data.secondsLeft())),
                    left + WIN_W / 2,
                    top + FIRST_ROW_Y + homes.size() * ROW_H + COUNTDOWN_GAP, C_GOOD);
        }

        super.render(graphics, mouseX, mouseY, partialTick);

        if (asking != null) {
            graphics.fill(0, 0, this.width, this.height, C_OVERLAY);
            int boxH = 60;
            int boxY = top + winH / 2 - 30;
            graphics.fill(left + 20, boxY, left + WIN_W - 20, boxY + boxH, C_PANEL);
            graphics.renderOutline(left + 20, boxY, WIN_W - 40, boxH, 0xFF7A7A7A);
            graphics.drawCenteredString(this.font,
                    Component.translatable("globalshop.home.confirm_title", asking),
                    left + WIN_W / 2, boxY + 10, C_TITLE);
        }
    }

    /** {@code over: 12 64 -3} — enough to tell two homes in one world apart. */
    private String where(HomeDataPacket.Entry home) {
        String dimension = home.dimension();
        int colon = dimension.indexOf(':');
        if (colon >= 0) {
            dimension = dimension.substring(colon + 1);
        }
        return dimension + "  " + home.x() + " " + home.y() + " " + home.z();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
