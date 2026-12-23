package dev.gelismisharita;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.ui.TopBar;
import dev.gelismisharita.xaero.XaeroBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public final class GelismisHaritaClient implements ClientModInitializer {
    public static final String MOD_ID = "gelismisharita";

    private static ModConfig config;

    @Override
    public void onInitializeClient() {
        config = ModConfig.load(FabricLoader.getInstance().getConfigDir()
                .resolve(MOD_ID).resolve("config.json"));

        FabricLoader loader = FabricLoader.getInstance();
        boolean hasMinimap = loader.isModLoaded("xaerominimap") || loader.isModLoaded("xaerominimapfair");
        XaeroBridge.register(() -> hasMinimap && config.followPlayerOnMinimap());

        registerKeyBindings();
        TopBar.register(config);
    }

    private static void registerKeyBindings() {
        KeyBinding toggleMinimap = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.gelismisharita.toggle_minimap",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                "category.gelismisharita"
        ));
        KeyBinding zoomIn = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.gelismisharita.minimap_zoom_in",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                "category.gelismisharita"
        ));
        KeyBinding zoomOut = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.gelismisharita.minimap_zoom_out",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                "category.gelismisharita"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleMinimap.wasPressed()) {
                config.setMinimapOverlayEnabled(!config.minimapOverlayEnabled());
                config.save();
            }
            while (zoomIn.wasPressed()) {
                config.stepMinimapZoom(1);
                config.save();
            }
            while (zoomOut.wasPressed()) {
                config.stepMinimapZoom(-1);
                config.save();
            }
        });
    }

    public static ModConfig config() {
        return config;
    }
}
