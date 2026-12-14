package com.terminaldetector.drmd.world.compat;

import com.terminaldetector.drmd.DescentMod;
import com.terminaldetector.drmd.world.access.CubicAvailability;
import com.terminaldetector.drmd.forge.loader.PlatformLoader;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Optional terrain ownership for DH API 7.2 and version 1 of its cubic extension. */
public final class DistantHorizonsCompat {
    public enum Coverage { NONE, SURFACE, CUBIC }

    private static final String API = "com.seibel.distanthorizons.api.";
    private static final int CUBIC_API_VERSION = 1;
    private static Boolean present;
    private static WeakReference<World> sampledWorld = new WeakReference<>(null);
    private static long sampledTick;
    private static Coverage sampledCoverage = Coverage.NONE;
    private static int sampledVerticalViewDistance = -1;
    private static Coverage loggedCoverage = Coverage.NONE;
    private static boolean warned;
    private static boolean warnedCubic;

    private DistantHorizonsCompat() {}

    public static boolean isPresent() {
        if (present == null) {
            var loader = PlatformLoader.getInstance();
            present = loader.isModLoaded("distanthorizons") || loader.isModLoaded("distant_horizons");
        }
        return present;
    }

    /** Query on the client thread. Presence by itself says nothing about terrain ownership. */
    public static Coverage coverage(World world) {
        if (world == null || !world.isClient || !isPresent()) return Coverage.NONE;
        long tick = world.getTime();
        boolean changedWorld = sampledWorld.get() != world;
        if (changedWorld || sampledTick != tick) {
            if (changedWorld) {
                sampledWorld = new WeakReference<>(world);
                loggedCoverage = Coverage.NONE;
            }
            sampledTick = tick;
            sampledCoverage = queryCoverage(world);
            if (sampledCoverage != Coverage.NONE && sampledCoverage != loggedCoverage) {
                DescentMod.LOGGER.info("Distant Horizons terrain coverage for {}: {}",
                    world.getRegistryKey().getValue(), sampledCoverage);
                loggedCoverage = sampledCoverage;
            }
        }
        return sampledCoverage;
    }

    private static Coverage queryCoverage(World world) {
        sampledVerticalViewDistance = -1;
        var renderer = RendererLookup.renderer;
        if (renderer == null) return Coverage.NONE;
        try {
            if (!renderer.enabled()) return Coverage.NONE;
            var backend = CubicAvailability.backend(world);
            int radius = backend == CubicAvailability.Backend.NATIVE_CUBIC && renderer.cubic != null
                ? renderer.cubic.safeRadius(world) : -1;
            sampledVerticalViewDistance = radius;
            return classify(backend, radius);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            warnOnce(e.toString());
            return Coverage.NONE;
        }
    }

    /** Vertical reach in blocks for the current cubic render provider, or -1 if unavailable. */
    public static int cubicVerticalViewDistance(World world) {
        return coverage(world) == Coverage.CUBIC ? sampledVerticalViewDistance : -1;
    }

    static Coverage classify(CubicAvailability.Backend backend, int cubicRadius) {
        return switch (backend) {
            case STOCK -> Coverage.SURFACE;
            case UNSUPPORTED -> Coverage.NONE;
            case NATIVE_CUBIC -> cubicRadius > 0 ? Coverage.CUBIC : Coverage.SURFACE;
        };
    }

    static boolean supportsApi(int major, int minor) {
        return major == 7 && minor >= 2;
    }

    public static void logStatus() {
        if (isPresent()) DescentMod.LOGGER.info("Distant Horizons detected. The client will negotiate terrain coverage.");
    }

    private static void warnOnce(String detail) {
        if (warned) return;
        warned = true;
        DescentMod.LOGGER.warn("Distant Horizons coverage bridge unavailable: {}", detail);
    }

    private static final class RendererLookup {
        private static final Renderer renderer = find();

