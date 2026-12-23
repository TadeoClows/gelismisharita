package dev.gelismisharita.ui;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ProfileForm;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.poi.WebMapProvider;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Adds or edits one web map profile with separate WebMap URL, provider, mapId and dimension fields. */
final class ProfileEditScreen extends Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final HttpClient TEST_HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final String[] LABELS = {
            "Profile Name",
            "Provider",
            "WebMap URL",
            "Server Address",
            "Dimension ID",
            "Remote Map ID"
    };
    private static final int TOP = 26;
    private static final int ROW = 24;

    private final Screen parent;
    private final ModConfig config;
    private final ScopeKey currentScope;
    private final String id;
    private final boolean disabled;
    private final String[] values = {"", "", "", "", "minecraft:overworld", ""};
    private WebMapProfile.Type type = WebMapProfile.Type.BLUEMAP;
    private String statusMessage = "";
    private int statusColor = 0xFFFF6666;
    private boolean testing;

    ProfileEditScreen(Screen parent, ModConfig config, WebMapProfile profile, ScopeKey scope) {
        super(Text.literal(profile == null ? "Add WebMap Profile" : "Edit WebMap Profile"));
        this.parent = parent;
        this.config = config;
        this.currentScope = scope;
        this.id = profile == null ? null : profile.id();
        this.disabled = profile != null && profile.disabled();
        if (profile != null) {
            type = profile.type() == null ? type : profile.type();
            values[0] = text(profile.displayName());
            values[2] = text(profile.baseUrl());
            values[3] = text(profile.serverKey());
            values[4] = text(profile.dimensionId());
            values[5] = text(profile.remoteMapId());
        } else if (scope != null) {
            values[0] = "WebMap (" + scope.serverKey() + ")";
            values[3] = scope.serverKey();
            values[4] = scope.dimensionId();
        }
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    @Override
    protected void init() {
        int left = width / 2 - 150;
        for (int i = 0; i < LABELS.length; i++) {
            int index = i;
            int y = TOP + i * ROW;
            if (i == 1) {
                addDrawableChild(ButtonWidget.builder(Text.literal(providerLabel(type)), button -> {
                    WebMapProfile.Type[] types = WebMapProfile.Type.values();
                    type = types[(type.ordinal() + 1) % types.length];
                    button.setMessage(Text.literal(providerLabel(type)));
                }).dimensions(left + 95, y, 205, 20).build());
                continue;
            }
            TextFieldWidget field = new TextFieldWidget(textRenderer, left + 95, y, 205, 18,
                    Text.literal(LABELS[i]));
            field.setMaxLength(512);
            field.setText(values[i]);
            if (i == 2) {
                field.setPlaceholder(Text.literal("http://map.example.com:8123"));
            } else if (i == 5) {
                field.setPlaceholder(Text.literal("optional (e.g. world)"));
            }
            field.setChangedListener(value -> values[index] = value);
            addDrawableChild(field);
        }

        int bottom = TOP + LABELS.length * ROW + 18;
        addDrawableChild(ButtonWidget.builder(Text.literal("Test URL"), button -> testConnection())
                .dimensions(left, bottom, 90, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Save"), button -> save())
                .dimensions(left + 95, bottom, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), button -> close())
                .dimensions(left + 200, bottom, 100, 20).build());
    }

    private static String providerLabel(WebMapProfile.Type provider) {
        return switch (provider) {
            case BLUEMAP -> "BlueMap (bluemap)";
            case DYNMAP -> "Dynmap (dynmap)";
            case SQUAREMAP -> "Squaremap (squaremap)";
        };
    }

    private void testConnection() {
        if (testing) {
            return;
        }
        WebMapProfile candidate;
        try {
            candidate = ProfileForm.build(id, values[0].isBlank() ? "Test" : values[0], type,
                    values[2], values[3].isBlank() ? "localhost" : values[3], values[4], values[5], disabled);
        } catch (IllegalArgumentException e) {
            statusColor = 0xFFFF6666;
            statusMessage = e.getMessage();
            return;
        }

        testing = true;
        statusColor = 0xFFFFD040;
        statusMessage = "Testing connection...";

        URI probeUri = WebMapProvider.of(candidate.type()).markersUri(candidate);
        HttpRequest request = HttpRequest.newBuilder(probeUri)
                .timeout(Duration.ofSeconds(4))
                .header("User-Agent", "gelismisharita")
                .GET()
                .build();

        TEST_HTTP.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .orTimeout(6, TimeUnit.SECONDS)
                .whenComplete((response, error) -> MinecraftClient.getInstance().execute(() -> {
                    testing = false;
                    if (error != null) {
                        Throwable cause = error.getCause() != null ? error.getCause() : error;
                        LOGGER.warn("WebMap connection test failed for {}: {}", probeUri, cause.toString());
                        statusColor = 0xFFFF6666;
                        statusMessage = "Connection failed: " + cause.getClass().getSimpleName();
                    } else if (response.statusCode() == 200) {
                        statusColor = 0xFF55DD55;
                        statusMessage = "OK (HTTP 200) - Endpoint reachable";
                    } else {
                        LOGGER.warn("WebMap connection test returned HTTP {} for {}", response.statusCode(), probeUri);
                        statusColor = 0xFFFF6666;
                        statusMessage = "HTTP " + response.statusCode() + " (Check URL / Map ID)";
                    }
                }));
    }

    private void save() {
        WebMapProfile saved;
        try {
            saved = ProfileForm.build(id, values[0], type, values[2], values[3],
                    values[4], values[5], disabled);
            config.putProfile(saved);
            if (id == null && !saved.disabled() && currentScope != null
                    && saved.belongsTo(currentScope) && config.activeProfile(currentScope).isEmpty()) {
                config.setActiveProfile(currentScope, saved.id());
            }
        } catch (IllegalArgumentException e) {
            statusColor = 0xFFFF6666;
            statusMessage = e.getMessage();
            return;
        }
        if (config.save()) {
            close();
        } else {
            statusColor = 0xFFFF6666;
            statusMessage = "Could not save config, see the log";
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int left = width / 2 - 150;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF);
        for (int i = 0; i < LABELS.length; i++) {
            context.drawTextWithShadow(textRenderer, LABELS[i], left, TOP + i * ROW + 6, 0xFFAAAAAA);
        }
        if (!statusMessage.isEmpty()) {
            context.drawCenteredTextWithShadow(textRenderer, Text.literal(statusMessage), width / 2,
                    TOP + LABELS.length * ROW + 4, statusColor);
        }
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }
}
