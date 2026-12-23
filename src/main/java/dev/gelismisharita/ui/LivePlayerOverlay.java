package dev.gelismisharita.ui;

import dev.gelismisharita.poi.ExternalPlayer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Draws other online players fetched from the active WebMap over the world map using Steve head icons. */
final class LivePlayerOverlay {
    private static final int HOVER_RADIUS = 7;
    private static final int HEAD_SIZE = 8;
    private static final int NAME_COLOR = 0xFF4CFF72;

    private record Entry(int x, int y, ExternalPlayer player) {
    }

    private LivePlayerOverlay() {
    }

    static void render(DrawContext context, Screen screen, List<ExternalPlayer> players,
                       int mouseX, int mouseY, PoiOverlay.Blocked blocked) {
        if (players == null || players.isEmpty()) {
            return;
        }
        MapProjection projection = MapProjection.of(screen);
        if (projection == null) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        String selfName = client.player != null ? client.player.getGameProfile().getName() : "";

        List<Entry> visible = new ArrayList<>();
        Entry hovered = null;
        double best = HOVER_RADIUS * HOVER_RADIUS;

        for (ExternalPlayer player : players) {
            if (!selfName.isEmpty() && selfName.equalsIgnoreCase(player.name())) {
                continue;
            }
            double sx = projection.screenX(player.x());
            double sy = projection.screenY(player.z());
            if (sx < 0 || sy < 0 || sx > screen.width || sy > screen.height || blocked.test(sx, sy)) {
                continue;
            }
            Entry entry = new Entry((int) Math.round(sx), (int) Math.round(sy), player);
            visible.add(entry);
            double dist = (sx - mouseX) * (sx - mouseX) + (sy - mouseY) * (sy - mouseY);
            if (dist <= best) {
                best = dist;
                hovered = entry;
            }
        }

        if (visible.isEmpty()) {
            return;
        }

        TextRenderer font = client.textRenderer;
        context.getMatrices().push();
        context.getMatrices().translate(0.0F, 0.0F, 410.0F);

        for (Entry entry : visible) {
            int x = entry.x();
            int y = entry.y();
            int border = entry == hovered ? 0xFFFFFFFF : 0xFF000000;
            PlayerHeadIcon.draw(context, x, y, HEAD_SIZE, border);
            context.drawCenteredTextWithShadow(font, entry.player().name(), x, y + 6, NAME_COLOR);
        }

        if (hovered != null) {
            ExternalPlayer p = hovered.player();
            context.drawTooltip(font, List.of(
                    Text.literal(p.name()),
                    Text.literal("Player"),
                    Text.literal("X: " + (int) Math.floor(p.x())
                            + ", Y: " + (int) Math.floor(p.y())
                            + ", Z: " + (int) Math.floor(p.z()))), mouseX, mouseY);
        }

        context.getMatrices().pop();
    }
}

