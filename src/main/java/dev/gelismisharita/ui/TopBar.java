package dev.gelismisharita.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.ExternalPlayer;
import dev.gelismisharita.poi.PlayerService;
import dev.gelismisharita.poi.PoiService;
import dev.gelismisharita.state.MapSourceState;
import dev.gelismisharita.state.SyncStatus;
import dev.gelismisharita.tile.TileService;
import dev.gelismisharita.xaero.XaeroBridge;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.registry.RegistryKey;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.world.World;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Slim strip drawn over Xaero's world map. It covers only the top-left area and a small
 * status box, leaving the centered coordinates and the compass visible.
 */
public final class TopBar {
    public static final int HEIGHT = 22;

    private static final int CHIP_Y = 3;
    private static final int CHIP_HEIGHT = 16;
    private static final int BACKGROUND = 0xC0101010;

    private record Chip(int x, int width, String label, String tooltip,
                        boolean selected, boolean enabled, Runnable action) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= CHIP_Y && mouseY < CHIP_Y + CHIP_HEIGHT;
        }
    }

    private final MapSourceState state;
    private final TileService tileService;
    private final PlayerService playerService;
    private final int screenWidth;
    private final ModConfig config;
    private Screen screen;
    private XaeroBridge.View lockedView;
    private final List<Chip> chips = new ArrayList<>();
    private int barRight;
    private int profileOffset;
    private boolean menuMayBeOpen;
    private ScopeKey scope;

    private TopBar(MapSourceState state, TileService tileService, PlayerService playerService,
                   ModConfig config, int screenWidth) {
        this.state = state;
        this.tileService = tileService;
        this.playerService = playerService;
        this.config = config;
        this.screenWidth = screenWidth;
    }

    public static void register(ModConfig config) {
        Path baseCache = FabricLoader.getInstance().getConfigDir().resolve("gelismisharita").resolve("cache");
        PoiService poiService = new PoiService(
                baseCache,
                task -> MinecraftClient.getInstance().execute(task),
                Duration.ofSeconds(5));
        TileService tileService = new TileService(
                baseCache.resolve("tiles"),
                task -> MinecraftClient.getInstance().execute(task),
                Duration.ofSeconds(6),
                config::regionCacheLimit);
        PlayerService playerService = new PlayerService(
                task -> MinecraftClient.getInstance().execute(task),
                Duration.ofSeconds(4));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            tileService.close();
            playerService.close();
        });
        MapSourceState state = new MapSourceState(config, poiService);
        MinimapOverlay.register(config, state, playerService, tileService);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (XaeroBridge.isWorldMap(screen)) {
                new TopBar(state, tileService, playerService, config, width).attach(screen);
            }
        });
    }

    private void attach(Screen screen) {
        this.screen = screen;
        layout();
        for (ClickableWidget widget : Screens.getButtons(screen)) {
            boolean underBar = widget.getX() < barRight;
            boolean underDot = widget.getX() < statusX() + 14 && widget.getX() + widget.getWidth() > statusX();
            if (widget.getY() < HEIGHT && (underBar || underDot)) {
                widget.setY(HEIGHT + 2);
            }
        }

        if (scope != null) {
            state.refresh(scope, false);
        }

        ScreenEvents.beforeRender(screen).register((s, context, mouseX, mouseY, delta) -> {
            if (lockedView != null) {
                XaeroBridge.restoreView(s, lockedView);
                lockedView = null;
            }
        });
        ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) -> {
            if (!Objects.equals(scope, state.currentScope())) {
                layout();
            }
            if (scope != null && config.tileOverlayEnabled()) {
                state.active(scope).ifPresent(activeProfile ->
                        TileOverlay.render(context, s, activeProfile, tileService, config.tileOpacity()));
            }
            if (XaeroBridge.isUiHidden(s)) {
                return;
            }
            if (scope != null) {
                state.refresh(scope, false);
                if (config.livePlayersEnabled()) {
                    state.active(scope).ifPresent(activeProfile -> playerService.poll(scope, activeProfile));
                }
                if (!menuMayBeOpen) {
                    if (!menuMayBeOpen) {
                    WorldMapRegionLayer.render(context, s, state.visibleRegions(scope),
                            state.visiblePois(scope), mouseX, mouseY);
                }
                renderMarkers(context, s, mouseX, mouseY);
                }
            }
            render(context, mouseX, mouseY);
        });
        ScreenMouseEvents.allowMouseClick(screen).register((s, mouseX, mouseY, button) -> {
            boolean allow = XaeroBridge.isUiHidden(s) || !click(mouseX, mouseY, button);
            if (allow) {
                menuMayBeOpen = button == 1;
            }
            return allow;
        });
        ScreenMouseEvents.allowMouseScroll(screen).register((s, mouseX, mouseY, horizontal, vertical) -> {
            boolean allow = XaeroBridge.isUiHidden(s) || !isOverBar(mouseX, mouseY);
            if (allow) {
                menuMayBeOpen = false;
            }
            return allow;
        });
        ScreenKeyboardEvents.allowKeyPress(screen).register((s, key, scancode, modifiers) -> {
            menuMayBeOpen = false;
            return true;
        });
    }

    private void renderMarkers(DrawContext context, Screen s, int mouseX, int mouseY) {
        PoiOverlay.Blocked blocked = (x, y) -> isOverBar(x, y) || isOverWidget(s, x, y);
        PlayerMarker player = config.showPlayerMarker()
                ? PlayerMarker.locate(s, scope.dimensionId(), config.playerMarkerLabel(), blocked)
                : null;
        boolean playerHovered = player != null && player.isHovered(mouseX, mouseY);
        int effectiveMouseX = playerHovered ? -1000 : mouseX;
        int effectiveMouseY = playerHovered ? -1000 : mouseY;

        boolean tilesActive = config.tileOverlayEnabled() && state.active(scope).isPresent();
        if (tilesActive && config.waypointOverlayEnabled()) {
            WaypointOverlay.render(context, s, XaeroBridge.waypoints(scope.dimensionId()),
                    effectiveMouseX, effectiveMouseY, blocked);
        }

        PoiOverlay.render(context, s, state.visiblePois(scope),
                effectiveMouseX, effectiveMouseY, blocked);

        if (config.livePlayersEnabled()) {
            List<ExternalPlayer> livePlayers = state.active(scope)
                    .map(p -> playerService.players(scope, p))
                    .orElse(List.of());
            LivePlayerOverlay.render(context, s, livePlayers,
                    effectiveMouseX, effectiveMouseY, blocked);
        }

        if (player != null) {
            player.render(context, mouseX, mouseY);
        }
    }

    private void selectSource(ScopeKey target, String profileId) {
        lockedView = XaeroBridge.captureView(screen);
        state.select(target, profileId);
        if (lockedView != null) {
            XaeroBridge.restoreView(screen, lockedView);
        }
    }

    private static boolean isOverWidget(Screen screen, double x, double y) {
        for (ClickableWidget widget : Screens.getButtons(screen)) {
            if (widget.visible && x >= widget.getX() && x < widget.getX() + widget.getWidth()
                    && y >= widget.getY() && y < widget.getY() + widget.getHeight()) {
                return true;
            }
        }
        return false;
    }

    private int statusX() {
        return screenWidth - 54;
    }

    private void layout() {
        chips.clear();
        scope = state.currentScope();
        if (scope == null) {
            barRight = 0;
            return;
        }
        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        int limit = Math.max(220, screenWidth / 2 - 70);
        WebMapProfile active = state.active(scope).orElse(null);
        ScopeKey current = this.scope;

        int x = 3;
        x = addChip(x, font.getWidth("Local") + 8, "Local", "Local Archive (Xaero)", active == null, true,
                () -> selectSource(current, null));

        boolean canSwitch = XaeroBridge.canSwitchDimension();
        x = addDimension(x, "O", "Overworld", World.OVERWORLD, scope, canSwitch);
        x = addDimension(x, "N", "Nether", World.NETHER, scope, canSwitch);
        x = addDimension(x, "E", "End", World.END, scope, canSwitch);
        x = addChip(x, font.getWidth("Map") + 8, "Map", "Show live WebMap tiles",
                config.tileOverlayEnabled(), true, () -> {
                    config.setTileOverlayEnabled(!config.tileOverlayEnabled());
                    config.save();
                });
        x = addChip(x, font.getWidth("POI") + 8, "POI", "Show web map markers", state.poiEnabled(), true,
                () -> state.togglePoi(current));
        x = addChip(x, font.getWidth("Plr") + 8, "Plr", "Show live online players",
                config.livePlayersEnabled(), true, () -> {
                    config.setLivePlayersEnabled(!config.livePlayersEnabled());
                    config.save();
                });
        x = addChip(x, font.getWidth("\u2699") + 8, "\u2699", "Web maps and marker settings", false, true,
                () -> MinecraftClient.getInstance().setScreen(new ConfigScreen(screen, config, current)));
        x += 4;

        List<WebMapProfile> profiles = state.profiles(scope);
        int total = 0;
        for (WebMapProfile profile : profiles) {
            total += chipWidth(font, profile.displayName(), 70) + 2;
        }
        boolean paged = x + total > limit;
        if (!paged) {
            profileOffset = 0;
        }
        int end = paged ? limit - 14 : limit;
        for (int i = 0; i < profiles.size(); i++) {
            WebMapProfile profile = profiles.get((profileOffset + i) % profiles.size());
            int width = chipWidth(font, profile.displayName(), 70);
            if (paged) {
                width = Math.min(width, Math.max(24, end - x));
                if (i > 0 && x + width > end) {
                    break;
                }
            }
            x = addChip(x, width, font.trimToWidth(profile.displayName(), width - 8),
                    profile.displayName() + " (" + profile.type() + ")",
                    active != null && active.id().equals(profile.id()), true,
                    () -> selectSource(current, profile.id()));
        }
        if (paged) {
            x = addChip(x, 12, "\u00BB", "More web maps", false, true,
                    () -> profileOffset = (profileOffset + 1) % profiles.size());
        }
        barRight = x + 1;
    }

    private static int chipWidth(TextRenderer font, String label, int max) {
        return Math.min(font.getWidth(label), max) + 8;
    }

    private int addChip(int x, int width, String label, String tooltip,
                        boolean selected, boolean enabled, Runnable action) {
        chips.add(new Chip(x, width, label, tooltip, selected, enabled, action));
        return x + width + 2;
    }

    private int addDimension(int x, String label, String name,
                             RegistryKey<World> dimension,
                             ScopeKey scope, boolean enabled) {
        boolean selected = dimension.getValue().toString().equals(scope.dimensionId());
        return addChip(x, 14, label, name, selected, enabled, () -> XaeroBridge.viewDimension(dimension));
    }

    private boolean isOverBar(double mouseX, double mouseY) {
        boolean inStrip = mouseY >= 0 && mouseY < HEIGHT;
        return inStrip && barRight > 0
                && (mouseX < barRight || (mouseX >= statusX() && mouseX < statusX() + 14));
    }

    private boolean click(double mouseX, double mouseY, int button) {
        if (!isOverBar(mouseX, mouseY)) {
            return false;
        }
        if (button == 0) {
            for (Chip chip : chips) {
                if (chip.enabled() && chip.contains(mouseX, mouseY)) {
                    MinecraftClient.getInstance().getSoundManager()
                            .play(PositionedSoundInstance.master(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    chip.action().run();
                    layout();
                    break;
                }
            }
        }
        return true;
    }

    private void render(DrawContext context, int mouseX, int mouseY) {
        if (barRight == 0) {
            return;
        }
        TextRenderer font = MinecraftClient.getInstance().textRenderer;
        String tooltip = null;
        context.draw();
        context.getMatrices().push();
        try {
            context.getMatrices().translate(0.0F, 0.0F, 500.0F);

            context.fill(0, 0, barRight, HEIGHT, BACKGROUND);
            for (Chip chip : chips) {
                boolean hovered = chip.contains(mouseX, mouseY);
                int fill = chip.selected() ? 0xFF3A6EA5 : hovered && chip.enabled() ? 0xFF505050 : 0xFF2A2A2A;
                context.fill(chip.x(), CHIP_Y, chip.x() + chip.width(), CHIP_Y + CHIP_HEIGHT, fill);
                int textX = chip.x() + (chip.width() - font.getWidth(chip.label())) / 2;
                context.drawText(font, chip.label(), textX, CHIP_Y + 4,
                        chip.enabled() ? 0xFFFFFFFF : 0xFF707070, false);
                if (hovered) {
                    tooltip = chip.tooltip();
                }
            }

            int x = statusX();
            context.fill(x, 0, x + 14, HEIGHT, BACKGROUND);
            SyncStatus status = state.status(scope);
            context.fill(x + 5, 8, x + 9, 14, status.color());
            context.fill(x + 4, 9, x + 10, 13, status.color());
            if (mouseX >= x && mouseX < x + 14 && mouseY >= 0 && mouseY < HEIGHT) {
                tooltip = status.label();
            }

            if (tooltip != null) {
                context.drawTooltip(font, Text.literal(tooltip), mouseX, mouseY + 12);
            }
        } finally {
            context.getMatrices().pop();
            flushAndReset(context);
        }
    }

    /** Flushes this mod's queued geometry so it cannot land in another mod's framebuffer. */
    private static void flushAndReset(DrawContext context) {
        context.draw();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
