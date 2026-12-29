/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.levelgen.DensityFunction
 *  net.minecraft.world.level.levelgen.NoiseRouter
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.gpumod.mod.density;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.density.DensityInstaller;
import com.gpumod.mod.density.DensityProgram;
import com.gpumod.mod.density.DensityTrees;
import com.gpumod.mod.density.GpuDensityFunction;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseRouter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DensityIntegration {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static final AtomicInteger KERNEL_COUNTER = new AtomicInteger();
    private static final AtomicLong DISPATCH_FAILURES = new AtomicLong();
    private static final List<DensityProgram> PROGRAMS = new ArrayList<DensityProgram>();
    private static final AtomicLong VERIFIED_SAMPLES = new AtomicLong();
    private static final AtomicLong MISMATCHES = new AtomicLong();
    private static final Map<String, AtomicLong> MISMATCHES_BY_PROGRAM = new ConcurrentHashMap<String, AtomicLong>();

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static NoiseRouter installRouter(NoiseRouter router, long seed) {
        if (router == null || !GPUMod.isGPUReady() || !GPUConfig.getInstance().chunkGenEnabled) {
            return router;
        }
        long startedAt = System.nanoTime();
        ArrayList<GpuDensityFunction> live = new ArrayList<GpuDensityFunction>();
        try {
            String label = "seed" + Long.toUnsignedString(seed, 16);
            NoiseRouter rewritten = router.mapAll(DensityInstaller.visitor(GPUEngine.getInstance(), label, KERNEL_COUNTER));
            for (DensityFunction entry : DensityIntegration.routerEntries(rewritten)) {
                DensityTrees.collectWrappers(entry, live);
            }
            if (live.isEmpty()) {
                LOGGER.info("[GPUMod] No density subtree qualified for the GPU; keeping vanilla");
                return router;
            }
            int covered = DensityInstaller.compileAll(live);
            Set distinct = Collections.newSetFromMap(new IdentityHashMap());
            List<DensityProgram> list = PROGRAMS;
            synchronized (list) {
                for (GpuDensityFunction wrapper : live) {
                    if (!distinct.add(wrapper.program())) continue;
                    PROGRAMS.add(wrapper.program());
                }
            }
            LOGGER.info("[GPUMod] Density on GPU: {} kernel(s), {} node(s) covered, compiled in {} ms", new Object[]{distinct.size(), covered, (System.nanoTime() - startedAt) / 1000000L});
            if (GPUConfig.getInstance().chunkGenVerify || GPUConfig.getInstance().debugMode) {
                for (GpuDensityFunction wrapper : live) {
                    LOGGER.info("[GPUMod]   {} covers {} nodes rooted at {}", new Object[]{wrapper.program().label(), DensityTrees.size(wrapper.unwrap()), wrapper.unwrap().getClass().getName()});
                }
            }
            return rewritten;
        }
        catch (Throwable e) {
            for (GpuDensityFunction wrapper : live) {
                try {
                    wrapper.program().close();
                }
                catch (Throwable throwable) {}
            }
            LOGGER.warn("[GPUMod] Keeping vanilla density functions: {}", (Object)e.toString());
            return router;
        }
    }

    private static List<DensityFunction> routerEntries(NoiseRouter router) {
        ArrayList<DensityFunction> entries = new ArrayList<DensityFunction>();
        for (String accessor : new String[]{"barrierNoise", "fluidLevelFloodednessNoise", "fluidLevelSpreadNoise", "lavaNoise", "temperature", "vegetation", "continents", "erosion", "depth", "ridges", "preliminarySurfaceLevel", "finalDensity", "veinToggle", "veinRidged", "veinGap"}) {
            try {
                Method method = NoiseRouter.class.getMethod(accessor, new Class[0]);
                method.setAccessible(true);
                Object value = method.invoke((Object)router, new Object[0]);
                if (!(value instanceof DensityFunction)) continue;
                DensityFunction function = (DensityFunction)value;
                entries.add(function);
            }
            catch (ReflectiveOperationException e) {
                throw new IllegalStateException("noise router shape changed; cannot read " + accessor, e);
            }
        }
        return entries;
    }

    public static void reportMismatch(String program, String rootType, int x, int y, int z, double expected, double actual) {
        MISMATCHES_BY_PROGRAM.computeIfAbsent(program, k -> new AtomicLong()).incrementAndGet();
        long seen = MISMATCHES.incrementAndGet();
        if (seen <= 10L) {
            LOGGER.error("[GPUMod] VERIFY mismatch #{} in {} (root {}) at ({}, {}, {}): vanilla {}, GPU {}, delta {}", new Object[]{seen, program, rootType, x, y, z, expected, actual, actual - expected});
        } else if (seen == 11L) {
            LOGGER.error("[GPUMod] VERIFY: further mismatches are counted per program only");
        }
    }

    public static String mismatchSummary() {
        StringBuilder out = new StringBuilder();
        MISMATCHES_BY_PROGRAM.forEach((program, count) -> {
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append((String)program).append('=').append(count.get());
        });
        return out.length() == 0 ? "none" : out.toString();
    }

    public static void reportVerified(int samples) {
        VERIFIED_SAMPLES.addAndGet(samples);
    }

    public static long verifiedSamples() {
        return VERIFIED_SAMPLES.get();
    }

    public static long mismatches() {
        return MISMATCHES.get();
    }

    public static void reportDispatchFailure(Throwable cause) {
        if (DISPATCH_FAILURES.getAndIncrement() == 0L) {
            LOGGER.warn("[GPUMod] Density dispatch failed, using the CPU for this array. Terrain is unaffected; further failures are counted only.", cause);
        }
    }

    public static long dispatchFailures() {
        return DISPATCH_FAILURES.get();
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static long dispatchCount() {
        long total = 0L;
        List<DensityProgram> list = PROGRAMS;
        synchronized (list) {
            for (DensityProgram program : PROGRAMS) {
                total += program.dispatchCount();
            }
        }
        return total;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static long pointCount() {
        long total = 0L;
        List<DensityProgram> list = PROGRAMS;
        synchronized (list) {
            for (DensityProgram program : PROGRAMS) {
                total += program.pointCount();
            }
        }
        return total;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static void shutdown() {
        List<DensityProgram> list = PROGRAMS;
        synchronized (list) {
            for (DensityProgram program : PROGRAMS) {
                try {
                    program.close();
                }
                catch (Throwable e) {
                    LOGGER.warn("[GPUMod] Failed to release a density program", e);
                }
            }
            PROGRAMS.clear();
        }
    }

    private DensityIntegration() {
    }
}

