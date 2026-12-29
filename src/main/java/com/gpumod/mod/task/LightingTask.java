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

public class LightingTask {
    private final GPUEngine engine;

    public LightingTask(GPUEngine engine) {
        this.engine = engine;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public byte[] computeBlockLight(LightInput input) {
        int totalBlocks;
        BufferPool pool = this.engine.getBufferPool();
        KernelManager km = this.engine.getKernelManager();
        cl_command_queue queue = this.engine.getQueue("lighting");
        int bufSize = totalBlocks = input.totalBlocks();
        cl_mem dCurrent = pool.acquireDevice(bufSize);
        cl_mem dNext = pool.acquireDevice(bufSize);
        cl_mem dEmitters = pool.acquireDevice(bufSize);
        cl_mem dOpacity = pool.acquireDevice(bufSize);
        cl_mem dChanged = pool.acquireDevice(4L);
        ByteBuffer hOpacity = pool.acquireHost(bufSize);
        hOpacity.put(input.opacity);
        hOpacity.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dOpacity, (boolean)true, (long)0L, (long)bufSize, (Pointer)Pointer.to((Buffer)hOpacity), (int)0, null, null);
        ByteBuffer hEmitters = pool.acquireHost(bufSize);
        hEmitters.put(input.emitters);
        hEmitters.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dEmitters, (boolean)true, (long)0L, (long)bufSize, (Pointer)Pointer.to((Buffer)hEmitters), (int)0, null, null);
        ByteBuffer hCurrent = pool.acquireHost(bufSize);
        if (input.currentLight != null) {
            hCurrent.put(input.currentLight);
        } else {
            hCurrent.put(input.emitters);
        }
        hCurrent.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dCurrent, (boolean)true, (long)0L, (long)bufSize, (Pointer)Pointer.to((Buffer)hCurrent), (int)0, null, null);
        cl_kernel kernel = km.getKernel("propagate_block_light");
        long[] globalWork = new long[]{input.sizeX, input.sizeY, input.sizeZ};
        for (int iter = 0; iter < input.maxIterations; ++iter) {
            cl_kernel cl_kernel2;
            ByteBuffer hChanged = pool.acquireHost(4);
            hChanged.putInt(0);
            hChanged.flip();
            CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dChanged, (boolean)true, (long)0L, (long)4L, (Pointer)Pointer.to((Buffer)hChanged), (int)0, null, null);
            cl_kernel cl_kernel3 = cl_kernel2 = kernel;
            synchronized (cl_kernel3) {
                CL.clSetKernelArg((cl_kernel)kernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dCurrent));
                CL.clSetKernelArg((cl_kernel)kernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dNext));
                CL.clSetKernelArg((cl_kernel)kernel, (int)2, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dEmitters));
                CL.clSetKernelArg((cl_kernel)kernel, (int)3, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dOpacity));
                CL.clSetKernelArg((cl_kernel)kernel, (int)4, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeX}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)5, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeY}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)6, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeZ}));
                CL.clSetKernelArg((cl_kernel)kernel, (int)7, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dChanged));
                CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)3, null, (long[])globalWork, null, (int)0, null, null);
            }
            CL.clFinish((cl_command_queue)queue);
            hChanged.clear();
            CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dChanged, (boolean)true, (long)0L, (long)4L, (Pointer)Pointer.to((Buffer)hChanged), (int)0, null, null);
            hChanged.rewind();
            int changed = hChanged.getInt();
            pool.releaseHost(hChanged);
            if (changed == 0) break;
            cl_mem temp = dCurrent;
            dCurrent = dNext;
            dNext = temp;
        }
        ByteBuffer hResult = pool.acquireHost(bufSize);
        CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dCurrent, (boolean)true, (long)0L, (long)bufSize, (Pointer)Pointer.to((Buffer)hResult), (int)0, null, null);
        hResult.rewind();
        byte[] result = new byte[totalBlocks];
        hResult.get(result);
        pool.releaseDevice(dCurrent, bufSize);
        pool.releaseDevice(dNext, bufSize);
        pool.releaseDevice(dEmitters, bufSize);
        pool.releaseDevice(dOpacity, bufSize);
        pool.releaseDevice(dChanged, 4L);
        pool.releaseHost(hOpacity);
        pool.releaseHost(hEmitters);
        pool.releaseHost(hCurrent);
        pool.releaseHost(hResult);
        return result;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public byte[] computeSkyLight(LightInput input) {
        cl_kernel initKernel;
        cl_kernel cl_kernel2;
        int totalBlocks;
        BufferPool pool = this.engine.getBufferPool();
        KernelManager km = this.engine.getKernelManager();
        cl_command_queue queue = this.engine.getQueue("lighting");
        int bufSize = totalBlocks = input.totalBlocks();
        cl_mem dOpacity = pool.acquireDevice(bufSize);
        cl_mem dSkyLight = pool.acquireDevice(bufSize);
        cl_mem dNext = pool.acquireDevice(bufSize);
        cl_mem dChanged = pool.acquireDevice(4L);
        ByteBuffer hOpacity = pool.acquireHost(bufSize);
        hOpacity.put(input.opacity);
        hOpacity.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dOpacity, (boolean)true, (long)0L, (long)bufSize, (Pointer)Pointer.to((Buffer)hOpacity), (int)0, null, null);
        cl_kernel cl_kernel3 = cl_kernel2 = (initKernel = km.getKernel("init_sky_light"));
        synchronized (cl_kernel3) {
            CL.clSetKernelArg((cl_kernel)initKernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dOpacity));
            CL.clSetKernelArg((cl_kernel)initKernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dSkyLight));
            CL.clSetKernelArg((cl_kernel)initKernel, (int)2, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeX}));
            CL.clSetKernelArg((cl_kernel)initKernel, (int)3, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeY}));
            CL.clSetKernelArg((cl_kernel)initKernel, (int)4, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeZ}));
            CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)initKernel, (int)2, null, (long[])new long[]{input.sizeX, input.sizeZ}, null, (int)0, null, null);
        }
        CL.clFinish((cl_command_queue)queue);
        cl_kernel propKernel = km.getKernel("propagate_sky_light");
        long[] globalWork = new long[]{input.sizeX, input.sizeY, input.sizeZ};
        for (int iter = 0; iter < input.maxIterations; ++iter) {
            cl_kernel cl_kernel32;
            ByteBuffer hChanged = pool.acquireHost(4);
            hChanged.putInt(0);
            hChanged.flip();
            CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dChanged, (boolean)true, (long)0L, (long)4L, (Pointer)Pointer.to((Buffer)hChanged), (int)0, null, null);
            cl_kernel cl_kernel4 = cl_kernel32 = propKernel;
            synchronized (cl_kernel4) {
                CL.clSetKernelArg((cl_kernel)propKernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dSkyLight));
                CL.clSetKernelArg((cl_kernel)propKernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dNext));
                CL.clSetKernelArg((cl_kernel)propKernel, (int)2, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dOpacity));
                CL.clSetKernelArg((cl_kernel)propKernel, (int)3, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeX}));
                CL.clSetKernelArg((cl_kernel)propKernel, (int)4, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeY}));
                CL.clSetKernelArg((cl_kernel)propKernel, (int)5, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.sizeZ}));
                CL.clSetKernelArg((cl_kernel)propKernel, (int)6, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dChanged));
                CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)propKernel, (int)3, null, (long[])globalWork, null, (int)0, null, null);
            }
            CL.clFinish((cl_command_queue)queue);
            hChanged.clear();
            CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dChanged, (boolean)true, (long)0L, (long)4L, (Pointer)Pointer.to((Buffer)hChanged), (int)0, null, null);
            hChanged.rewind();
            int changed = hChanged.getInt();
            pool.releaseHost(hChanged);
            if (changed == 0) break;
            cl_mem temp = dSkyLight;
            dSkyLight = dNext;
            dNext = temp;
        }
        ByteBuffer hResult = pool.acquireHost(bufSize);
        CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dSkyLight, (boolean)true, (long)0L, (long)bufSize, (Pointer)Pointer.to((Buffer)hResult), (int)0, null, null);
        hResult.rewind();
        byte[] result = new byte[totalBlocks];
        hResult.get(result);
        pool.releaseDevice(dOpacity, bufSize);
        pool.releaseDevice(dSkyLight, bufSize);
        pool.releaseDevice(dNext, bufSize);
        pool.releaseDevice(dChanged, 4L);
        pool.releaseHost(hOpacity);
        pool.releaseHost(hResult);
        return result;
    }

    public static class LightInput {
        public final byte[] opacity;
        public final byte[] emitters;
        public final byte[] currentLight;
        public final int sizeX;
        public final int sizeY;
        public final int sizeZ;
        public final int maxIterations;

        public LightInput(byte[] opacity, byte[] emitters, byte[] currentLight, int sizeX, int sizeY, int sizeZ, int maxIterations) {
            this.opacity = opacity;
            this.emitters = emitters;
            this.currentLight = currentLight;
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.maxIterations = maxIterations;
        }

        public int totalBlocks() {
            return this.sizeX * this.sizeY * this.sizeZ;
        }
    }
}

