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
import java.util.ArrayList;
import java.util.List;
import org.jocl.CL;
import org.jocl.NativePointerObject;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;

public class StructureGenTask {
    public static final int MAX_PLACEMENTS_PER_CHUNK = 256;
    public static final int NUM_FEATURE_TYPES = 12;
    private final GPUEngine engine;

    public StructureGenTask(GPUEngine engine) {
        this.engine = engine;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public Output executeSync(Input input) {
        BufferPool pool = this.engine.getBufferPool();
        KernelManager km = this.engine.getKernelManager();
        cl_command_queue queue = this.engine.getQueue("chunkgen");
        int n = input.numChunks();
        int coordsSize = n * 2 * 4;
        int hmSize = input.heightmap.length * 4;
        int placementsSize = n * 12 * 256 * 3 * 4;
        int countsSize = n * 12 * 4;
        int outputSize = placementsSize + countsSize;
        cl_mem dCoords = pool.acquireDevice(coordsSize);
        cl_mem dHeightmap = pool.acquireDevice(hmSize);
        cl_mem dOutput = pool.acquireDevice(outputSize);
        try {
            Output output2;
            int f;
            int c;
            cl_kernel kernel;
            cl_kernel cl_kernel2;
            ByteBuffer hCoords = pool.acquireHost(coordsSize);
            for (int i = 0; i < n; ++i) {
                hCoords.putInt(input.chunkX[i]);
                hCoords.putInt(input.chunkZ[i]);
            }
            hCoords.flip();
            CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dCoords, (boolean)true, (long)0L, (long)coordsSize, (Pointer)Pointer.to((Buffer)hCoords), (int)0, null, null);
            pool.releaseHost(hCoords);
            ByteBuffer hHm = pool.acquireHost(hmSize);
            hHm.asIntBuffer().put(input.heightmap);
            hHm.flip();
            CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dHeightmap, (boolean)true, (long)0L, (long)hmSize, (Pointer)Pointer.to((Buffer)hHm), (int)0, null, null);
            pool.releaseHost(hHm);
            cl_kernel cl_kernel3 = cl_kernel2 = (kernel = km.getKernel("compute_feature_positions"));
            synchronized (cl_kernel3) {
                CL.clSetKernelArg((cl_kernel)kernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dCoords));
                CL.clSetKernelArg((cl_kernel)kernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dHeightmap));
                CL.clSetKernelArg((cl_kernel)kernel, (int)2, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dOutput));
                CL.clSetKernelArg((cl_kernel)kernel, (int)3, (long)4L, (Pointer)Pointer.to((int[])new int[]{(int)(input.worldSeed & 0xFFFFFFFFL)}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)4, (long)4L, (Pointer)Pointer.to((int[])new int[]{(int)(input.worldSeed >> 32)}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)5, (long)4L, (Pointer)Pointer.to((int[])new int[]{n}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)6, (long)4L, (Pointer)Pointer.to((int[])new int[]{12}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)7, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.seaLevel}));
                CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)1, null, (long[])new long[]{(long)n * 12L}, null, (int)0, null, null);
            }
            ByteBuffer hOutput = pool.acquireHost(outputSize);
            CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dOutput, (boolean)true, (long)0L, (long)outputSize, (Pointer)Pointer.to((Buffer)hOutput), (int)0, null, null);
            hOutput.rewind();
            Output output = new Output(n);
            int[][][] placements = new int[n][12][];
            for (c = 0; c < n; ++c) {
                for (f = 0; f < 12; ++f) {
                    placements[c][f] = new int[768];
                    for (int p = 0; p < 768; ++p) {
                        placements[c][f][p] = hOutput.getInt();
                    }
                }
            }
            for (c = 0; c < n; ++c) {
                for (f = 0; f < 12; ++f) {
                    int count = hOutput.getInt();
                    count = Math.max(0, Math.min(count, 256));
                    for (int p = 0; p < count; ++p) {
                        output.placementsPerChunk[c].add(new FeaturePlacement(f, placements[c][f][p * 3], placements[c][f][p * 3 + 1], placements[c][f][p * 3 + 2]));
                    }
                }
            }
            pool.releaseHost(hOutput);
            Output output3 = output2 = output;
            return output3;
        }
        finally {
            pool.releaseDevice(dCoords, coordsSize);
            pool.releaseDevice(dHeightmap, hmSize);
            pool.releaseDevice(dOutput, outputSize);
        }
    }

    public static class Input {
        public final int[] chunkX;
        public final int[] chunkZ;
        public final int[] heightmap;
        public final long worldSeed;
        public final int seaLevel;

        public Input(int[] chunkX, int[] chunkZ, int[] heightmap, long worldSeed, int seaLevel) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.heightmap = heightmap;
            this.worldSeed = worldSeed;
            this.seaLevel = seaLevel;
        }

        public int numChunks() {
            return this.chunkX.length;
        }
    }

    public static class Output {
        public final List<FeaturePlacement>[] placementsPerChunk;

        public Output(int numChunks) {
            this.placementsPerChunk = new List[numChunks];
            for (int i = 0; i < numChunks; ++i) {
                this.placementsPerChunk[i] = new ArrayList<FeaturePlacement>();
            }
        }
    }

    public static class FeaturePlacement {
        public final int featureType;
        public final int x;
        public final int y;
        public final int z;

        public FeaturePlacement(int featureType, int x, int y, int z) {
            this.featureType = featureType;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}

