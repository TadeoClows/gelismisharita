package dev.gelismisharita.ui;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Profile list, WebMap tile overlay and marker settings. */
final class ConfigScreen extends Screen {
    private static final int ROW = 22;
    private static final int LIST_TOP = 168;
    private static final double[] SIZE_STEPS = {0.8, 0.85, 0.91, 0.95, 1.0, 1.05, 1.1};
    private static final float[] OPACITY_STEPS = {0.50f, 0.70f, 0.85f, 1.00f};
    private static final double[] ZOOM_STEPS = {0.5, 0.67, 0.8, 1.0, 1.25, 1.5, 2.0};

    private final Screen parent;
    private final ModConfig config;
    private final ScopeKey scope;
    private final List<WebMapProfile> visibleRows = new ArrayList<>();
    private int page;
    private String pendingDelete;
    private boolean saveFailed;

    ConfigScreen(Screen parent, ModConfig config, ScopeKey scope) {
        super(Text.literal("Gelismis Harita"));
        this.parent = parent;
        this.config = config;
        this.scope = scope;
    }

    @Override
    protected void init() {
        int left = width / 2 - 150;
        addButton(left, 22, 148, "Player marker: " + onOff(config.showPlayerMarker()), () -> {
            config.setShowPlayerMarker(!config.showPlayerMarker());
            saveAndRebuild();
        });
        addButton(left + 152, 22, 148, "POI overlay: " + onOff(config.externalPoiEnabled()), () -> {
            config.setExternalPoiEnabled(!config.externalPoiEnabled());
            saveAndRebuild();
        });

        TextFieldWidget label = new TextFieldWidget(textRenderer, left + 90, 46, 210, 18, Text.literal("Marker label"));
        label.setMaxLength(32);
        label.setText(config.playerMarkerLabel());
        label.setChangedListener(config::setPlayerMarkerLabel);
        addDrawableChild(label);

        addButton(left, 70, 148, "Tile overlay: " + onOff(config.tileOverlayEnabled()), () -> {
            config.setTileOverlayEnabled(!config.tileOverlayEnabled());
            saveAndRebuild();
        });
        int opacityPercent = Math.round(config.tileOpacity() * 100.0f);
        addButton(left + 152, 70, 148, "Tile opacity: " + opacityPercent + "%", () -> {
            config.setTileOpacity(nextOpacity(config.tileOpacity()));
            saveAndRebuild();
        });

        addButton(left, 94, 148, "Crisp waypoints: " + onOff(config.waypointOverlayEnabled()), () -> {
            config.setWaypointOverlayEnabled(!config.waypointOverlayEnabled());
            saveAndRebuild();
        });
        addButton(left + 152, 94, 148, "Live players: " + onOff(config.livePlayersEnabled()), () -> {
            config.setLivePlayersEnabled(!config.livePlayersEnabled());
            saveAndRebuild();
        });

        addButton(left, 118, 148, "Minimap overlay: " + onOff(config.minimapOverlayEnabled()), () -> {
            config.setMinimapOverlayEnabled(!config.minimapOverlayEnabled());
            saveAndRebuild();
        });
        addButton(left + 152, 118, 148, "Minimap follow: " + onOff(config.followPlayerOnMinimap()), () -> {
            config.setFollowPlayerOnMinimap(!config.followPlayerOnMinimap());
            saveAndRebuild();
        });

        addButton(left, 142, 72, "Areas " + onOff(config.regionOverlayEnabled()), () -> {
            config.setRegionOverlayEnabled(!config.regionOverlayEnabled());
            saveAndRebuild();
        });
        addButton(left + 76, 142, 72, "Tiles " + onOff(config.minimapTilesEnabled()), () -> {
            config.setMinimapTilesEnabled(!config.minimapTilesEnabled());
            saveAndRebuild();
        });
        addButton(left + 152, 142, 72, "Zoom " + config.minimapZoomCorrection(), () -> {
            config.setMinimapZoomCorrection(nextStep(ZOOM_STEPS, config.minimapZoomCorrection()));
            saveAndRebuild();
        });
        addButton(left + 228, 142, 72, "Size " + config.minimapSizeCorrection(), () -> {
            config.setMinimapSizeCorrection(nextStep(SIZE_STEPS, config.minimapSizeCorrection()));
            saveAndRebuild();
        });

        List<WebMapProfile> profiles = config.allProfiles();
        int perPage = Math.max(1, (height - LIST_TOP - 36) / ROW);
        int pages = Math.max(1, (profiles.size() + perPage - 1) / perPage);
        page = Math.min(page, pages - 1);
        visibleRows.clear();

        for (int i = page * perPage; i < Math.min(profiles.size(), (page + 1) * perPage); i++) {
            WebMapProfile profile = profiles.get(i);
            int y = LIST_TOP + visibleRows.size() * ROW;
            visibleRows.add(profile);
            addButton(left + 178, y, 34, onOff(!profile.disabled()), () -> {
                config.setProfileDisabled(profile.id(), !profile.disabled());
                saveAndRebuild();
            });
            addButton(left + 214, y, 40, "Edit",
                    () -> client.setScreen(new ProfileEditScreen(this, config, profile, scope)));
            boolean confirming = profile.id().equals(pendingDelete);
            addButton(left + 256, y, 44, confirming ? "Sure?" : "Del", () -> {
                if (confirming) {
                    config.removeProfile(profile.id());
                    pendingDelete = null;
                    saveAndRebuild();
                } else {
                    pendingDelete = profile.id();
                    clearAndInit();
                }
            });
        }

        int bottom = height - 28;
        addButton(left, bottom, 100, "Add profile",
                () -> client.setScreen(new ProfileEditScreen(this, config, null, scope)));
        if (pages > 1) {
            addButton(left + 104, bottom, 20, "<", () -> {
                page = (page + pages - 1) % pages;
                clearAndInit();
            });
            addButton(left + 128, bottom, 20, ">", () -> {
                page = (page + 1) % pages;
                clearAndInit();
            });
        }
        addButton(left + 200, bottom, 100, "Done", this::close);
    }

    private static float nextOpacity(float current) {
        for (float step : OPACITY_STEPS) {
            if (step > current + 0.01f) {
                return step;
            }
        }
        return OPACITY_STEPS[0];
    }

    private static double nextStep(double[] steps, double current) {
        for (double step : steps) {
            if (step > current + 0.01) {
                return step;
            }
        }
        return steps[0];
    }

    private void addButton(int x, int y, int buttonWidth, String text, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(text), button -> action.run())
                .dimensions(x, y, buttonWidth, 20)
                .build());
    }

    private static String onOff(boolean value) {
        return value ? "ON" : "OFF";
    }

    private void saveAndRebuild() {
        saveFailed = !config.save();
        clearAndInit();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 150;
        Text heading = saveFailed ? Text.literal("Could not save config, see the log") : title;
        context.drawCenteredTextWithShadow(textRenderer, heading, width / 2, 8, saveFailed ? 0xFFFF6666 : 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, "Marker label", left, 51, 0xFFAAAAAA);
        for (int i = 0; i < visibleRows.size(); i++) {
            WebMapProfile p = visibleRows.get(i);
            String providerTag = p.type() != null ? p.type().name() : "?";
            String line = "[" + providerTag + "] " + p.displayName() + " | " + p.dimensionId();
            context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(line, 174),
                    left, LIST_TOP + i * ROW + 6, p.isValid() ? 0xFFFFFFFF : 0xFFFF6666);
        }
    }

    @Override
    public void removed() {
        config.save();
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }
}
