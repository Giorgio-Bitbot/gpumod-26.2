/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.jocl.CL
 *  org.jocl.Pointer
 *  org.jocl.cl_device_id
 */
package com.gpumod.core;

import org.jocl.CL;
import org.jocl.Pointer;
import org.jocl.cl_device_id;

public class GPUCapabilities {
    private final long maxWorkGroupSize;
    private final int maxComputeUnits;
    private final long globalMemSize;
    private final long localMemSize;
    private final long maxBufferAllocSize;
    private final boolean unifiedMemory;
    private final String deviceName;
    private final String deviceVendor;

    public GPUCapabilities(cl_device_id device) {
        this.maxWorkGroupSize = GPUCapabilities.getLongParam(device, 4100);
        this.maxComputeUnits = GPUCapabilities.getIntParam(device, 4098);
        this.globalMemSize = GPUCapabilities.getLongParam(device, 4127);
        this.localMemSize = GPUCapabilities.getLongParam(device, 4131);
        this.maxBufferAllocSize = GPUCapabilities.getLongParam(device, 4112);
        this.unifiedMemory = GPUCapabilities.getIntParam(device, 4149) != 0;
        this.deviceName = GPUCapabilities.getStringParam(device, 4139);
        this.deviceVendor = GPUCapabilities.getStringParam(device, 4140);
    }

    private static long getLongParam(cl_device_id device, int param) {
        long[] value = new long[1];
        CL.clGetDeviceInfo((cl_device_id)device, (int)param, (long)8L, (Pointer)Pointer.to((long[])value), null);
        return value[0];
    }

    private static int getIntParam(cl_device_id device, int param) {
        int[] value = new int[1];
        CL.clGetDeviceInfo((cl_device_id)device, (int)param, (long)4L, (Pointer)Pointer.to((int[])value), null);
        return value[0];
    }

    private static String getStringParam(cl_device_id device, int param) {
        long[] size = new long[1];
        CL.clGetDeviceInfo((cl_device_id)device, (int)param, (long)0L, null, (long[])size);
        byte[] buffer = new byte[(int)size[0]];
        CL.clGetDeviceInfo((cl_device_id)device, (int)param, (long)buffer.length, (Pointer)Pointer.to((byte[])buffer), null);
        return new String(buffer, 0, buffer.length - 1).trim();
    }

    public long getMaxWorkGroupSize() {
        return this.maxWorkGroupSize;
    }

    public int getMaxComputeUnits() {
        return this.maxComputeUnits;
    }

    public long getGlobalMemSize() {
        return this.globalMemSize;
    }

    public long getLocalMemSize() {
        return this.localMemSize;
    }

    public long getMaxBufferAllocSize() {
        return this.maxBufferAllocSize;
    }

    public boolean isUnifiedMemory() {
        return this.unifiedMemory;
    }

    public String getDeviceName() {
        return this.deviceName;
    }

    public String getDeviceVendor() {
        return this.deviceVendor;
    }

    public long clampWorkGroupSize(long desired) {
        return Math.min(desired, this.maxWorkGroupSize);
    }

    public String toString() {
        return String.format("GPU[%s %s] CU=%d, VRAM=%.0fMB, LocalMem=%dKB, Unified=%b", this.deviceVendor, this.deviceName, this.maxComputeUnits, (double)this.globalMemSize / 1048576.0, this.localMemSize / 1024L, this.unifiedMemory);
    }
}