        private static Renderer find() {
            try {
                var api = Class.forName(API + "DhApi");
                int major = (Integer) api.getMethod("getApiMajorVersion").invoke(null);
                int minor = (Integer) api.getMethod("getApiMinorVersion").invoke(null);
                if (!supportsApi(major, minor)) {
                    warnOnce("unsupported DH API " + major + "." + minor);
                    return null;
                }
                var delayed = Class.forName(API + "DhApi$Delayed");
                var graphics = Class.forName(API + "interfaces.config.client.IDhApiGraphicsConfig");
                var renderer = new Renderer(delayed.getField("configs"), delayed.getField("worldProxy"),
                    Class.forName(API + "interfaces.config.IDhApiConfig").getMethod("graphics"),
                    graphics.getMethod("renderingMode"),
                    Class.forName(API + "interfaces.config.IDhApiConfigValue").getMethod("getValue"),
                    Class.forName(API + "interfaces.world.IDhApiWorldProxy").getMethod("worldLoaded"),
                    CubicRenderer.find());
                DescentMod.LOGGER.info("Distant Horizons {} negotiated API {}.{} (cubic extension {})",
                    api.getMethod("getModVersion").invoke(null), major, minor, renderer.cubic != null);
                return renderer;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                warnOnce(e.toString());
                return null;
            }
        }
    }

    private record Renderer(Field configs, Field worldProxy, Method graphics, Method mode, Method value,
                            Method worldLoaded, CubicRenderer cubic) {
        boolean enabled() throws ReflectiveOperationException {
            Object config = configs.get(null);
            Object world = worldProxy.get(null);
            if (config == null || world == null || !Boolean.TRUE.equals(worldLoaded.invoke(world))) return false;
            Object currentMode = value.invoke(mode.invoke(graphics.invoke(config)));
            return currentMode instanceof Enum<?> setting && setting.name().equals("DEFAULT");
        }
    }

    /** Borrowed GL name, valid for the current render pass only. DH owns its lifetime.
     * farDepth is the actual glClearDepth value, including reversed-Z renderers.
     * We never compare DH clip coordinates with Minecraft's projection. */
    public record Depth(int texture, float farDepth) {}

    public static Depth currentDepth() {
        if (!isPresent() || RendererLookup.renderer == null) return null;
        var access = DepthAccess.INSTANCE;
        if (access == null) return null;
        try {
            Object proxy = access.proxy.get(null);
            if (proxy == null) return null;
            Object result = access.texture.invoke(proxy);
            if (result == null || !access.success.getBoolean(result)
                    || !(access.payload.get(result) instanceof Integer id) || id <= 0) return null;
            float clear = access.farDepth.getFloat(access.direction.invoke(proxy));
            return clear == 0f || clear == 1f ? new Depth(id, clear) : null;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            // DH may be rebuilding its targets during resource reload.
            return null;
        }
    }

    // Optional independently of the cubic bridge. No DH classes in a Forge method signature.
    private record DepthAccess(Field proxy, Method texture, Method direction, Field farDepth,
                               Field success, Field payload) {
        private static final DepthAccess INSTANCE = find();
        private static DepthAccess find() {
            try {
                var proxy = Class.forName(API + "DhApi$Delayed").getField("renderProxy");
                var type = proxy.getType();
                var texture = type.getMethod("getDhDepthTextureGlId");
                var direction = type.getMethod("getDepthDirection");
                return new DepthAccess(proxy, texture, direction, direction.getReturnType().getField("farDepth"),
                        texture.getReturnType().getField("success"), texture.getReturnType().getField("payload"));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                DescentMod.LOGGER.warn("DH depth API unavailable, leaving the surface to DH: {}", unavailable.toString());
                return null;
            }
        }
    }

    private record CubicRenderer(Method predicate, Method viewDistance) {
        static CubicRenderer find() {
            try {
                Class<?> type = Class.forName(API + "methods.cubic.DhApiCubic");
                int version = type.getField("VERSION").getInt(null);
                if (version == CUBIC_API_VERSION) {
                    return new CubicRenderer(type.getMethod("isCubicLevel", Object.class),
                        type.getMethod("getVerticalViewDistanceInBlocks", Object.class));
                }
                DescentMod.LOGGER.warn("Unknown Distant Horizons cubic API {}. Using surface coverage.", version);
            } catch (ClassNotFoundException ignored) {
                // The standard provider has surface coverage only.
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                DescentMod.LOGGER.warn("Distant Horizons cubic extension unavailable. Using surface coverage: {}", e.toString());
            }
            return null;
        }

        int safeRadius(World world) {
            if (warnedCubic) return -1;
            try {
                return Boolean.TRUE.equals(predicate.invoke(null, world)) ? (Integer) viewDistance.invoke(null, world) : -1;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                warnedCubic = true;
                DescentMod.LOGGER.warn("Distant Horizons cubic query failed. Using surface coverage: {}", e.toString());
                return -1;
            }
        }
    }
}
