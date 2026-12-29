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
import java.util.Random;
import org.jocl.CL;
import org.jocl.NativePointerObject;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;

public class RandomTickTask {
    public static final int RESULT_NO_CHANGE = -1;
    public static final int RESULT_GROW = 1;
    public static final int RESULT_REMOVE = 2;
    public static final int RESULT_SPREAD = 3;
    public static final int RESULT_DECAY = 4;
    private final GPUEngine engine;

    public RandomTickTask(GPUEngine engine) {
        this.engine = engine;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public Output executeSync(Input input) {
        BufferPool pool = this.engine.getBufferPool();
        KernelManager km = this.engine.getKernelManager();
        cl_command_queue queue = this.engine.getQueue("general");
        int numTicks = input.candidates.size();
        if (numTicks == 0) {
            return new Output(new ArrayList<TickResult>());
        }
        int typesSize = numTicks * 2;
        int metaSize = numTicks;
        int lightSize = numTicks;
        int posSize = numTicks * 3 * 4;
        int seedsSize = numTicks * 4;
        int outSize = numTicks * 4 * 4;
        cl_mem dTypes = pool.acquireDevice(typesSize);
        cl_mem dMeta = pool.acquireDevice(metaSize);
        cl_mem dLight = pool.acquireDevice(lightSize);
        cl_mem dPos = pool.acquireDevice(posSize);
        cl_mem dSeeds = pool.acquireDevice(seedsSize);
        cl_mem dOut = pool.acquireDevice(outSize);
        try {
            Candidate c2;
            ByteBuffer hTypes = pool.acquireHost(typesSize);
            ByteBuffer hMeta = pool.acquireHost(metaSize);
            ByteBuffer hLight = pool.acquireHost(lightSize);
            ByteBuffer hPos = pool.acquireHost(posSize);
            ByteBuffer hSeeds = pool.acquireHost(seedsSize);
            Random rng = new Random();
            for (Candidate c2 : input.candidates) {
                hTypes.putShort(c2.blockType);
                hMeta.put(c2.metadata);
                hLight.put(c2.light);
                hPos.putInt(c2.x);
                hPos.putInt(c2.y);
                hPos.putInt(c2.z);
                hSeeds.putInt(rng.nextInt());
            }
            hTypes.flip();
            hMeta.flip();
            hLight.flip();
            hPos.flip();
            hSeeds.flip();
            RandomTickTask.write(queue, dTypes, typesSize, hTypes);
            RandomTickTask.write(queue, dMeta, metaSize, hMeta);
            RandomTickTask.write(queue, dLight, lightSize, hLight);
            RandomTickTask.write(queue, dPos, posSize, hPos);
            RandomTickTask.write(queue, dSeeds, seedsSize, hSeeds);
            pool.releaseHost(hTypes);
            pool.releaseHost(hMeta);
            pool.releaseHost(hLight);
            pool.releaseHost(hPos);
            pool.releaseHost(hSeeds);
            cl_kernel kernel = km.getKernel("process_random_ticks");
            c2 = kernel;
            synchronized (c2) {
                CL.clSetKernelArg((cl_kernel)kernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dTypes));
                CL.clSetKernelArg((cl_kernel)kernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dMeta));
                CL.clSetKernelArg((cl_kernel)kernel, (int)2, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dLight));
                CL.clSetKernelArg((cl_kernel)kernel, (int)3, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dPos));
                CL.clSetKernelArg((cl_kernel)kernel, (int)4, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dSeeds));
                CL.clSetKernelArg((cl_kernel)kernel, (int)5, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dOut));
                CL.clSetKernelArg((cl_kernel)kernel, (int)6, (long)4L, (Pointer)Pointer.to((int[])new int[]{numTicks}));
                int err = CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)1, null, (long[])new long[]{numTicks}, null, (int)0, null, null);
                if (err != 0) {
                    throw new RuntimeException("process_random_ticks dispatch failed: " + err);
                }
            }
            ByteBuffer hOut = pool.acquireHost(outSize);
            CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dOut, (boolean)true, (long)0L, (long)outSize, (Pointer)Pointer.to((Buffer)hOut), (int)0, null, null);
            hOut.rewind();
            ArrayList<TickResult> results = new ArrayList<TickResult>();
            for (int i = 0; i < numTicks; ++i) {
                int code = hOut.getInt();
                int x = hOut.getInt();
                int y = hOut.getInt();
                int z = hOut.getInt();
                if (code == -1) continue;
                results.add(new TickResult(code, x, y, z));
            }
            pool.releaseHost(hOut);
            Output output = new Output(results);
            return output;
        }
        finally {
            pool.releaseDevice(dTypes, typesSize);
            pool.releaseDevice(dMeta, metaSize);
            pool.releaseDevice(dLight, lightSize);
            pool.releaseDevice(dPos, posSize);
            pool.releaseDevice(dSeeds, seedsSize);
            pool.releaseDevice(dOut, outSize);
        }
    }

    private static void write(cl_command_queue queue, cl_mem dst, int size, ByteBuffer src) {
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dst, (boolean)true, (long)0L, (long)size, (Pointer)Pointer.to((Buffer)src), (int)0, null, null);
    }

    public static class Input {
        public final List<Candidate> candidates;

        public Input(List<Candidate> candidates) {
            this.candidates = candidates;
        }
    }

    public static class Output {
        public final List<TickResult> results;

        public Output(List<TickResult> results) {
            this.results = results;
        }
    }

    public static class Candidate {
        public final short blockType;
        public final byte metadata;
        public final byte light;
        public final int x;
        public final int y;
        public final int z;

        public Candidate(short blockType, byte metadata, byte light, int x, int y, int z) {
            this.blockType = blockType;
            this.metadata = metadata;
            this.light = light;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public static class TickResult {
        public final int resultCode;
        public final int worldX;
        public final int worldY;
        public final int worldZ;

        public TickResult(int resultCode, int worldX, int worldY, int worldZ) {
            this.resultCode = resultCode;
            this.worldX = worldX;
            this.worldY = worldY;
            this.worldZ = worldZ;
        }
    }
}

