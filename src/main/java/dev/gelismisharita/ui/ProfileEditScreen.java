package dev.gelismisharita.ui;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.config.ProfileForm;
import dev.gelismisharita.config.ScopeKey;
import dev.gelismisharita.config.WebMapProfile;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Adds or edits one web map profile. */
final class ProfileEditScreen extends Screen {
    private static final String[] LABELS = {"Name", "Type", "URL", "Server", "Dimension", "Remote map id"};
    private static final int TOP = 26;
    private static final int ROW = 24;

    private final Screen parent;
    private final ModConfig config;
    private final String id;
    private final boolean disabled;
    // Field values live here so they survive window resizes.
    private final String[] values = {"", "", "", "", "minecraft:overworld", ""};
    private WebMapProfile.Type type = WebMapProfile.Type.BLUEMAP;
    private String error = "";

    ProfileEditScreen(Screen parent, ModConfig config, WebMapProfile profile, ScopeKey scope) {
        super(Text.literal(profile == null ? "Add web map" : "Edit web map"));
        this.parent = parent;
        this.config = config;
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
                addDrawableChild(ButtonWidget.builder(Text.literal(type.name()), button -> {
                    WebMapProfile.Type[] types = WebMapProfile.Type.values();
                    type = types[(type.ordinal() + 1) % types.length];
                    button.setMessage(Text.literal(type.name()));
                }).dimensions(left + 90, y, 210, 20).build());
                continue;
            }
            TextFieldWidget field = new TextFieldWidget(textRenderer, left + 90, y, 210, 18,
                    Text.literal(LABELS[i]));
            field.setMaxLength(512);
            field.setText(values[i]);
            field.setChangedListener(value -> values[index] = value);
            addDrawableChild(field);
        }
        int bottom = TOP + LABELS.length * ROW + 16;
        addDrawableChild(ButtonWidget.builder(Text.literal("Save"), button -> save())
                .dimensions(left + 90, bottom, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), button -> close())
                .dimensions(left + 200, bottom, 100, 20).build());
    }

    private void save() {
        try {
            config.putProfile(ProfileForm.build(id, values[0], type, values[2], values[3],
                    values[4], values[5], disabled));
        } catch (IllegalArgumentException e) {
            error = e.getMessage();
            return;
        }
        if (config.save()) {
            close();
        } else {
            error = "Could not save config, see the log";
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
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(error), width / 2,
                TOP + LABELS.length * ROW + 3, 0xFFFF6666);
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }
}
