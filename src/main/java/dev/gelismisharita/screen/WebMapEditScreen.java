package dev.gelismisharita.screen;

import dev.gelismisharita.GelismisHaritaClient;
import dev.gelismisharita.config.ProfileManager;
import dev.gelismisharita.config.WebMapProfile;
import dev.gelismisharita.tile.WebMapDetector;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.function.Consumer;

/** Add or edit one profile, with automatic detection and a one-tile test. */
public final class WebMapEditScreen extends Screen {

    private record Preset(String name, String url, String provider, String world, String mapId) {}

    private static final List<Preset> PRESETS = List.of(
            // Software unknown: "Detect and test" fills in provider, world and map.
            new Preset("diyojennw", "map.diyojennw.com.tr", "dynmap", "world", "flat"),
            new Preset("dynmap-png", "http://localhost:8123", "dynmap", "world", "flat"),
            new Preset("bluemap", "http://localhost:8100", "bluemap", "world", "world"),
            new Preset("squaremap", "http://localhost:8080", "squaremap", "minecraft_overworld", ""));

    private static final List<String> PROVIDERS = List.of("dynmap", "squaremap", "bluemap", "dynmap_hier");
    private static final List<String> DIMENSIONS =
            List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end", "");
    private static final List<Integer> SCALES = List.of(1, 2, 4, 8, 16);

    private final Screen parent;
    private final String originalName;
    private String name = "";
    private WebMapProfile draft = new WebMapProfile();
    private int presetIndex = -1;
    private Text status = Text.empty();
    private int generation;          // results of an outdated test are ignored
    private boolean testing;
    private boolean deleteArmed;
    private ButtonWidget testButton;

    public WebMapEditScreen(Screen parent, String originalName) {
        super(Text.translatable(originalName == null
                ? "screen.gelismisharita.add.title" : "screen.gelismisharita.profile_edit.title"));
        this.parent = parent;
        this.originalName = originalName;
        if (originalName != null) {
            WebMapProfile existing = GelismisHaritaClient.profiles().config().profiles.get(originalName);
            if (existing != null) {
                name = originalName;
                draft = existing.copy();
            }
        }
    }

    @Override
    protected void init() {
        ProfileManager profiles = GelismisHaritaClient.profiles();
        int left = width / 2 - 150;
        int right = left + 153;

        field(left, 26, "screen.gelismisharita.field.name", name, 32, v -> name = v);
        field(left, 50, "screen.gelismisharita.field.url", draft.baseUrl, 512, v -> {
            draft.baseUrl = v;
            cancelTest();
        });
        field(left, 74, "screen.gelismisharita.field.world", draft.world, 128, v -> {
            draft.world = v;
            cancelTest();
        });
        field(left, 98, "screen.gelismisharita.field.map", draft.mapId, 128, v -> {
            draft.mapId = v;
            cancelTest();
        });

        cycle(left, 124, () -> Text.literal("Type: " + draft.provider),
                () -> draft.provider = next(PROVIDERS, draft.provider));
        cycle(right, 124, () -> Text.literal("Dimension: " + (draft.dimension.isEmpty()
                        ? "any" : draft.dimension.substring(draft.dimension.indexOf(':') + 1))),
                () -> draft.dimension = next(DIMENSIONS, draft.dimension));
        cycle(left, 148, () -> Text.literal("Dynmap scale: " + draft.dynmapPixelsPerBlock),
                () -> draft.dynmapPixelsPerBlock = next(SCALES, draft.dynmapPixelsPerBlock));
        addDrawableChild(ButtonWidget.builder(Text.literal("Preset: "
                + (presetIndex < 0 ? "-" : PRESETS.get(presetIndex).name())), b -> applyPreset())
                .dimensions(right, 148, 147, 20).build());

        testButton = addDrawableChild(ButtonWidget.builder(
                        Text.translatable("screen.gelismisharita.test"), b -> runTest())
                .dimensions(left, 172, 147, 20).build());
        testButton.active = !testing;
        ButtonWidget delete = addDrawableChild(ButtonWidget.builder(
                Text.translatable(deleteArmed
                        ? "screen.gelismisharita.delete.confirm" : "screen.gelismisharita.delete"), b -> {
                    if (!deleteArmed) {
                        deleteArmed = true;
                        b.setMessage(Text.translatable("screen.gelismisharita.delete.confirm"));
                        return;
                    }
                    profiles.delete(originalName);
                    close();
                }).dimensions(right, 172, 147, 20).build());
        delete.active = originalName != null && profiles.names().size() > 1;

        addDrawableChild(ButtonWidget.builder(Text.translatable("screen.gelismisharita.save"), b -> save())
                .dimensions(left, 214, 147, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("screen.gelismisharita.cancel"), b -> close())
                .dimensions(right, 214, 147, 20).build());
    }

