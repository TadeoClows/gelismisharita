package dev.gelismisharita.screen;

import dev.gelismisharita.GelismisHaritaClient;
import dev.gelismisharita.config.ProfileManager;
import dev.gelismisharita.config.WebMapProfile;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.net.URI;
import java.util.List;

/** Lists the web map profiles: click to switch, or add and edit them. */
public final class WebMapScreen extends Screen {

    private static final int ROW = 22;
    private static final int TOP = 26;

    private final Screen parent;
    private int page;
    private Text status = Text.empty();

    public WebMapScreen(Screen parent) {
        super(Text.translatable("screen.gelismisharita.switcher.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        ProfileManager profiles = GelismisHaritaClient.profiles();
        List<String> names = profiles.names();
        int perPage = Math.max(1, (height - TOP - 50) / ROW);
        int pages = Math.max(1, (names.size() + perPage - 1) / perPage);
        page = Math.max(0, Math.min(page, pages - 1));
        int left = width / 2 - 150;

        for (int i = page * perPage, row = 0; i < names.size() && row < perPage; i++, row++) {
            String name = names.get(i);
            int y = TOP + row * ROW;
            addDrawableChild(ButtonWidget.builder(label(profiles, name), b -> {
                boolean saved = profiles.switchTo(name);
                status = saved ? Text.translatable("screen.gelismisharita.switched", name)
                        : Text.translatable("screen.gelismisharita.config.save_failed");
                clearAndInit();
            }).dimensions(left, y, 240, 20).build());
            addDrawableChild(ButtonWidget.builder(Text.translatable("screen.gelismisharita.edit"),
                            b -> client.setScreen(new WebMapEditScreen(this, name)))
                    .dimensions(left + 244, y, 56, 20).build());
        }

        int bottom = height - 26;
        addDrawableChild(ButtonWidget.builder(Text.translatable("screen.gelismisharita.add"),
                        b -> client.setScreen(new WebMapEditScreen(this, null)))
                .dimensions(left, bottom, 100, 20).build());
        ButtonWidget previous = addDrawableChild(ButtonWidget.builder(Text.literal("<"), b -> {
            page--;
            clearAndInit();
        }).dimensions(left + 120, bottom, 28, 20).build());
        previous.active = page > 0;
        ButtonWidget next = addDrawableChild(ButtonWidget.builder(Text.literal(">"), b -> {
            page++;
            clearAndInit();
        }).dimensions(left + 152, bottom, 28, 20).build());
        next.active = page < pages - 1;
        addDrawableChild(ButtonWidget.builder(Text.translatable("screen.gelismisharita.done"), b -> close())
                .dimensions(left + 200, bottom, 100, 20).build());
    }

    private static Text label(ProfileManager profiles, String name) {
        WebMapProfile p = profiles.config().profiles.get(name);
        String host = "-";
        if (p.isConfigured()) {
            String url = WebMapProfile.normalizeUrl(p.baseUrl).replace("{", "").replace("}", "");
            host = URI.create(url).getHost();
        }
        String mark = name.equals(profiles.config().activeProfileName) ? "> " : "";
        return Text.literal(mark + name + "  [" + p.provider + "]  " + host);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, status, width / 2, height - 42, 0xAAFFAA);
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
