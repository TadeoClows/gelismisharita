package dev.gelismisharita.input;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;

public final class KeyBindings {

    private static KeyBinding toggleMinimap;
    private static KeyBinding openSwitcher;

    private KeyBindings() {}

    public static void register() {
        if (toggleMinimap != null) return;
        // Unbound by default so it cannot collide with Xaero's many keys.
        toggleMinimap = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.gelismisharita.toggle_minimap",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                "key.categories.gelismisharita"));
        openSwitcher = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.gelismisharita.open_switcher",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                "key.categories.gelismisharita"));
    }

    public static KeyBinding openSwitcher() {
        return openSwitcher;
    }

    public static KeyBinding toggleMinimap() {
        return toggleMinimap;
    }
}
