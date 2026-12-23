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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Reflection bridge exclusively for Xaero's WorldMap screen (GuiMap) camera, dimension
 * switching, and optional waypoint reading. The HUD minimap is rendered independently.
 */
public final class XaeroBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita");
    private static final String MAP_SCREEN = "xaero.map.gui.GuiMap";
    private static final int[] WAYPOINT_COLORS = {
            0xFF000000, // 0: Black
            0xFF0000AA, // 1: Dark Blue
            0xFF00AA00, // 2: Dark Green
            0xFF00AAAA, // 3: Dark Aqua
            0xFFAA0000, // 4: Dark Red
            0xFFAA00AA, // 5: Dark Purple
            0xFFFFAA00, // 6: Gold
            0xFFAAAAAA, // 7: Gray
            0xFF555555, // 8: Dark Gray
            0xFF5555FF, // 9: Blue
            0xFF55FF55, // 10: Green
            0xFF55FFFF, // 11: Aqua
            0xFFFF5555, // 12: Red
            0xFFFF55FF, // 13: Light Purple
            0xFFFFFF55, // 14: Yellow
            0xFFFFFFFF  // 15: White
    };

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

    private static void writeDouble(Screen screen, String name, double value) throws ReflectiveOperationException {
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
                return null;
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
     * Reads active waypoints from Xaero's waypoint storage if installed, so they can be
     * rendered over WebMap tile overlays and on the independent minimap.
     */
    public static List<XaeroWaypoint> waypoints(String viewedDimension) {
        List<XaeroWaypoint> fromLegacy = waypointsFromLegacySession(viewedDimension);
        if (!fromLegacy.isEmpty()) {
            return fromLegacy;
        }
        return waypointsFromHudModule(viewedDimension);
    }

    private static List<XaeroWaypoint> waypointsFromLegacySession(String viewedDimension) {
        try {
            ClassLoader loader = MinecraftClient.class.getClassLoader();
            Class<?> sessionClass = Class.forName("xaero.common.XaeroMinimapSession", false, loader);
            Object session = sessionClass.getMethod("getCurrentSession").invoke(null);
            if (session == null) {
                return List.of();
            }
            Object manager = invokeNoArg(session, "getWaypointsManager");
            if (manager == null) {
                return List.of();
            }
            Object world = resolveDimensionWorld(manager, viewedDimension);
            if (world == null && isPlayerDimension(viewedDimension)) {
                world = invokeNoArg(manager, "getCurrentWorld");
            }
            if (world != null) {
                List<XaeroWaypoint> list = extractFromWorld(world);
                if (!list.isEmpty()) {
                    return list;
                }
            }
            if (isPlayerDimension(viewedDimension)) {
                Object set = invokeNoArg(manager, "getWaypoints");
                return extractFromSet(set);
            }
            return List.of();
        } catch (ClassNotFoundException ignored) {
            return List.of();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return List.of();
        }
    }

    private static List<XaeroWaypoint> waypointsFromHudModule(String viewedDimension) {
        try {
            ClassLoader loader = MinecraftClient.class.getClassLoader();
            Class<?> modulesClass = Class.forName("xaero.hud.minimap.BuiltInHudModules", false, loader);
            Object minimapModule = modulesClass.getField("MINIMAP").get(null);
            if (minimapModule == null) {
                return List.of();
            }
            Object session = invokeNoArg(minimapModule, "getCurrentSession");
            if (session == null) {
                return List.of();
            }
            Object worldManager = invokeNoArg(session, "getWorldManager");
            if (worldManager == null) {
                return List.of();
            }
            Object world = resolveDimensionWorld(worldManager, viewedDimension);
            if (world == null && isPlayerDimension(viewedDimension)) {
                world = invokeNoArg(worldManager, "getCurrentWorld");
            }
            if (world == null) {
                return List.of();
            }
            return extractFromWorld(world);
        } catch (ClassNotFoundException ignored) {
            return List.of();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return List.of();
        }
    }

    private static boolean isPlayerDimension(String viewedDimension) {
        if (viewedDimension == null || viewedDimension.isBlank()) {
            return true;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        return client.world != null
                && viewedDimension.equals(client.world.getRegistryKey().getValue().toString());
    }

    private static Object resolveDimensionWorld(Object manager, String viewedDimension) {
        if (viewedDimension == null || viewedDimension.isBlank()) {
            return null;
        }
        String dimKey = toXaeroDimDir(viewedDimension);
        try {
            Object container = invokeNoArg(manager, "getCurrentContainer");
            if (container == null) {
                container = invokeNoArg(manager, "getCurrentRootContainer");
            }
            if (container == null) {
                return null;
            }
            Object direct = findWorldInContainer(container, dimKey);
            if (direct != null) {
                return direct;
            }
            Object subContainers = invokeNoArg(container, "getSubContainers");
            if (subContainers instanceof Iterable<?> containers) {
                for (Object sub : containers) {
                    if (sub == null) {
                        continue;
                    }
                    if (containerMatchesDim(sub, dimKey)) {
                        Object world = invokeNoArg(sub, "getCurrentWorld");
                        if (world == null) {
                            world = invokeNoArg(sub, "getFirstWorld");
                        }
                        if (world != null) {
                            return world;
                        }
                    }
                    Object nested = findWorldInContainer(sub, dimKey);
                    if (nested != null) {
                        return nested;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return null;
    }

    private static Object findWorldInContainer(Object container, String dimKey) throws ReflectiveOperationException {
        Object subWorlds = invokeNoArg(container, "getSubWorlds");
        if (subWorlds instanceof Map<?, ?> map) {
            Object direct = map.get(dimKey);
            if (direct != null) {
                return direct;
            }
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (dimKey.equals(String.valueOf(entry.getKey()))) {
                    return entry.getValue();
                }
            }
        } else if (subWorlds instanceof Iterable<?> iterable) {
            for (Object w : iterable) {
                if (w == null) {
                    continue;
                }
                Object id = invokeNoArg(w, "getId");
                if (dimKey.equals(String.valueOf(id))
                        || containerMatchesDim(invokeNoArg(w, "getContainer"), dimKey)) {
                    return w;
                }
            }
        }
        Object worlds = invokeNoArg(container, "getWorlds");
        if (worlds instanceof Iterable<?> iterable) {
            for (Object w : iterable) {
                if (w != null && containerMatchesDim(invokeNoArg(w, "getContainer"), dimKey)) {
                    return w;
                }
            }
        }
        return null;
    }

    private static boolean containerMatchesDim(Object container, String dimKey) throws ReflectiveOperationException {
        if (container == null) {
            return false;
        }
        for (String method : List.of("getKey", "getLastNode", "getPath")) {
            Object val = invokeNoArg(container, method);
            if (val != null) {
                String text = String.valueOf(val);
                if (dimKey.equals(text) || text.endsWith("/" + dimKey) || text.endsWith("\" + dimKey)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String toXaeroDimDir(String dimensionId) {
        return switch (dimensionId) {
            case "minecraft:overworld" -> "dim%0";
            case "minecraft:the_nether" -> "dim%-1";
            case "minecraft:the_end" -> "dim%1";
            default -> "dim%" + dimensionId.replace(':', '$');
        };
    }

    private static List<XaeroWaypoint> extractFromWorld(Object world) throws ReflectiveOperationException {
        Object currentSet = invokeNoArg(world, "getCurrentWaypointSet");
        if (currentSet == null) {
            currentSet = invokeNoArg(world, "getCurrentSet");
        }
        List<XaeroWaypoint> result = extractFromSet(currentSet);
        if (!result.isEmpty()) {
            return result;
        }
        Object sets = invokeNoArg(world, "getSets");
        if (sets instanceof Map<?, ?> map) {
            List<XaeroWaypoint> combined = new ArrayList<>();
            for (Object set : map.values()) {
                combined.addAll(extractFromSet(set));
            }
            return combined;
        }
        if (sets instanceof Iterable<?> iterable) {
            List<XaeroWaypoint> combined = new ArrayList<>();
            for (Object set : iterable) {
                combined.addAll(extractFromSet(set));
            }
            return combined;
        }
        return List.of();
    }

    private static List<XaeroWaypoint> extractFromSet(Object set) throws ReflectiveOperationException {
        if (set == null) {
            return List.of();
        }
        Object rawList = invokeNoArg(set, "getList");
        if (rawList == null) {
            rawList = invokeNoArg(set, "getWaypoints");
        }
        if (!(rawList instanceof Iterable<?> iterable)) {
            return List.of();
        }
        List<XaeroWaypoint> out = new ArrayList<>();
        for (Object wp : iterable) {
            if (wp == null) {
                continue;
            }
            try {
                if (readBoolean(wp, "isDisabled", false)) {
                    continue;
                }
                String name = readString(wp, "getLocalizedName");
                if (name.isEmpty()) {
                    name = readString(wp, "getName");
                }
                if (name.isEmpty()) {
                    continue;
                }
                String symbol = readString(wp, "getSymbol");
                if (symbol.isEmpty()) {
                    symbol = name.substring(0, 1).toUpperCase(Locale.ROOT);
                }
                int x = readInt(wp, "getX");
                int z = readInt(wp, "getZ");
                boolean yIncluded = readBoolean(wp, "isYIncluded", true);
                Integer y = yIncluded ? readInt(wp, "getY") : null;
                int color = resolveColor(invokeNoArg(wp, "getColor"));
                boolean temporary = readBoolean(wp, "isTemporary", false);
                out.add(new XaeroWaypoint(name, symbol, x, y, z, color, temporary));
            } catch (RuntimeException ignored) {
            }
        }
        return out;
    }

    private static int resolveColor(Object rawColor) {
        if (rawColor instanceof Number number) {
            int val = number.intValue();
            if (val >= 0 && val < WAYPOINT_COLORS.length) {
                return WAYPOINT_COLORS[val];
            }
            return 0xFF000000 | (val & 0x00FFFFFF);
        }
        if (rawColor != null) {
            try {
                Object hex = invokeNoArg(rawColor, "getHex");
                if (hex instanceof Number number) {
                    return 0xFF000000 | (number.intValue() & 0x00FFFFFF);
                }
            } catch (ReflectiveOperationException ignored) {
            }
            if (rawColor instanceof Enum<?> enumVal) {
                int idx = enumVal.ordinal();
                if (idx >= 0 && idx < WAYPOINT_COLORS.length) {
                    return WAYPOINT_COLORS[idx];
                }
            }
        }
        return 0xFFFF5555;
    }

    private static Object invokeNoArg(Object target, String methodName) throws ReflectiveOperationException {
        if (target == null) {
            return null;
        }
        try {
            Method m = target.getClass().getMethod(methodName);
            m.setAccessible(true);
            return m.invoke(target);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static String readString(Object target, String methodName) throws ReflectiveOperationException {
        Object val = invokeNoArg(target, methodName);
        return val instanceof String s ? s.strip() : "";
    }

    private static int readInt(Object target, String methodName) throws ReflectiveOperationException {
        Object val = invokeNoArg(target, methodName);
        if (val instanceof Number n) {
            return n.intValue();
        }
        throw new NoSuchMethodException(methodName);
    }

    private static boolean readBoolean(Object target, String methodName, boolean fallback)
            throws ReflectiveOperationException {
        Object val = invokeNoArg(target, methodName);
        return val instanceof Boolean b ? b : fallback;
    }

    /**
     * Once all screens are closed, hands the map dimension back to Xaero so the HUD follows the player.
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
            LOGGER.warn("Xaero WorldMap internals unavailable; some world map features may not work", e);
        }
    }
}
