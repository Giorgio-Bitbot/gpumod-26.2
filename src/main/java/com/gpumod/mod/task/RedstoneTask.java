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
import org.jocl.CL;
import org.jocl.NativePointerObject;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;

public class RedstoneTask {
    private final GPUEngine engine;

    public RedstoneTask(GPUEngine engine) {
        this.engine = engine;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public int[] solve(RedstoneNetwork network, int maxIterations) {
        BufferPool pool = this.engine.getBufferPool();
        KernelManager km = this.engine.getKernelManager();
        cl_command_queue queue = this.engine.getQueue("general");
        int n = network.numComponents;
        cl_mem dPower = pool.acquireDevice(n * 4);
        cl_mem dNextPower = pool.acquireDevice(n * 4);
        cl_mem dTypes = pool.acquireDevice(n);
        cl_mem dNeighbors = pool.acquireDevice(n * 6 * 4);
        cl_mem dSources = pool.acquireDevice(n);
        cl_mem dSourcePower = pool.acquireDevice(n * 4);
        cl_mem dChanged = pool.acquireDevice(4L);
        this.uploadInts(queue, dPower, network.power);
        this.uploadBytes(queue, dTypes, network.types);
        this.uploadInts(queue, dNeighbors, network.neighbors);
        this.uploadBytes(queue, dSources, network.isSources);
        this.uploadInts(queue, dSourcePower, network.sourcePower);
        cl_kernel kernel = km.getKernel("redstone_propagate");
        long[] globalWork = new long[]{n};
        for (int iter = 0; iter < maxIterations; ++iter) {
            cl_kernel cl_kernel2;
            ByteBuffer hChanged = pool.acquireHost(4);
            hChanged.putInt(0).flip();
            CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dChanged, (boolean)true, (long)0L, (long)4L, (Pointer)Pointer.to((Buffer)hChanged), (int)0, null, null);
            cl_kernel cl_kernel3 = cl_kernel2 = kernel;
            synchronized (cl_kernel3) {
                CL.clSetKernelArg((cl_kernel)kernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dPower));
                CL.clSetKernelArg((cl_kernel)kernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dNextPower));
                CL.clSetKernelArg((cl_kernel)kernel, (int)2, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dTypes));
                CL.clSetKernelArg((cl_kernel)kernel, (int)3, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dNeighbors));
                CL.clSetKernelArg((cl_kernel)kernel, (int)4, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dSources));
                CL.clSetKernelArg((cl_kernel)kernel, (int)5, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dSourcePower));
                CL.clSetKernelArg((cl_kernel)kernel, (int)6, (long)4L, (Pointer)Pointer.to((int[])new int[]{n}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)7, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dChanged));
                CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)1, null, (long[])globalWork, null, (int)0, null, null);
            }
            CL.clFinish((cl_command_queue)queue);
            hChanged.clear();
            CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dChanged, (boolean)true, (long)0L, (long)4L, (Pointer)Pointer.to((Buffer)hChanged), (int)0, null, null);
            hChanged.rewind();
            int changed = hChanged.getInt();
            pool.releaseHost(hChanged);
            if (changed == 0) break;
            cl_mem temp = dPower;
            dPower = dNextPower;
            dNextPower = temp;
        }
        int[] result = new int[n];
        ByteBuffer hResult = pool.acquireHost(n * 4);
        CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dPower, (boolean)true, (long)0L, (long)(n * 4), (Pointer)Pointer.to((Buffer)hResult), (int)0, null, null);
        hResult.rewind();
        hResult.asIntBuffer().get(result);
        pool.releaseDevice(dPower, n * 4);
        pool.releaseDevice(dNextPower, n * 4);
        pool.releaseDevice(dTypes, n);
        pool.releaseDevice(dNeighbors, n * 6 * 4);
        pool.releaseDevice(dSources, n);
        pool.releaseDevice(dSourcePower, n * 4);
        pool.releaseDevice(dChanged, 4L);
        pool.releaseHost(hResult);
        return result;
    }

    private void uploadInts(cl_command_queue queue, cl_mem buffer, int[] data) {
        ByteBuffer hBuf = this.engine.getBufferPool().acquireHost(data.length * 4);
        hBuf.asIntBuffer().put(data);
        hBuf.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)buffer, (boolean)true, (long)0L, (long)(data.length * 4), (Pointer)Pointer.to((Buffer)hBuf), (int)0, null, null);
        this.engine.getBufferPool().releaseHost(hBuf);
    }

    private void uploadBytes(cl_command_queue queue, cl_mem buffer, byte[] data) {
        ByteBuffer hBuf = this.engine.getBufferPool().acquireHost(data.length);
        hBuf.put(data);
        hBuf.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)buffer, (boolean)true, (long)0L, (long)data.length, (Pointer)Pointer.to((Buffer)hBuf), (int)0, null, null);
        this.engine.getBufferPool().releaseHost(hBuf);
    }

    public static class RedstoneNetwork {
        public final int[] power;
        public final byte[] types;
        public final int[] neighbors;
        public final byte[] isSources;
        public final int[] sourcePower;
        public final int numComponents;

        public RedstoneNetwork(int[] power, byte[] types, int[] neighbors, byte[] isSources, int[] sourcePower, int numComponents) {
            this.power = power;
            this.types = types;
            this.neighbors = neighbors;
            this.isSources = isSources;
            this.sourcePower = sourcePower;
            this.numComponents = numComponents;
        }
    }
}

