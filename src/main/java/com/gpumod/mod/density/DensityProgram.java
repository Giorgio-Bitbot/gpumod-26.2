/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.jocl.CL
 *  org.jocl.NativePointerObject
 *  org.jocl.Pointer
 *  org.jocl.Sizeof
 *  org.jocl.cl_command_queue
 *  org.jocl.cl_context
 *  org.jocl.cl_kernel
 *  org.jocl.cl_mem
 */
package com.gpumod.mod.density;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.batch.BatchCoalescer;
import com.gpumod.mod.compat.ChunkyIntegration;
import com.gpumod.mod.density.DensityTranspiler;
import com.gpumod.mod.density.NoiseTable;
import com.gpumod.mod.density.SplineTable;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import org.jocl.CL;
import org.jocl.NativePointerObject;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_context;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;

public final class DensityProgram
implements AutoCloseable {
    private static final int WORK_GROUP = 64;
    private final GPUEngine engine;
    private final DensityTranspiler.Program transpiled;
    private final String kernelName;
    private final String programKey;
    private cl_mem permBuffer;
    private cl_mem offsetBuffer;
    private cl_mem amplitudeBuffer;
    private cl_mem splineKinds;
    private cl_mem splineConstants;
    private cl_mem splineSlots;
    private cl_mem splineStarts;
    private cl_mem splineCounts;
    private cl_mem splineLocations;
    private cl_mem splineDerivatives;
    private cl_mem splineChildren;
    private final ThreadLocal<Scratch> scratch = ThreadLocal.withInitial(Scratch::new);
    private final Queue<Scratch> allScratch = new ConcurrentLinkedQueue<Scratch>();
    private final BatchCoalescer<FillRequest, Boolean> coalescer;
    private final AtomicLong dispatches = new AtomicLong();
    private final AtomicLong pointsComputed = new AtomicLong();
    private volatile boolean compiled;
    private volatile boolean closed;

    public DensityProgram(GPUEngine engine, DensityTranspiler.Program program, String label) {
        this.engine = engine;
        this.transpiled = program;
        this.kernelName = DensityProgram.uniqueKernelName(label);
        this.programKey = "generated:density:" + label;
        GPUConfig config = GPUConfig.getInstance();
        BatchCoalescer batchCoalescer = this.coalescer = config.chunkGenMaxBatch > 1 ? new BatchCoalescer(config.chunkGenMaxBatch, config.chunkGenMinLingerMicros * 1000L, config.chunkGenMaxLingerMicros * 1000L, this::runBatch) : null;
        if (this.coalescer != null) {
            this.coalescer.setBulkModeSignal(ChunkyIntegration::isPregenerationRunning);
        }
    }

    public String label() {
        return this.kernelName;
    }

    public boolean isBlendSensitive() {
        return this.transpiled.blendSensitive();
    }

    public synchronized void ensureCompiled() {
        if (this.compiled || this.closed) {
            return;
        }
        String source = this.transpiled.source().replace("__kernel void density_fill", "__kernel void " + this.kernelName);
        this.engine.getKernelManager().loadGeneratedProgram(this.programKey, source, "-cl-fp32-correctly-rounded-divide-sqrt", this.kernelName);
        NoiseTable noise = this.transpiled.noiseTable();
        SplineTable splines = this.transpiled.splineTable();
        this.permBuffer = this.uploadBytes(noise.permutations());
        this.offsetBuffer = this.uploadDoubles(noise.offsets());
        this.amplitudeBuffer = this.uploadDoubles(noise.amplitudes());
        this.splineKinds = this.uploadInts(splines.kinds());
        this.splineConstants = this.uploadFloats(splines.constants());
        this.splineSlots = this.uploadInts(splines.coordSlots());
        this.splineStarts = this.uploadInts(splines.pointStarts());
        this.splineCounts = this.uploadInts(splines.pointCounts());
        this.splineLocations = this.uploadFloats(splines.locations());
        this.splineDerivatives = this.uploadFloats(splines.derivatives());
        this.splineChildren = this.uploadInts(splines.children());
        this.compiled = true;
    }

    private static String uniqueKernelName(String label) {
        StringBuilder name = new StringBuilder("density_fill_");
        for (int i = 0; i < label.length(); ++i) {
            char c = label.charAt(i);
            name.append(Character.isLetterOrDigit(c) ? c : (char)'_');
        }
        return name.toString();
    }

    private List<Boolean> runBatch(List<FillRequest> batch) {
        int total = 0;
        for (FillRequest request : batch) {
            total += request.count();
        }
        int[] merged = new int[total * 3];
        int at = 0;
        for (FillRequest request : batch) {
            System.arraycopy(request.positions(), 0, merged, at * 3, request.count() * 3);
            at += request.count();
        }
        double[] results = new double[total];
        this.dispatch(merged, total, results);
        at = 0;
        for (FillRequest request : batch) {
            System.arraycopy(results, at, request.out(), 0, request.count());
            at += request.count();
        }
        return Collections.nCopies(batch.size(), Boolean.TRUE);
    }

    public void fill(int[] positions, int count, double[] out) {
        if (this.closed) {
            throw new IllegalStateException("density program is closed");
        }
        if (count <= 0) {
            return;
        }
        if (!this.compiled) {
            this.ensureCompiled();
        }
        if (this.coalescer == null) {
            this.dispatch(positions, count, out);
            return;
        }
        this.coalescer.submit(new FillRequest(positions, count, out));
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private void dispatch(int[] positions, int count, double[] out) {
        String name = this.kernelName;
        cl_kernel kernel = this.engine.getKernelManager().borrowKernel(name);
        cl_command_queue queue = this.engine.getQueue("chunkgen");
        try {
            Scratch staging = this.staging(count);
            cl_mem positionBuffer = staging.positions;
            cl_mem outputBuffer = staging.output;
            ByteBuffer host = staging.host;
            host.clear();
            host.asIntBuffer().put(positions, 0, count * 3);
            DensityProgram.checkError(CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)positionBuffer, (boolean)true, (long)0L, (long)((long)count * 3L * 4L), (Pointer)Pointer.to((Buffer)host), (int)0, null, null), "upload sample positions");
            int arg = 0;
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)positionBuffer));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)outputBuffer));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.permBuffer));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.offsetBuffer));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.amplitudeBuffer));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineKinds));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineConstants));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineSlots));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineStarts));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineCounts));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineLocations));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineDerivatives));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg++, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)this.splineChildren));
            CL.clSetKernelArg((cl_kernel)kernel, (int)arg, (long)4L, (Pointer)Pointer.to((int[])new int[]{count}));
            long[] global = new long[]{((long)(count + 64) - 1L) / 64L * 64L};
            long[] local = new long[]{64L};
            DensityProgram.checkError(CL.clEnqueueNDRangeKernel((cl_command_queue)queue, (cl_kernel)kernel, (int)1, null, (long[])global, (long[])local, (int)0, null, null), "dispatch density kernel");
            host.clear();
            DensityProgram.checkError(CL.clEnqueueReadBuffer((cl_command_queue)queue, (cl_mem)outputBuffer, (boolean)true, (long)0L, (long)((long)count * 8L), (Pointer)Pointer.to((Buffer)host), (int)0, null, null), "read density output");
            host.rewind();
            host.asDoubleBuffer().get(out, 0, count);
            this.dispatches.incrementAndGet();
            this.pointsComputed.addAndGet(count);
        }
        finally {
            this.engine.getKernelManager().releaseKernel(name, kernel);
        }
    }

    private Scratch staging(int count) {
        Scratch staging = this.scratch.get();
        if (staging.capacity >= count && staging.positions != null) {
            return staging;
        }
        this.releaseScratch(staging);
        int capacity = Math.max(64, Integer.highestOneBit(count - 1) * 2);
        int[] err = new int[1];
        staging.positions = CL.clCreateBuffer((cl_context)this.engine.getContext(), (long)4L, (long)((long)capacity * 3L * 4L), null, (int[])err);
        DensityProgram.checkError(err[0], "allocate sample positions");
        staging.output = CL.clCreateBuffer((cl_context)this.engine.getContext(), (long)2L, (long)((long)capacity * 8L), null, (int[])err);
        DensityProgram.checkError(err[0], "allocate density output");
        staging.host = ByteBuffer.allocateDirect(capacity * 3 * 4).order(ByteOrder.nativeOrder());
        staging.capacity = capacity;
        this.allScratch.add(staging);
        return staging;
    }

    private void releaseScratch(Scratch staging) {
        if (staging.positions != null) {
            CL.clReleaseMemObject((cl_mem)staging.positions);
            staging.positions = null;
        }
        if (staging.output != null) {
            CL.clReleaseMemObject((cl_mem)staging.output);
            staging.output = null;
        }
        this.allScratch.remove(staging);
        staging.capacity = 0;
    }

    public long dispatchCount() {
        return this.dispatches.get();
    }

    public long pointCount() {
        return this.pointsComputed.get();
    }

    @Override
    public synchronized void close() {
        if (this.closed) {
            return;
        }
        this.closed = true;
        if (!this.compiled) {
            return;
        }
        for (Scratch staging : this.allScratch) {
            if (staging.positions != null) {
                CL.clReleaseMemObject((cl_mem)staging.positions);
                staging.positions = null;
            }
            if (staging.output != null) {
                CL.clReleaseMemObject((cl_mem)staging.output);
                staging.output = null;
            }
            staging.capacity = 0;
        }
        this.allScratch.clear();
        for (cl_mem buffer : new cl_mem[]{this.permBuffer, this.offsetBuffer, this.amplitudeBuffer, this.splineKinds, this.splineConstants, this.splineSlots, this.splineStarts, this.splineCounts, this.splineLocations, this.splineDerivatives, this.splineChildren}) {
            if (buffer == null) continue;
            CL.clReleaseMemObject((cl_mem)buffer);
        }
        this.engine.getKernelManager().unloadProgram(this.programKey, this.kernelName);
    }

    private cl_mem uploadBytes(byte[] values) {
        byte[] data = values.length == 0 ? new byte[1] : values;
        ByteBuffer host = ByteBuffer.allocateDirect(data.length).order(ByteOrder.nativeOrder());
        host.put(data).rewind();
        return this.uploadHost(host, data.length);
    }

    private cl_mem uploadDoubles(double[] values) {
        double[] data = values.length == 0 ? new double[1] : values;
        ByteBuffer host = ByteBuffer.allocateDirect(data.length * 8).order(ByteOrder.nativeOrder());
        host.asDoubleBuffer().put(data);
        return this.uploadHost(host, (long)data.length * 8L);
    }

    private cl_mem uploadFloats(float[] values) {
        float[] data = values.length == 0 ? new float[1] : values;
        ByteBuffer host = ByteBuffer.allocateDirect(data.length * 4).order(ByteOrder.nativeOrder());
        host.asFloatBuffer().put(data);
        return this.uploadHost(host, (long)data.length * 4L);
    }

    private cl_mem uploadInts(int[] values) {
        return this.uploadInts(values, values.length);
    }

    private cl_mem uploadInts(int[] values, int length) {
        int used = Math.max(1, length);
        ByteBuffer host = ByteBuffer.allocateDirect(used * 4).order(ByteOrder.nativeOrder());
        host.asIntBuffer().put(values, 0, length);
        return this.uploadHost(host, (long)used * 4L);
    }

    private cl_mem uploadHost(ByteBuffer host, long sizeBytes) {
        int[] err = new int[1];
        cl_mem buffer = CL.clCreateBuffer((cl_context)this.engine.getContext(), (long)36L, (long)sizeBytes, (Pointer)Pointer.to((Buffer)host), (int[])err);
        DensityProgram.checkError(err[0], "upload density table");
        return buffer;
    }

    private static void checkError(int code, String what) {
        if (code != 0) {
            throw new IllegalStateException("OpenCL failed to " + what + ": " + code);
        }
    }

    private record FillRequest(int[] positions, int count, double[] out) {
    }

    private static final class Scratch {
        cl_mem positions;
        cl_mem output;
        int capacity;
        ByteBuffer host;

        private Scratch() {
        }
    }
}

