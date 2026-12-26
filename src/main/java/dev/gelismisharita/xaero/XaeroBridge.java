package dev.gelismisharita.xaero;

import dev.gelismisharita.GelismisHaritaClient;
import dev.gelismisharita.config.ModConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflection-only access to Xaero's mods. Call from the client thread.
 * Class and member names were taken from XaeroPlus (branch 1.21.4, built against
 * Minimap 26.5.0 / World Map 1.46.0). Every probe fails soft.
 */
public final class XaeroBridge {

    public enum Shape { CIRCLE, SQUARE }

    /** World map camera: block coordinates at screen centre, framebuffer pixels per block. */
    public record MapCamera(double x, double z, double scale) {}

    private static final Logger LOGGER = LoggerFactory.getLogger("gelismisharita/xaero");
    private static final String GUI_MAP = "xaero.map.gui.GuiMap";
    private static final long CACHE_MILLIS = 500L;
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private static List<XaeroWaypoint> waypointCache = List.of();
    private static long waypointCacheAt;
    private static Boolean northLockedCache;
    private static long northLockedAt;

    private XaeroBridge() {}

    public static XaeroMinimapInfo getMinimapInfo() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!GelismisHaritaClient.isXaeroMiniMapPresent() || client == null) {
            return XaeroMinimapInfo.unavailable();
        }
        ModConfig.MinimapGeometry g = GelismisHaritaClient.getConfig().minimap;
        Window window = client.getWindow();
        String corner = g.corner == null ? "TOP_LEFT" : g.corner.toUpperCase(java.util.Locale.ROOT);
        double half = g.size / 2.0;
        double cx = corner.endsWith("RIGHT")
                ? window.getScaledWidth() - g.marginX - half : g.marginX + half;
        double cy = corner.startsWith("BOTTOM")
                ? window.getScaledHeight() - g.marginY - half : g.marginY + half;
        Shape shape = "CIRCLE".equalsIgnoreCase(g.shape) ? Shape.CIRCLE : Shape.SQUARE;
        Boolean northLocked = readNorthLocked();
        return new XaeroMinimapInfo(true, client.options.hudHidden, shape, cx, cy, g.size,
                g.pixelsPerBlock, northLocked != null ? northLocked : g.lockNorth,
                (int) Math.round(window.getScaleFactor()));
    }

    public static boolean isGuiMapOpen() {
        MinecraftClient client = MinecraftClient.getInstance();
        return client != null && isGuiMap(client.currentScreen);
    }

    public static boolean isGuiMap(Screen screen) {
        for (Class<?> c = screen == null ? null : screen.getClass(); c != null; c = c.getSuperclass()) {
            if (GUI_MAP.equals(c.getName())) return true;
        }
        return false;
    }

    /** Returns null if the screen is not Xaero's world map or its fields cannot be read. */
    public static MapCamera readGuiMapCamera(Screen screen) {
        if (!isGuiMap(screen)) return null;
        try {
            return new MapCamera(
                    ((Number) field(screen, "cameraX")).doubleValue(),
                    ((Number) field(screen, "cameraZ")).doubleValue(),
                    ((Number) field(screen, "scale")).doubleValue());
        } catch (ReflectiveOperationException | RuntimeException e) {
            warnOnce("world map camera", e);
            return null;
        }
    }

    public static List<XaeroWaypoint> readWaypoints() {
        if (!GelismisHaritaClient.isXaeroMiniMapPresent()) return List.of();
        long now = System.currentTimeMillis();
        if (now - waypointCacheAt < CACHE_MILLIS) return waypointCache;
        waypointCacheAt = now;
        try {
            waypointCache = readWaypointsNow();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce("waypoints", e);
            waypointCache = List.of();
        }
        return waypointCache;
    }

    private static List<XaeroWaypoint> readWaypointsNow() throws ReflectiveOperationException {
        Object module = Class.forName("xaero.hud.minimap.BuiltInHudModules")
                .getField("MINIMAP").get(null);
        Object session = call(module, "getCurrentSession");
        if (session == null) return List.of();
        Object world = call(call(session, "getWorldManager"), "getCurrentWorld");
        if (world == null) return List.of();
        Object set = call(world, "getCurrentWaypointSet");
        if (set == null) return List.of();

        Object raw;
        try {
            raw = call(set, "getWaypoints");
        } catch (NoSuchMethodException e) {
            raw = field(set, "list");
        }
        List<XaeroWaypoint> out = new ArrayList<>();
        if (raw instanceof Iterable<?> waypoints) {
            for (Object wp : waypoints) {
                if (wp == null || Boolean.TRUE.equals(call(wp, "isDisabled"))) continue;
                Object color = call(wp, "getWaypointColor");
                int rgb = ((Number) call(color, "getHex")).intValue();
                out.add(new XaeroWaypoint(
                        String.valueOf(call(wp, "getName")),
                        ((Number) call(wp, "getX")).doubleValue(),
                        ((Number) call(wp, "getZ")).doubleValue(),
                        0xFF000000 | rgb));
            }
        }
        return List.copyOf(out);
    }

    private static Boolean readNorthLocked() {
        long now = System.currentTimeMillis();
        if (now - northLockedAt < CACHE_MILLIS) return northLockedCache;
        northLockedAt = now;
        try {
            Object mod = Class.forName("xaero.common.HudMod").getField("INSTANCE").get(null);
            Object manager = call(call(mod, "getHudConfigs"), "getClientConfigManager");
            Object option = Class.forName(
                            "xaero.hud.minimap.common.config.option.MinimapProfiledConfigOptions")
                    .getField("NORTH_LOCKED").get(null);
            Object value = call(manager, "getEffective", option);
            northLockedCache = value instanceof Boolean b ? b : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce("north lock option", e);
            northLockedCache = null;
        }
        return northLockedCache;
    }

    private static Object call(Object target, String name, Object... args)
            throws ReflectiveOperationException {
        if (target == null) throw new ReflectiveOperationException("null target for " + name);
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length
                    && accepts(m.getParameterTypes(), args)) {
                m.trySetAccessible();
                return m.invoke(target, args);
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }

    private static boolean accepts(Class<?>[] types, Object[] args) {
        for (int i = 0; i < types.length; i++) {
            if (args[i] != null && !types[i].isInstance(args[i])) return false;
        }
        return true;
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException ignored) {
                // keep walking up
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void warnOnce(String what, Throwable t) {
        if (WARNED.add(what)) {
            LOGGER.warn("Cannot read Xaero {} (version mismatch?): {}", what, t.toString());
        }
    }
}
