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
import java.util.Locale;

/** Profile list, independent minimap settings, WebMap tile overlay, territory borders and markers. */
final class ConfigScreen extends Screen {
    private static final int ROW = 22;
    private static final int LIST_TOP = 212;
    private static final float[] OPACITY_STEPS = {0.50f, 0.70f, 0.85f, 1.00f};
    private static final int[] MINIMAP_SIZE_STEPS = {104, 132, 168};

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

        // Row 1 (y=20)
        addButton(left, 20, 148, "Player marker: " + onOff(config.showPlayerMarker()), () -> {
            config.setShowPlayerMarker(!config.showPlayerMarker());
            saveAndRebuild();
        });
        addButton(left + 152, 20, 148, "POI overlay: " + onOff(config.externalPoiEnabled()), () -> {
            config.setExternalPoiEnabled(!config.externalPoiEnabled());
            saveAndRebuild();
        });

        // Row 2 (y=43)
        TextFieldWidget label = new TextFieldWidget(textRenderer, left + 90, 44, 210, 18, Text.literal("Marker label"));
        label.setMaxLength(32);
        label.setText(config.playerMarkerLabel());
        label.setChangedListener(config::setPlayerMarkerLabel);
        addDrawableChild(label);

        // Row 3 (y=66)
        addButton(left, 66, 148, "Tile overlay: " + onOff(config.tileOverlayEnabled()), () -> {
            config.setTileOverlayEnabled(!config.tileOverlayEnabled());
            saveAndRebuild();
        });
        int opacityPercent = Math.round(config.tileOpacity() * 100.0f);
        addButton(left + 152, 66, 148, "Tile opacity: " + opacityPercent + "%", () -> {
            config.setTileOpacity(nextOpacity(config.tileOpacity()));
            saveAndRebuild();
        });

        // Row 4 (y=89)
        addButton(left, 89, 148, "Territory borders: " + onOff(config.regionsEnabled()), () -> {
            config.setRegionsEnabled(!config.regionsEnabled());
            saveAndRebuild();
        });
        addButton(left + 152, 89, 148, "Territory fill: " + onOff(config.regionFillEnabled()), () -> {
            config.setRegionFillEnabled(!config.regionFillEnabled());
            saveAndRebuild();
        });

        // Row 5 (y=112)
        addButton(left, 112, 148, "Crisp waypoints: " + onOff(config.waypointOverlayEnabled()), () -> {
            config.setWaypointOverlayEnabled(!config.waypointOverlayEnabled());
            saveAndRebuild();
        });
        addButton(left + 152, 112, 148, "Live players: " + onOff(config.livePlayersEnabled()), () -> {
            config.setLivePlayersEnabled(!config.livePlayersEnabled());
            saveAndRebuild();
        });

        // Row 6 (y=135) - Independent Minimap toggle & corner
        addButton(left, 135, 148, "Minimap: " + onOff(config.minimapOverlayEnabled()), () -> {
            config.setMinimapOverlayEnabled(!config.minimapOverlayEnabled());
            saveAndRebuild();
        });
        addButton(left + 152, 135, 148, "Corner: " + config.minimapCorner().label(), () -> {
            config.setMinimapCorner(config.minimapCorner().next());
            saveAndRebuild();
        });

        // Row 7 (y=158) - Minimap size & zoom
        addButton(left, 158, 148, "Minimap size: " + config.minimapSize() + "px", () -> {
            config.setMinimapSize(nextMinimapSize(config.minimapSize()));
            saveAndRebuild();
        });
        String zoomStr = String.format(Locale.ROOT, "%.2fx", config.minimapZoom());
        addButton(left + 152, 158, 148, "Minimap zoom: " + zoomStr, () -> {
            config.cycleMinimapZoom();
            saveAndRebuild();
        });

        // Row 8 (y=181) - Minimap rotate & labels
        addButton(left, 181, 148, "Minimap rotate: " + onOff(config.minimapRotate()), () -> {
            config.setMinimapRotate(!config.minimapRotate());
            saveAndRebuild();
        });
        addButton(left + 152, 181, 148, "Minimap labels: " + onOff(config.minimapLabelsEnabled()), () -> {
            config.setMinimapLabelsEnabled(!config.minimapLabelsEnabled());
            saveAndRebuild();
        });

        List<WebMapProfile> profiles = config.allProfiles();
        int perPage = Math.max(1, (height - LIST_TOP - 34) / ROW);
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

        int bottom = height - 26;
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

    private static int nextMinimapSize(int current) {
        for (int step : MINIMAP_SIZE_STEPS) {
            if (step > current + 4) {
                return step;
            }
        }
        return MINIMAP_SIZE_STEPS[0];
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
        context.drawCenteredTextWithShadow(textRenderer, heading, width / 2, 7, saveFailed ? 0xFFFF6666 : 0xFFFFFFFF);
        context.drawTextWithShadow(textRenderer, "Marker label", left, 49, 0xFFAAAAAA);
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
