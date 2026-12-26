package dev.gelismisharita;

import dev.gelismisharita.config.ConfigMigrator;
import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ProfileManager;
import dev.gelismisharita.input.KeyBindings;
import dev.gelismisharita.poi.PoiStore;
import dev.gelismisharita.screen.WebMapScreen;
import dev.gelismisharita.tile.ProviderRegistry;
import dev.gelismisharita.tile.TileService;
import dev.gelismisharita.ui.MapProjection;
import dev.gelismisharita.ui.MinimapOverlay;
import dev.gelismisharita.ui.WorldMapRegionLayer;
import dev.gelismisharita.xaero.XaeroBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

public final class GelismisHaritaClient implements ClientModInitializer {

    public static final String MOD_ID = "gelismisharita";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static boolean xaeroMiniMapPresent;
    private static boolean xaeroWorldMapPresent;
    private static boolean xaeroFairPlay;

    private static final long ERROR_LOG_INTERVAL_MILLIS = 10_000L;
    private static long lastRenderErrorMillis;

    private static volatile ModConfig config;
    private static volatile TileService tileService;
    private static volatile PoiStore poiStore;
    private static ProfileManager profileManager;

    private static MinimapOverlay minimapOverlay;
    private static WorldMapRegionLayer worldMapRegionLayer;

    @Override
    public void onInitializeClient() {
        xaeroFairPlay = FabricLoader.getInstance().isModLoaded("xaerominimapfair");
        xaeroMiniMapPresent = xaeroFairPlay
                || FabricLoader.getInstance().isModLoaded("xaerominimap");
        xaeroWorldMapPresent = FabricLoader.getInstance().isModLoaded("xaeroworldmap");

        ConfigMigrator.migrateOnDisk(FabricLoader.getInstance().getConfigDir());
        getConfig();
        getPoiStore();

        ProviderRegistry.logRegisteredSummary();
        KeyBindings.register();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            KeyBinding kb = KeyBindings.toggleMinimap();
            if (kb != null && client.player != null && client.world != null) {
                ModConfig cfg = getConfig();
                boolean toggled = false;
                while (kb.wasPressed()) {
                    cfg.minimapOverlayVisible = !cfg.minimapOverlayVisible;
                    toggled = true;
                }
                if (toggled) {
                    LOGGER.info("[{}] Minimap overlay toggled: {}", MOD_ID,
                            cfg.minimapOverlayVisible ? "ON" : "OFF");
                    try {
                        ModConfig.save(FabricLoader.getInstance().getConfigDir(), cfg);
                    } catch (IOException e) {
                        LOGGER.error("[{}] Failed to persist minimap toggle state", MOD_ID, e);
                    }
                }
            }

            KeyBinding open = KeyBindings.openSwitcher();
            while (open != null && open.wasPressed()) {
                if (client.currentScreen == null && client.player != null) {
                    client.setScreen(new WebMapScreen(null));
                }
            }

            TileService svc = tileService;
            if (svc != null) {
                svc.tick();
            }

            PoiStore store = poiStore;
            if (store != null) {
                store.flushIfDirty();
            }
        });

        minimapOverlay = new MinimapOverlay();
        HudRenderCallback.EVENT.register((drawContext, renderTickCounter) -> {
            try {
                float tickDelta = renderTickCounter.getTickDelta(true);
                minimapOverlay.render(drawContext, tickDelta);
            } catch (Throwable t) {
                logRenderError("Minimap overlay render failed", t);
            }
        });

        worldMapRegionLayer = new WorldMapRegionLayer();
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            // Exact class (or subclass): a "GuiMap" prefix also matches unrelated Xaero screens.
            if (XaeroBridge.isGuiMap(screen)) {
                Text label = Text.translatable("screen.gelismisharita.switcher.button");
                var buttons = Screens.getButtons(screen);
                // Init runs again on resize and on return from the switcher.
                buttons.removeIf(w -> label.equals(w.getMessage()));
                buttons.add(ButtonWidget.builder(label,
                                b -> client.setScreen(new WebMapScreen(screen)))
                        .dimensions(scaledWidth / 2 - 40, scaledHeight - 46, 80, 20)
                        .build());
                ScreenEvents.afterRender(screen).register(
                        (s, drawContext, mouseX, mouseY, tickDelta) -> {
                            try {
                                ModConfig cfg = getConfig();
                                if (cfg == null || !cfg.worldMapGridVisible) return;
                                MapProjection proj = MapProjection.probe();
                                if (proj == null) return;
                                worldMapRegionLayer.render(drawContext, proj);
                            } catch (Throwable t) {
                                logRenderError("GuiMap region overlay render failed", t);
                            }
                        });
            }
        });

        // May fire off the client thread, and TileService is client-thread only.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            TileService svc = tileService;
            if (svc != null) {
                svc.reset();
            }
            PoiStore store = poiStore;
            if (store != null) {
                store.flushIfDirty();
            }
        }));

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            PoiStore store = poiStore;
            if (store != null) {
                store.close();
            }
            TileService svc = tileService;
            if (svc != null) {
                svc.close();
            }
        });

        LOGGER.info(
                "[{}] client entrypoint ready (Xaero MiniMap present={}, Xaero WorldMap present={})",
                MOD_ID, xaeroMiniMapPresent, xaeroWorldMapPresent
        );
    }

    public static ModConfig getConfig() {
        ModConfig c = config;
        if (c == null) {
            synchronized (GelismisHaritaClient.class) {
                c = config;
                if (c == null) {
                    c = ModConfig.load(FabricLoader.getInstance().getConfigDir());
                    config = c;
                }
            }
        }
        return c;
    }

    /** Client thread only. */
    public static ProfileManager profiles() {
        if (profileManager == null) {
            profileManager = new ProfileManager(getConfig(), FabricLoader.getInstance().getConfigDir(),
                    () -> {
                        TileService svc = tileService;
                        if (svc != null) {
                            svc.reset();
                        }
                    });
        }
        return profileManager;
    }

    public static TileService getTileService() {
        TileService s = tileService;
        if (s == null) {
            synchronized (GelismisHaritaClient.class) {
                s = tileService;
                if (s == null) {
                    s = new TileService(
                            FabricLoader.getInstance().getConfigDir()
                                    .resolve("gelismisharita")
                                    .resolve("cache"));
                    tileService = s;
                }
            }
        }
        return s;
    }

    public static PoiStore getPoiStore() {
        PoiStore s = poiStore;
        if (s == null) {
            synchronized (GelismisHaritaClient.class) {
                s = poiStore;
                if (s == null) {
                    s = new PoiStore(
                            FabricLoader.getInstance().getConfigDir()
                                    .resolve("gelismisharita")
                                    .resolve("pois.json"));
                    poiStore = s;
                }
            }
        }
        return s;
    }

    private static void logRenderError(String what, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastRenderErrorMillis >= ERROR_LOG_INTERVAL_MILLIS) {
            lastRenderErrorMillis = now;
            LOGGER.error("[{}] {}", MOD_ID, what, t);
        }
    }

    public static boolean isXaeroFairPlay() {
        return xaeroFairPlay;
    }

    public static boolean isXaeroMiniMapPresent() {
        return xaeroMiniMapPresent;
    }

    public static boolean isXaeroWorldMapPresent() {
        return xaeroWorldMapPresent;
    }
}
