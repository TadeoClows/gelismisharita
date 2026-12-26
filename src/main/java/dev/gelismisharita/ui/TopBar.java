package dev.gelismisharita.ui;

import dev.gelismisharita.GelismisHaritaClient;
import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.minimap.MinimapProjection;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;

import java.net.URI;

public final class TopBar {

    private static final int BAR_HEIGHT = 12;
    private static final int BAR_COLOR = 0x80000000;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int GAP = 2;

    public void render(DrawContext context, MinimapProjection proj, ModConfig config) {
        if (!proj.visible || !config.showTopBar) return;
        if (isMenuOpen()) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        TextRenderer tr = client.textRenderer;
        if (tr == null) return;

        String text = buildStatusText(config);
        int textWidth = tr.getWidth(text);
        int barWidth = Math.max(textWidth + 8, (int) proj.innerSize);

        int x1 = (int) Math.round(proj.centerX - barWidth / 2.0);
        x1 = Math.max(0, Math.min(x1, client.getWindow().getScaledWidth() - barWidth));
        int y1 = (int) Math.round(proj.centerY - proj.fullSize / 2.0) - BAR_HEIGHT - GAP;
        if (y1 < 0) {
            // Minimap at the top edge: put the bar underneath instead of off screen.
            y1 = (int) Math.round(proj.centerY + proj.fullSize / 2.0) + GAP;
        }
        int x2 = x1 + barWidth;
        int y2 = y1 + BAR_HEIGHT;

        context.fill(x1, y1, x2, y2, BAR_COLOR);
        context.drawCenteredTextWithShadow(tr, text, (x1 + x2) / 2, y1 + 2, TEXT_COLOR);
    }

    private static boolean isMenuOpen() {
        MinecraftClient c = MinecraftClient.getInstance();
        return c != null && c.currentScreen != null;
    }

    /** Profile and host only: a full URL can carry tokens and would show up in screenshots. */
    private static String buildStatusText(ModConfig config) {
        String url = MinimapOverlay.activeBaseUrl;
        if (url == null || url.isEmpty()) {
            return "No web map source - open Web Maps (default key: K)";
        }
        String host = null;
        try {
            host = URI.create(url.replace("{", "").replace("}", "")).getHost();
        } catch (IllegalArgumentException ignored) {
            // shown as "custom source"
        }
        String text = config.activeProfileName + ": " + (host != null ? host : "custom source");
        String problem = GelismisHaritaClient.getTileService().problem();
        return problem == null ? text : text + " (" + problem + ")";
    }
}
