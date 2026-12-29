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
import com.gpumod.core.ComputeTask;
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

public class EntityPhysicsTask
extends ComputeTask<EntityPhysicsTask.Input, EntityPhysicsTask.Output> {
    public EntityPhysicsTask(GPUEngine engine) {
        super(engine);
    }

    @Override
    public String getQueueCategory() {
        return "physics";
    }

    @Override
    public String getKernelName() {
        return "update_entity_physics";
    }

    @Override
    public int getInputBufferSize(Input input) {
        return input.numEntities * 3 * 4 * 2 + input.numEntities * 4 * 4;
    }

    @Override
    public int getOutputBufferSize(Input input) {
        return input.numEntities * 3 * 4 * 2;
    }

    @Override
    public void marshal(Input input, ByteBuffer buffer) {
        for (float f : input.positions) {
            buffer.putFloat(f);
        }
        for (float f : input.velocities) {
            buffer.putFloat(f);
        }
        for (float f : input.properties) {
            buffer.putFloat(f);
        }
    }

    @Override
    public Output unmarshal(Input input, ByteBuffer buffer) {
        int i;
        int n3 = input.numEntities * 3;
        float[] pos = new float[n3];
        float[] vel = new float[n3];
        for (i = 0; i < n3; ++i) {
            pos[i] = buffer.getFloat();
        }
        for (i = 0; i < n3; ++i) {
            vel[i] = buffer.getFloat();
        }
        return new Output(pos, vel);
    }

    @Override
    public long[] getGlobalWorkSize(Input input) {
        return new long[]{input.numEntities};
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    @Override
    public Output executeSync(Input input) {
        cl_kernel kernel;
        cl_kernel f;
        BufferPool pool = this.engine.getBufferPool();
        KernelManager km = this.engine.getKernelManager();
        cl_command_queue queue = this.engine.getQueue(this.getQueueCategory());
        int posSize = input.numEntities * 3 * 4;
        int velSize = input.numEntities * 3 * 4;
        int propsSize = input.numEntities * 4 * 4;
        cl_mem dPos = pool.acquireDevice(posSize);
        cl_mem dVel = pool.acquireDevice(velSize);
        cl_mem dProps = pool.acquireDevice(propsSize);
        ByteBuffer hPos = pool.acquireHost(posSize);
        for (float f2 : input.positions) {
            hPos.putFloat(f2);
        }
        hPos.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dPos, (boolean)true, (long)0L, (long)posSize, (Pointer)Pointer.to((Buffer)hPos), (int)0, null, null);
        ByteBuffer hVel = pool.acquireHost(velSize);
        for (float f3 : input.velocities) {
            hVel.putFloat(f3);
        }
        hVel.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dVel, (boolean)true, (long)0L, (long)velSize, (Pointer)Pointer.to((Buffer)hVel), (int)0, null, null);
        ByteBuffer hProps = pool.acquireHost(propsSize);
        for (float f4 : input.properties) {
            hProps.putFloat(f4);
        }
        hProps.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)dProps, (boolean)true, (long)0L, (long)propsSize, (Pointer)Pointer.to((Buffer)hProps), (int)0, null, null);
        cl_kernel f2 = f = (kernel = km.getKernel(this.getKernelName()));
        synchronized (f2) {
            CL.clSetKernelArg((cl_kernel)kernel, (int)0, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dPos));
            CL.clSetKernelArg((cl_kernel)kernel, (int)1, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dVel));
            CL.clSetKernelArg((cl_kernel)kernel, (int)2, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)dProps));
            CL.clSetKernelArg((cl_kernel)kernel, (int)3, (long)4L, (Pointer)Pointer.to((float[])new float[]{input.dt}));
            CL.clSetKernelArg((cl_kernel)kernel, (int)4, (long)4L, (Pointer)Pointer.to((int[])new int[]{input.numEntities}));
            CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)1, null, (long[])new long[]{input.numEntities}, null, (int)0, null, null);
        }
        hPos.clear();
        CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dPos, (boolean)true, (long)0L, (long)posSize, (Pointer)Pointer.to((Buffer)hPos), (int)0, null, null);
        hPos.rewind();
        float[] outPos = new float[input.numEntities * 3];
        hPos.asFloatBuffer().get(outPos);
        hVel.clear();
        CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)dVel, (boolean)true, (long)0L, (long)velSize, (Pointer)Pointer.to((Buffer)hVel), (int)0, null, null);
        hVel.rewind();
        float[] outVel = new float[input.numEntities * 3];
        hVel.asFloatBuffer().get(outVel);
        pool.releaseDevice(dPos, posSize);
        pool.releaseDevice(dVel, velSize);
        pool.releaseDevice(dProps, propsSize);
        pool.releaseHost(hPos);
        pool.releaseHost(hVel);
        pool.releaseHost(hProps);
        return new Output(outPos, outVel);
    }

    public static class Input {
        public final float[] positions;
        public final float[] velocities;
        public final float[] properties;
        public final int numEntities;
        public final float dt;

        public Input(float[] positions, float[] velocities, float[] properties, int numEntities, float dt) {
            this.positions = positions;
            this.velocities = velocities;
            this.properties = properties;
            this.numEntities = numEntities;
            this.dt = dt;
        }
    }

    public static class Output {
        public final float[] positions;
        public final float[] velocities;

        public Output(float[] positions, float[] velocities) {
            this.positions = positions;
            this.velocities = velocities;
        }
    }
}

