/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.levelgen.blending.Blender
 *  net.minecraft.world.level.levelgen.DensityFunction
 *  net.minecraft.world.level.levelgen.DensityFunction.ContextProvider
 *  net.minecraft.world.level.levelgen.DensityFunction.FunctionContext
 *  net.minecraft.world.level.levelgen.DensityFunction.Visitor
 *  net.minecraft.util.KeyDispatchDataCodec
 */
package com.gpumod.mod.density;

import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.density.DensityIntegration;
import com.gpumod.mod.density.DensityProgram;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.util.KeyDispatchDataCodec;

public final class GpuDensityFunction
implements DensityFunction {
    private static final int MIN_BATCH = 32;
    private static final Blender NO_BLENDING = Blender.empty();
    private static final ThreadLocal<int[]> POSITION_SCRATCH = new ThreadLocal();
    private final DensityFunction wrapped;
    private final DensityProgram program;

    public GpuDensityFunction(DensityFunction wrapped, DensityProgram program) {
        this.wrapped = wrapped;
        this.program = program;
    }

    public DensityFunction unwrap() {
        return this.wrapped;
    }

    public DensityProgram program() {
        return this.program;
    }

    public double compute(DensityFunction.FunctionContext pos) {
        return this.wrapped.compute(pos);
    }

    public void fillArray(double[] out, DensityFunction.ContextProvider applier) {
        int count = out.length;
        if (count < 32) {
            this.wrapped.fillArray(out, applier);
            return;
        }
        try {
            DensityFunction.FunctionContext first = applier.forIndex(0);
            if (this.program.isBlendSensitive() && first.getBlender() != NO_BLENDING) {
                this.wrapped.fillArray(out, applier);
                return;
            }
            int[] positions = this.positions(count, applier);
            this.program.fill(positions, count, out);
            if (GPUConfig.getInstance().chunkGenVerify) {
                this.verify(out, positions, count, applier);
            }
        }
        catch (LinkageError | RuntimeException e) {
            DensityIntegration.reportDispatchFailure(e);
            this.wrapped.fillArray(out, applier);
        }
    }

    private void verify(double[] gpu, int[] positions, int count, DensityFunction.ContextProvider applier) {
        double[] expected = new double[count];
        this.wrapped.fillArray(expected, applier);
        for (int i = 0; i < count; ++i) {
            if (Double.compare(expected[i], gpu[i]) != 0) {
                DensityIntegration.reportMismatch(this.program.label(), this.wrapped.getClass().getName(), positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2], expected[i], gpu[i]);
            }
            gpu[i] = expected[i];
        }
        DensityIntegration.reportVerified(count);
    }

    private int[] positions(int count, DensityFunction.ContextProvider applier) {
        int[] positions = POSITION_SCRATCH.get();
        if (positions == null || positions.length < count * 3) {
            positions = new int[count * 3];
            POSITION_SCRATCH.set(positions);
        }
        for (int i = 0; i < count; ++i) {
            DensityFunction.FunctionContext pos = applier.forIndex(i);
            positions[i * 3] = pos.blockX();
            positions[i * 3 + 1] = pos.blockY();
            positions[i * 3 + 2] = pos.blockZ();
        }
        return positions;
    }

    public DensityFunction mapAll(DensityFunction.Visitor visitor) {
        DensityFunction visited = this.wrapped.mapAll(visitor);
        return visited == this.wrapped ? this : new GpuDensityFunction(visited, this.program);
    }

    public double minValue() {
        return this.wrapped.minValue();
    }

    public double maxValue() {
        return this.wrapped.maxValue();
    }

    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return this.wrapped.codec();
    }
}

