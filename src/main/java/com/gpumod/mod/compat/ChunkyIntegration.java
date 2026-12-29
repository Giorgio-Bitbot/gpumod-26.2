/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.fabricmc.api.ModInitializer
 *  net.fabricmc.loader.api.FabricLoader
 *  net.fabricmc.loader.api.entrypoint.EntrypointContainer
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.gpumod.mod.compat;

import com.gpumod.mod.density.DensityIntegration;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ChunkyIntegration
implements ModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static final String CHUNKY_MOD_ID = "chunky";
    private static volatile boolean pregenerationRunning;
    private static volatile double lastProgress;

    public static boolean isPregenerationRunning() {
        return pregenerationRunning;
    }

    public static double lastProgress() {
        return lastProgress;
    }

    public static boolean isChunkyPresent() {
        return FabricLoader.getInstance().isModLoaded(CHUNKY_MOD_ID);
    }

    public void onInitialize() {
        try {
            Optional<Object> api = ChunkyIntegration.findApi();
            if (api.isEmpty()) {
                LOGGER.info("[GPUMod] Chunky detected but its API was unavailable; batching will adapt to load on its own");
                return;
            }
            ChunkyIntegration.subscribe(api.get());
            LOGGER.info("[GPUMod] Chunky integration active: batching will widen during pre-generation");
        }
        catch (Throwable e) {
            LOGGER.info("[GPUMod] Chunky integration unavailable ({}); batching will adapt to load on its own", (Object)e.toString());
        }
    }

    private static Optional<Object> findApi() throws ReflectiveOperationException {
        for (EntrypointContainer container : FabricLoader.getInstance().getEntrypointContainers("main", ModInitializer.class)) {
            if (!CHUNKY_MOD_ID.equals(container.getProvider().getMetadata().getId())) continue;
            Object chunkyFabric = container.getEntrypoint();
            Method getChunky = chunkyFabric.getClass().getMethod("getChunky", new Class[0]);
            Object chunky = getChunky.invoke(chunkyFabric, new Object[0]);
            if (chunky == null) {
                return Optional.empty();
            }
            Method getApi = chunky.getClass().getMethod("getApi", new Class[0]);
            return Optional.ofNullable(getApi.invoke(chunky, new Object[0]));
        }
        return Optional.empty();
    }

    private static void subscribe(Object api) throws ReflectiveOperationException {
        Consumer<Object> onProgress = event -> {
            double progress;
            lastProgress = progress = ChunkyIntegration.readDouble(event, "progress");
            pregenerationRunning = progress < 100.0;
        };
        Consumer<Object> onComplete = event -> {
            pregenerationRunning = false;
            lastProgress = 0.0;
            long dispatches = DensityIntegration.dispatchCount();
            long points = DensityIntegration.pointCount();
            long failures = DensityIntegration.dispatchFailures();
            LOGGER.info("[GPUMod] Chunky pre-generation finished. Density: {} dispatches, {} samples ({} per dispatch), {} CPU fallbacks", new Object[]{dispatches, points, dispatches == 0L ? 0L : points / dispatches, failures});
            long verified = DensityIntegration.verifiedSamples();
            if (verified > 0L) {
                LOGGER.info("[GPUMod] Verification: {} samples checked against the CPU, {} mismatched (per program: {})", new Object[]{verified, DensityIntegration.mismatches(), DensityIntegration.mismatchSummary()});
            }
        };
        ChunkyIntegration.invokeListener(api, "onGenerationProgress", onProgress);
        ChunkyIntegration.invokeListener(api, "onGenerationComplete", onComplete);
    }

    private static void invokeListener(Object api, String method, Consumer<Object> listener) throws ReflectiveOperationException {
        api.getClass().getMethod(method, Consumer.class).invoke(api, listener);
    }

    private static double readDouble(Object event, String name) {
        try {
            double d;
            Method accessor = event.getClass().getMethod(name, new Class[0]);
            Object value = accessor.invoke(event, new Object[0]);
            if (value instanceof Number) {
                Number number = (Number)value;
                d = number.doubleValue();
            } else {
                d = 0.0;
            }
            return d;
        }
        catch (ReflectiveOperationException e) {
            return 0.0;
        }
    }
}

