/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.jocl.CL
 *  org.jocl.NativePointerObject
 *  org.jocl.Pointer
 *  org.jocl.Sizeof
 *  org.jocl.cl_command_queue
 *  org.jocl.cl_kernel
 *  org.jocl.cl_mem
 */
package com.gpumod.mod.task;

import com.gpumod.core.BufferPool;
import com.gpumod.core.GPUEngine;
import com.gpumod.core.KernelManager;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jocl.CL;
import org.jocl.NativePointerObject;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;

public class ExplosionTask {
    public static final int NUM_RAYS = 1352;
    private final GPUEngine engine;
    private static cl_mem rayDirsBuffer;
    private static boolean rayDirsInitialized;

    public ExplosionTask(GPUEngine engine) {
        this.engine = engine;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public Output executeSync(Input input) {
        cl_kernel kernel;
        cl_kernel cl_kernel2;
        BufferPool pool = this.engine.getBufferPool();
        KernelManager km = this.engine.getKernelManager();
        cl_command_queue queue = this.engine.getQueue("general");
        int numExplosions = input.explosions.size();
        int maxSteps = input.maxStepsPerRay;
        ExplosionTask.initRayDirections(this.engine, queue);
        int gridSize = input.blastResistance.length;
        cl_mem dResistance = pool.acquireDevice(gridSize);
        ByteBuffer hRes = pool.acquireHost(gridSize);
        hRes.put(input.blastResistance);
        hRes.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dResistance, (boolean)true, (long)0L, (long)gridSize, (Pointer)Pointer.to((Buffer)hRes), (int)0, null, null);
        pool.releaseHost(hRes);
        int paramsSize = numExplosions * 5 * 4;
        cl_mem dParams = pool.acquireDevice(paramsSize);
        ByteBuffer hParams = pool.acquireHost(paramsSize);
        for (ExplosionParams exp : input.explosions) {
            hParams.putFloat(exp.centerX);
            hParams.putFloat(exp.centerY);
            hParams.putFloat(exp.centerZ);
            hParams.putFloat(exp.power);
            hParams.putFloat(0.0f);
        }
        hParams.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dParams, (boolean)true, (long)0L, (long)paramsSize, (Pointer)Pointer.to((Buffer)hParams), (int)0, null, null);
        pool.releaseHost(hParams);
        int blocksOutSize = numExplosions * 1352 * maxSteps * 3 * 4;
        int countsOutSize = numExplosions * 1352 * 4;
        cl_mem dAffectedBlocks = pool.acquireDevice(blocksOutSize);
        cl_mem dAffectedCounts = pool.acquireDevice(countsOutSize);
        cl_kernel cl_kernel3 = cl_kernel2 = (kernel = km.getKernel("explosion_raytrace"));
        synchronized (cl_kernel3) {
            CL.clSetKernelArg((cl_kernel)kernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)rayDirsBuffer));
            CL.clSetKernelArg((cl_kernel)kernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dResistance));
            CL.clSetKernelArg((cl_kernel)kernel, (int)2, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dParams));
            CL.clSetKernelArg((cl_kernel)kernel, (int)3, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dAffectedBlocks));
            CL.clSetKernelArg((cl_kernel)kernel, (int)4, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dAffectedCounts));
            CL.clSetKernelArg((cl_kernel)kernel, (int)5, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridSizeX}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)6, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridSizeY}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)7, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridSizeZ}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)8, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridOffsetX}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)9, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridOffsetY}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)10, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridOffsetZ}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)11, (long)4L, (Pointer)Pointer.to((int[])new int[]{numExplosions}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)12, (long)4L, (Pointer)Pointer.to((int[])new int[]{maxSteps}));
            long[] globalWork = new long[]{(long)numExplosions * 1352L};
            CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)1, null, (long[])globalWork, null, (int)0, null, null);
        }
        ByteBuffer hCounts = pool.acquireHost(countsOutSize);
        CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dAffectedCounts, (boolean)true, (long)0L, (long)countsOutSize, (Pointer)Pointer.to((Buffer)hCounts), (int)0, null, null);
        hCounts.rewind();
        int[] counts = new int[numExplosions * 1352];
        hCounts.asIntBuffer().get(counts);
        ByteBuffer hBlocks = pool.acquireHost(blocksOutSize);
        CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dAffectedBlocks, (boolean)true, (long)0L, (long)blocksOutSize, (Pointer)Pointer.to((Buffer)hBlocks), (int)0, null, null);
        hBlocks.rewind();
        HashSet<Long> positions = new HashSet<Long>();
        for (int e = 0; e < numExplosions; ++e) {
            for (int r = 0; r < 1352; ++r) {
                int rayIdx = e * 1352 + r;
                int count = Math.min(counts[rayIdx], maxSteps);
                int base = rayIdx * maxSteps * 3;
                for (int b = 0; b < count; ++b) {
                    int bx = hBlocks.getInt((base + b * 3) * 4);
                    int by = hBlocks.getInt((base + b * 3 + 1) * 4);
                    int bz = hBlocks.getInt((base + b * 3 + 2) * 4);
                    positions.add(ExplosionTask.packPosition(bx, by, bz));
                }
            }
        }
        pool.releaseDevice(dResistance, gridSize);
        pool.releaseDevice(dParams, paramsSize);
        pool.releaseDevice(dAffectedBlocks, blocksOutSize);
        pool.releaseDevice(dAffectedCounts, countsOutSize);
        pool.releaseHost(hCounts);
        pool.releaseHost(hBlocks);
        return new Output(positions);
    }

    private static synchronized void initRayDirections(GPUEngine engine, cl_command_queue queue) {
        if (rayDirsInitialized) {
            return;
        }
        float[] dirs = new float[4056];
        double golden = (1.0 + Math.sqrt(5.0)) / 2.0;
        for (int i = 0; i < 1352; ++i) {
            double theta = Math.PI * 2 * (double)i / golden;
            double phi = Math.acos(1.0 - 2.0 * ((double)i + 0.5) / 1352.0);
            dirs[i * 3] = (float)(Math.sin(phi) * Math.cos(theta));
            dirs[i * 3 + 1] = (float)(Math.sin(phi) * Math.sin(theta));
            dirs[i * 3 + 2] = (float)Math.cos(phi);
        }
        int size = 16224;
        rayDirsBuffer = engine.getBufferPool().acquireDevice(size);
        ByteBuffer hDirs = engine.getBufferPool().acquireHost(size);
        hDirs.asFloatBuffer().put(dirs);
        hDirs.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)rayDirsBuffer, (boolean)true, (long)0L, (long)size, (Pointer)Pointer.to((Buffer)hDirs), (int)0, null, null);
        engine.getBufferPool().releaseHost(hDirs);
        rayDirsInitialized = true;
    }

    private static long packPosition(int x, int y, int z) {
        return (long)(x & 0x3FFFFFF) << 38 | (long)(z & 0x3FFFFFF) << 12 | (long)(y & 0xFFF);
    }

    static {
        rayDirsInitialized = false;
    }

    public static class Input {
        public final List<ExplosionParams> explosions;
        public final byte[] blastResistance;
        public final int gridSizeX;
        public final int gridSizeY;
        public final int gridSizeZ;
        public final int gridOffsetX;
        public final int gridOffsetY;
        public final int gridOffsetZ;
        public final int maxStepsPerRay;

        public Input(List<ExplosionParams> explosions, byte[] blastResistance, int gridSizeX, int gridSizeY, int gridSizeZ, int gridOffsetX, int gridOffsetY, int gridOffsetZ, int maxStepsPerRay) {
            this.explosions = explosions;
            this.blastResistance = blastResistance;
            this.gridSizeX = gridSizeX;
            this.gridSizeY = gridSizeY;
            this.gridSizeZ = gridSizeZ;
            this.gridOffsetX = gridOffsetX;
            this.gridOffsetY = gridOffsetY;
            this.gridOffsetZ = gridOffsetZ;
            this.maxStepsPerRay = maxStepsPerRay;
        }
    }

    public static class ExplosionParams {
        public final float centerX;
        public final float centerY;
        public final float centerZ;
        public final float power;

        public ExplosionParams(float centerX, float centerY, float centerZ, float power) {
            this.centerX = centerX;
            this.centerY = centerY;
            this.centerZ = centerZ;
            this.power = power;
        }
    }

    public static class Output {
        public final Set<Long> affectedBlockPositions;

        public Output(Set<Long> affectedBlockPositions) {
            this.affectedBlockPositions = affectedBlockPositions;
        }
    }
}