    private void field(int left, int y, String labelKey, String value, int maxLength,
                       Consumer<String> onChange) {
        TextFieldWidget widget = new TextFieldWidget(textRenderer, left + 60, y, 240, 20,
                Text.translatable(labelKey));
        widget.setMaxLength(maxLength);
        widget.setText(value);
        widget.setChangedListener(onChange);      // after setText, so init is not a "change"
        addDrawableChild(widget);
    }

    private void cycle(int x, int y, java.util.function.Supplier<Text> label, Runnable advance) {
        addDrawableChild(ButtonWidget.builder(label.get(), b -> {
            advance.run();
            b.setMessage(label.get());
        }).dimensions(x, y, 147, 20).build());
    }

    private static <T> T next(List<T> values, T current) {
        return values.get((values.indexOf(current) + 1) % values.size());
    }

    private void applyPreset() {
        presetIndex = (presetIndex + 1) % PRESETS.size();
        Preset preset = PRESETS.get(presetIndex);
        boolean nameFromPreset = name.isBlank() || PRESETS.stream().anyMatch(p -> p.name().equals(name));
        if (originalName == null && nameFromPreset) name = preset.name();
        draft.baseUrl = preset.url();
        draft.provider = preset.provider();
        draft.world = preset.world();
        draft.mapId = preset.mapId();
        draft.dynmapPixelsPerBlock = 4;
        cancelTest();
        status = Text.empty();
        clearAndInit();
    }

    private void cancelTest() {
        generation++;
        testing = false;
        if (testButton != null) testButton.active = true;
    }

    private void runTest() {
        if (!draft.isConfigured()) {
            status = Text.translatable("screen.gelismisharita.error.url");
            return;
        }
        int run = ++generation;
        testing = true;
        status = Text.translatable("screen.gelismisharita.sync.connecting");
        double x = client.player != null ? client.player.getX() : 0;
        double z = client.player != null ? client.player.getZ() : 0;
        WebMapProfile snapshot = draft.copy();
        clearAndInit();

        GelismisHaritaClient.getTileService().probe(fetch -> {
            boolean template = snapshot.baseUrl.contains("{x}");
            WebMapDetector.Result detected = template ? null : WebMapDetector.detect(snapshot, fetch);
            WebMapProfile settings = detected != null && detected.found() ? detected.profile() : snapshot;
            WebMapDetector.TileTest tile = WebMapDetector.testTile(settings, x, z, fetch);
            String message = (detected == null ? "" : detected.message() + " | ") + tile.message();
            return new WebMapDetector.Result(detected != null && detected.found(), settings, message);
        }).whenComplete((result, error) -> client.execute(() -> {
            if (run != generation) return;
            testing = false;
            if (error != null) {
                status = Text.literal("Test failed: " + error.getMessage());
            } else {
                if (result.found()) draft = result.profile();
                status = Text.literal(result.message());
            }
            if (client.currentScreen == this) clearAndInit();
        }));
    }

    private void save() {
        ProfileManager profiles = GelismisHaritaClient.profiles();
        String problem = profiles.validate(originalName, name, draft);
        if (problem != null) {
            status = Text.translatable(problem);
        } else if (profiles.put(originalName, name, draft)) {
            close();
        } else {
            status = Text.translatable("screen.gelismisharita.config.save_failed");
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFF);
        int left = width / 2 - 150;
        String[] keys = {"name", "url", "world", "map"};
        for (int i = 0; i < keys.length; i++) {
            context.drawTextWithShadow(textRenderer,
                    Text.translatable("screen.gelismisharita.field." + keys[i]), left, 32 + i * 24, 0xFFFFFF);
        }
        // "detection | tile test" goes on two lines so it fits a narrow window.
        String[] lines = status.getString().split(" \\| ", 2);
        for (int i = 0; i < lines.length; i++) {
            context.drawCenteredTextWithShadow(textRenderer, lines[i], width / 2, 195 + i * 9, 0xFFDD88);
        }
    }

    @Override
    public void close() {
        generation++;
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
