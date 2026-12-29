/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.levelgen.DensityFunction.Visitor
 */
package com.gpumod.mod.density;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.density.DensityProgram;
import com.gpumod.mod.density.DensityTranspiler;
import com.gpumod.mod.density.DensityTrees;
import com.gpumod.mod.density.DensityUnsupportedException;
import com.gpumod.mod.density.GpuDensityFunction;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.level.levelgen.DensityFunction;

public final class DensityInstaller {
    private static int minSubtree() {
        return Math.max(1, GPUConfig.getInstance().chunkGenMinSubtree);
    }

    public static DensityFunction.Visitor visitor(GPUEngine engine, String label, AtomicInteger counter) {
        HashMap<Object, DensityProgram> byFingerprint = new HashMap<>();
        return node -> {
            DensityTranspiler.Program program;
            if (node instanceof GpuDensityFunction) {
                return node;
            }
            if (DensityTrees.size(node) < DensityInstaller.minSubtree()) {
                return node;
            }
            try {
                program = DensityTranspiler.transpile(node);
            }
            catch (DensityUnsupportedException e) {
                return node;
            }
            DensityProgram shared = byFingerprint.computeIfAbsent(program.fingerprint(), fingerprint -> new DensityProgram(engine, program, label + "_" + counter.incrementAndGet()));
            return new GpuDensityFunction(node, shared);
        };
    }

    public static int compileAll(List<GpuDensityFunction> live) {
        int covered = 0;
        for (GpuDensityFunction wrapper : live) {
            wrapper.program().ensureCompiled();
            covered += DensityTrees.size(wrapper.unwrap());
        }
        return covered;
    }

    private DensityInstaller() {
    }
}

