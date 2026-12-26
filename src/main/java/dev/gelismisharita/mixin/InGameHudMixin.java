package dev.gelismisharita.mixin;

import dev.gelismisharita.GelismisHaritaClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.InGameHud;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(InGameHud.class)
public class InGameHudMixin {
    @Inject(method = "render", at = @At("TAIL"))
    private void gelismisharita$afterHud(DrawContext ctx, RenderTickCounter tick, CallbackInfo ci) {
        GelismisHaritaClient.renderMinimapOverlay(ctx, tick);
    }
}
