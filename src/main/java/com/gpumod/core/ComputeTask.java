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
package com.gpumod.core;

import com.gpumod.core.BufferPool;
import com.gpumod.core.GPUEngine;
import com.gpumod.core.KernelManager;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import org.jocl.CL;
import org.jocl.NativePointerObject;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;

public abstract class ComputeTask<I, O> {
    protected final GPUEngine engine;

    protected ComputeTask(GPUEngine engine) {
        this.engine = engine;
    }

    public abstract String getQueueCategory();

    public abstract String getKernelName();

    public abstract int getInputBufferSize(I var1);

    public abstract int getOutputBufferSize(I var1);

    public abstract void marshal(I var1, ByteBuffer var2);

    public abstract O unmarshal(I var1, ByteBuffer var2);

    public abstract long[] getGlobalWorkSize(I var1);

    public long[] getLocalWorkSize(I input) {
        return null;
    }

    protected void setExtraKernelArgs(cl_kernel kernel, I input, int argIndex) {
    }

    protected void releaseExtraKernelArgs(I input) {
    }

    public CompletableFuture<O> submit(I input) {
        return CompletableFuture.supplyAsync(() -> this.executeSync(input), this.engine.getExecutor());
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public O executeSync(I input) {
        O o;
        block14: {
            BufferPool pool = this.engine.getBufferPool();
            KernelManager km = this.engine.getKernelManager();
            cl_command_queue queue = this.engine.getQueue(this.getQueueCategory());
            int inputSize = this.getInputBufferSize(input);
            int outputSize = this.getOutputBufferSize(input);
            ByteBuffer hostInput = null;
            ByteBuffer hostOutput = null;
            cl_mem deviceInput = null;
            cl_mem deviceOutput = null;
            try {
                hostInput = pool.acquireHost(inputSize);
                hostOutput = pool.acquireHost(outputSize);
                deviceInput = pool.acquireDevice(inputSize);
                deviceOutput = pool.acquireDevice(outputSize);
                hostInput.clear();
                this.marshal(input, hostInput);
                hostInput.flip();
                CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)deviceInput, (boolean)true, (long)0L, (long)inputSize, (Pointer)Pointer.to((Buffer)hostInput), (int)0, null, null);
                cl_kernel kernel = km.borrowKernel(this.getKernelName());
                try {
                    CL.clSetKernelArg((cl_kernel)kernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)deviceInput));
                    CL.clSetKernelArg((cl_kernel)kernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)deviceOutput));
                    this.setExtraKernelArgs(kernel, input, 2);
                    long[] globalWork = this.getGlobalWorkSize(input);
                    long[] localWork = this.getLocalWorkSize(input);
                    int err = CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)globalWork.length, null, (long[])globalWork, (long[])localWork, (int)0, null, null);
                    if (err != 0) {
                        throw new RuntimeException("Kernel '" + this.getKernelName() + "' dispatch failed: " + err);
                    }
                }
                finally {
                    km.releaseKernel(this.getKernelName(), kernel);
                }
                CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)deviceOutput, (boolean)true, (long)0L, (long)outputSize, (Pointer)Pointer.to((Buffer)hostOutput), (int)0, null, null);
                hostOutput.rewind();
                o = this.unmarshal(input, hostOutput);
                this.releaseExtraKernelArgs(input);
                if (deviceInput != null) {
                    pool.releaseDevice(deviceInput, inputSize);
                }
                if (deviceOutput != null) {
                    pool.releaseDevice(deviceOutput, outputSize);
                }
                if (hostInput != null) {
                    pool.releaseHost(hostInput);
                }
                if (hostOutput == null) break block14;
                pool.releaseHost(hostOutput);
            }
            catch (Throwable throwable) {
                this.releaseExtraKernelArgs(input);
                if (deviceInput != null) {
                    pool.releaseDevice(deviceInput, inputSize);
                }
                if (deviceOutput != null) {
                    pool.releaseDevice(deviceOutput, outputSize);
                }
                if (hostInput != null) {
                    pool.releaseHost(hostInput);
                }
                if (hostOutput != null) {
                    pool.releaseHost(hostOutput);
                }
                throw throwable;
            }
        }
        return o;
    }
}

