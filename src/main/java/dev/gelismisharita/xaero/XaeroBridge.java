package dev.gelismisharita.xaero;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.Window;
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
 * The only place that touches Xaero internals. Uses reflection so there is no compile
 * dependency, and an incompatible Xaero update disables a feature instead of crashing.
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
    private static boolean minimapFailureLogged;
    private static boolean minimapBoundsLogged;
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

    /**
     * Reads the active Xaero Minimap HUD bounds, zoom and rotation mode.
     * Returns null when Xaero's Minimap is absent, hidden or unavailable.
     */
    public static XaeroMinimapInfo minimapInfo(double sizeCorrection) {
        FabricLoader loader = FabricLoader.getInstance();
        if (!loader.isModLoaded("xaerominimap") && !loader.isModLoaded("xaerominimapfair")) {
            return null;
        }
        try {
            ClassLoader cl = MinecraftClient.class.getClassLoader();
            Object minimapModule = resolveMinimapHudModule(cl);
            if (minimapModule != null) {
                Object active = invokeNoArg(minimapModule, "isActive");
                if (active instanceof Boolean b && !b) {
                    return null;
                }
            }

            Object session = resolveMinimapSession(cl, minimapModule);
            Object modMain = resolveMinimapModMain(cl, session);
            Object settings = invokeNoArg(modMain, "getSettings");
            if (settings == null) {
                return null;
            }

            Object minimapEnabled = invokeNoArg(settings, "getMinimap");
            if (minimapEnabled instanceof Boolean b && !b) {
                return null;
            }

            Object processor = session != null ? invokeNoArg(session, "getProcessor") : null;
            if (processor == null && session != null) {
                processor = invokeNoArg(session, "getMinimapProcessor");
            }

            double zoom = 1.0;
            if (processor != null) {
                Object z = invokeNoArg(processor, "getMinimapZoom");
                if (z instanceof Number n && n.doubleValue() > 0) {
                    zoom = n.doubleValue();
                }
            }
            if (zoom <= 0) {
                Object z = invokeNoArg(settings, "getZoom");
                if (z instanceof Number n && n.doubleValue() > 0) {
                    zoom = n.doubleValue();
                }
            }

            boolean circle = false;
            Object shape = invokeNoArg(settings, "getMinimapShape");
            if (shape instanceof Number n) {
                circle = n.intValue() == 1;
            }

            boolean lockNorth = false;
            Object north = invokeNoArg(settings, "getLockNorth");
            if (north instanceof Boolean b) {
                lockNorth = b;
            }

            int rawSize = 140;
            Object sizeVal = invokeNoArg(settings, "getMinimapSize");
            if (sizeVal instanceof Number n) {
                int s = n.intValue();
                rawSize = s >= 32 ? s : (64 + Math.max(0, s) * 32);
            }

            double scale = 1.0;
            Object scaleVal = invokeNoArg(settings, "getMinimapScale");
            if (scaleVal instanceof Number n && n.doubleValue() > 0) {
                scale = n.doubleValue();
            }

            Window window = MinecraftClient.getInstance().getWindow();
            int screenW = window.getScaledWidth();
            int screenH = window.getScaledHeight();

            // Xaero sizes its minimap in window pixels, not in GUI-scaled ones.
            double pixelScale = scale / Math.max(1.0, window.getScaleFactor());
            double boxSize = rawSize * pixelScale * sizeCorrection;
            double leftX = 0.0;
            double topY = 0.0;

            Object transform = minimapModule != null ? invokeNoArg(minimapModule, "getUsedTransform") : null;
            if (transform == null && minimapModule != null) {
                transform = invokeNoArg(minimapModule, "getTransform");
            }
            if (transform != null) {
                int tx = readFieldInt(transform, "x", 0);
                int ty = readFieldInt(transform, "y", 0);
                boolean fromRight = readFieldBoolean(transform, "fromRight", false);
                boolean fromBottom = readFieldBoolean(transform, "fromBottom", false);
                boolean centered = readFieldBoolean(transform, "centered", false);

                if (centered) {
                    leftX = (screenW - boxSize) / 2.0 + tx;
                } else if (fromRight) {
                    leftX = screenW - tx - boxSize;
                } else {
                    leftX = tx;
                }

                if (fromBottom) {
                    topY = screenH - ty - boxSize;
                } else {
                    topY = ty;
                }
            } else {
                int tx = readFieldInt(settings, "minimapX", 0);
                int ty = readFieldInt(settings, "minimapY", 0);
                leftX = tx;
                topY = ty;
            }

            // Reject geometry that cannot be a HUD minimap, rather than drawing across the screen.
            if (!isPlausibleBox(leftX, topY, boxSize, screenW, screenH)) {
                if (!minimapBoundsLogged) {
                    minimapBoundsLogged = true;
                    LOGGER.warn("Minimap overlay skipped, implausible bounds: x={} y={} size={} screen={}x{}",
                            leftX, topY, boxSize, screenW, screenH);
                }
                return null;
            }

            double centerX = leftX + boxSize / 2.0;
            double centerY = topY + boxSize / 2.0;
            double radius = Math.max(12.0, (boxSize / 2.0) - 3.0 * pixelScale);
            double pixelsPerBlock = zoom * pixelScale;

            if (!Double.isFinite(centerX) || !Double.isFinite(centerY)
                    || !Double.isFinite(radius) || !Double.isFinite(pixelsPerBlock) || pixelsPerBlock <= 0) {
                return null;
            }
            return new XaeroMinimapInfo(centerX, centerY, radius, pixelsPerBlock, circle, lockNorth);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!minimapFailureLogged) {
                minimapFailureLogged = true;
                LOGGER.warn("Xaero Minimap HUD geometry unavailable; minimap overlay skipped", e);
            }
            return null;
        }
    }

    private static boolean isPlausibleBox(double left, double top, double size, int screenW, int screenH) {
        double tolerance = 2.0;
        return Double.isFinite(left) && Double.isFinite(top) && Double.isFinite(size)
                && size >= 32 && size <= Math.min(screenW, screenH) * 0.6
                && left >= -tolerance && top >= -tolerance
                && left + size <= screenW + tolerance && top + size <= screenH + tolerance;
    }

    private static Object resolveMinimapHudModule(ClassLoader cl) {
        try {
            Class<?> modulesClass = Class.forName("xaero.hud.minimap.BuiltInHudModules", false, cl);
            return modulesClass.getField("MINIMAP").get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Object resolveMinimapSession(ClassLoader cl, Object minimapModule) {
        if (minimapModule != null) {
            try {
                Object session = invokeNoArg(minimapModule, "getCurrentSession");
                if (session != null) {
                    return session;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        try {
            Class<?> sessionClass = Class.forName("xaero.common.XaeroMinimapSession", false, cl);
            return sessionClass.getMethod("getCurrentSession").invoke(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Object resolveMinimapModMain(ClassLoader cl, Object session) {
        if (session != null) {
            try {
                Object modMain = invokeNoArg(session, "getModMain");
                if (modMain != null) {
                    return modMain;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        try {
            Class<?> mainClass = Class.forName("xaero.minimap.XaeroMinimap", false, cl);
            Field instanceField = mainClass.getField("instance");
            return instanceField.get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static int readFieldInt(Object target, String name, int fallback) {
        try {
            Field f = target.getClass().getField(name);
            return f.getInt(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            try {
                Field f = target.getClass().getDeclaredField(name);
                f.setAccessible(true);
                return f.getInt(target);
            } catch (ReflectiveOperationException | RuntimeException ignoredAgain) {
                return fallback;
            }
        }
    }

    private static boolean readFieldBoolean(Object target, String name, boolean fallback) {
        try {
            Field f = target.getClass().getField(name);
            return f.getBoolean(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            try {
                Field f = target.getClass().getDeclaredField(name);
                f.setAccessible(true);
                return f.getBoolean(target);
            } catch (ReflectiveOperationException | RuntimeException ignoredAgain) {
                return fallback;
            }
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
     * Reads active waypoints from Xaero's Minimap session for the viewed dimension so they can be
     * re-rendered crisply above WebMap tile overlays.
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
            if (world == null) {
                world = invokeNoArg(manager, "getCurrentWorld");
            }
            if (world != null) {
                List<XaeroWaypoint> list = extractFromWorld(world);
                if (!list.isEmpty()) {
                    return list;
                }
            }
            Object set = invokeNoArg(manager, "getWaypoints");
            return extractFromSet(set);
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
            Object world = invokeNoArg(worldManager, "getCurrentWorld");
            if (world == null) {
                return List.of();
            }
            Object set = invokeNoArg(world, "getCurrentWaypointSet");
            if (set == null) {
                set = invokeNoArg(world, "getCurrentSet");
            }
            return extractFromSet(set);
        } catch (ClassNotFoundException ignored) {
            return List.of();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            logOnce(e);
            return List.of();
        }
    }

    private static Object resolveDimensionWorld(Object manager, String viewedDimension) {
        if (viewedDimension == null || viewedDimension.isBlank()) {
            return null;
        }
        String dimKey = toXaeroDimDir(viewedDimension);
        try {
            Object container = invokeNoArg(manager, "getCurrentContainer");
            if (container == null) {
                return null;
            }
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
                    Object id = invokeNoArg(w, "getId");
                    if (dimKey.equals(String.valueOf(id))) {
                        return w;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return null;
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
        Object currentSet = invokeNoArg(world, "getCurrentSet");
        if (currentSet == null) {
            currentSet = invokeNoArg(world, "getCurrentWaypointSet");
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
