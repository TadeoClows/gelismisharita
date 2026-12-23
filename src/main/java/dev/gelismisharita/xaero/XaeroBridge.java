package dev.gelismisharita.xaero;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.registry.RegistryKey;
import net.minecraft.world.World;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.BooleanSupplier;

/**
 * The only place that touches Xaero internals. Uses reflection so there is no compile
 * dependency, and an incompatible Xaero update disables a feature instead of crashing.
 */
public final class XaeroBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final String MAP_SCREEN = "xaero.map.gui.GuiMap";

    private static boolean dimensionOverridden;
    private static boolean failureLogged;
    private static int followTicks;

    private XaeroBridge() {
    }

    public static boolean isWorldMap(Screen screen) {
        return screen != null && screen.getClass().getName().equals(MAP_SCREEN);
    }

    /** True while the user has hidden Xaero's map UI. */
    public static boolean isUiHidden(Screen screen) {
        try {
            return screen.getClass().getField("hiddenUI").getBoolean(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Map center in blocks and zoom in framebuffer pixels per block. */
    public record Camera(double x, double z, double scale) {
    }

    /** Null if Xaero's camera cannot be read; the overlay is then skipped. */
    public static Camera camera(Screen screen) {
        try {
            Camera camera = new Camera(readDouble(screen, "cameraX"), readDouble(screen, "cameraZ"),
                    readDouble(screen, "scale"));
            boolean usable = Double.isFinite(camera.x()) && Double.isFinite(camera.z())
                    && Double.isFinite(camera.scale()) && camera.scale() > 0;
            return usable ? camera : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return null;
        }
    }

    /** Center and zoom (current and target), as stored by the map screen. */
    public record View(double x, double z, double scale, double destScale) {
    }

    public static View captureView(Screen screen) {
        try {
            return new View(readDouble(screen, "cameraX"), readDouble(screen, "cameraZ"),
                    readDouble(screen, "scale"), readDouble(screen, "destScale"));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return null;
        }
    }

    public static void restoreView(Screen screen, View view) {
        try {
            writeDouble(screen, "cameraX", view.x());
            writeDouble(screen, "cameraZ", view.z());
            writeDouble(screen, "scale", view.scale());
            writeDouble(screen, "destScale", view.destScale());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
        }
    }

    private static void writeDouble(Screen screen, String name, double value)
            throws ReflectiveOperationException {
        Field field = screen.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.setDouble(screen, value);
    }

    private static double readDouble(Screen screen, String name) throws ReflectiveOperationException {
        Field field = screen.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getDouble(screen);
    }

    public static boolean canSwitchDimension() {
        return viewedDimension() != null;
    }

    /** Dimension shown by the world map, or null if Xaero cannot be queried. */
    public static String viewedDimension() {
        try {
            Object mapWorld = mapWorld(mapProcessor());
            if (mapWorld == null) {
                return null; // Xaero is still loading; not an error.
            }
            Object key = mapWorld.getClass().getMethod("getFutureDimensionId").invoke(mapWorld);
            return key instanceof RegistryKey<?> registryKey ? registryKey.getValue().toString() : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return null;
        }
    }

    public static void viewDimension(RegistryKey<World> dimension) {
        if (setCustomDimension(dimension)) {
            dimensionOverridden = true;
        }
    }

    /**
     * Once all screens are closed, hands the map dimension back to Xaero so the HUD follows the player.
     * An override made by this mod is always cleared. With follow enabled, a dimension selected
     * through any other control is cleared too.
     */
    public static void register(BooleanSupplier followPlayer) {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.currentScreen != null) {
                return;
            }
            if (client.world == null) {
                dimensionOverridden = false;
                return;
            }
            if (dimensionOverridden) {
                setCustomDimension(null);
                dimensionOverridden = false;
                return;
            }
            // Checked once per second; waypoints and map data are not touched.
            if (followPlayer.getAsBoolean() && ++followTicks >= 20) {
                followTicks = 0;
                String viewed = viewedDimension();
                if (viewed != null && !viewed.equals(client.world.getRegistryKey().getValue().toString())) {
                    setCustomDimension(null);
                }
            }
        });
    }

    private static boolean setCustomDimension(RegistryKey<World> dimension) {
        try {
            Object processor = mapProcessor();
            Object mapWorld = mapWorld(processor);
            if (mapWorld == null) {
                return false;
            }
            method(mapWorld, "setCustomDimensionId", 1).invoke(mapWorld, dimension);
            processor.getClass().getMethod("checkForWorldUpdate").invoke(processor);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return false;
        }
    }

    private static Object mapProcessor() throws ReflectiveOperationException {
        Class<?> core = Class.forName("xaero.map.core.XaeroWorldMapCore", false,
                MinecraftClient.class.getClassLoader());
        Object session = core.getField("currentSession").get(null);
        if (session == null) {
            return null;
        }
        return session.getClass().getMethod("getMapProcessor").invoke(session);
    }

    private static Object mapWorld(Object processor) throws ReflectiveOperationException {
        return processor == null ? null : processor.getClass().getMethod("getMapWorld").invoke(processor);
    }

    private static Method method(Object target, String name, int parameters) throws NoSuchMethodException {
        for (Method method : target.getClass().getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == parameters) {
                return method;
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static void logOnce(Throwable e) {
        if (!failureLogged) {
            failureLogged = true;
            LOGGER.warn("Xaero internals unavailable; some map features may not work", e);
        }
    }
}
