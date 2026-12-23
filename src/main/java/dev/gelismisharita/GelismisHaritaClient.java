package dev.gelismisharita;

import dev.gelismisharita.config.ModConfig;
import dev.gelismisharita.ui.TopBar;
import dev.gelismisharita.xaero.XaeroBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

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
        TopBar.register(config);
    }

    public static ModConfig config() {
        return config;
    }
}
