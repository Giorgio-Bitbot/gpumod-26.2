/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.jocl.CL
 *  org.jocl.cl_context
 *  org.jocl.cl_mem
 */
package com.gpumod.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jocl.CL;
import org.jocl.cl_context;
import org.jocl.cl_mem;

public class BufferPool {
    private static final int[] BUCKET_SIZES = new int[]{4096, 16384, 65536, 262144, 0x100000, 0x400000, 0x1000000};
    private final cl_context context;
    private final boolean unifiedMemory;
    private final ConcurrentHashMap<Integer, ConcurrentLinkedQueue<cl_mem>> devicePools;
    private final ConcurrentHashMap<Integer, ConcurrentLinkedQueue<ByteBuffer>> hostPools;

    public BufferPool(cl_context context, boolean unifiedMemory) {
        this.context = context;
        this.unifiedMemory = unifiedMemory;
        this.devicePools = new ConcurrentHashMap();
        this.hostPools = new ConcurrentHashMap();
        for (int size : BUCKET_SIZES) {
            this.devicePools.put(size, new ConcurrentLinkedQueue());
            this.hostPools.put(size, new ConcurrentLinkedQueue());
        }
    }

    private int findBucket(long sizeBytes) {
        for (int bucketSize : BUCKET_SIZES) {
            if ((long)bucketSize < sizeBytes) continue;
            return bucketSize;
        }
        return -1;
    }

    public cl_mem acquireDevice(long sizeBytes) {
        int bucket = this.findBucket(sizeBytes);
        if (bucket > 0) {
            ConcurrentLinkedQueue<cl_mem> pool = this.devicePools.get(bucket);
            cl_mem buf = pool.poll();
            if (buf != null) {
                return buf;
            }
            sizeBytes = bucket;
        }
        long flags = 1L;
        if (this.unifiedMemory) {
            flags |= 0x10L;
        }
        int[] errCode = new int[1];
        cl_mem buffer = CL.clCreateBuffer((cl_context)this.context, (long)flags, (long)sizeBytes, null, (int[])errCode);
        if (errCode[0] != 0) {
            throw new RuntimeException("Failed to allocate CL buffer of size " + sizeBytes + ": error " + errCode[0]);
        }
        return buffer;
    }

    public void releaseDevice(cl_mem buffer, long originalRequestSize) {
        ConcurrentLinkedQueue<cl_mem> pool;
        int bucket = this.findBucket(originalRequestSize);
        if (bucket > 0 && (pool = this.devicePools.get(bucket)).size() < 32) {
            pool.offer(buffer);
            return;
        }
        CL.clReleaseMemObject((cl_mem)buffer);
    }

    public ByteBuffer acquireHost(int sizeBytes) {
        int bucket = this.findBucket(sizeBytes);
        if (bucket > 0) {
            ConcurrentLinkedQueue<ByteBuffer> pool = this.hostPools.get(bucket);
            ByteBuffer buf = pool.poll();
            if (buf != null) {
                buf.clear();
                buf.limit(sizeBytes);
                return buf;
            }
            sizeBytes = bucket;
        }
        return ByteBuffer.allocateDirect(sizeBytes).order(ByteOrder.nativeOrder());
    }

    public void releaseHost(ByteBuffer buffer) {
        ConcurrentLinkedQueue<ByteBuffer> pool;
        int bucket = this.findBucket(buffer.capacity());
        if (bucket > 0 && (pool = this.hostPools.get(bucket)).size() < 32) {
            pool.offer(buffer);
            return;
        }
    }

    public void shutdown() {
        for (ConcurrentLinkedQueue<cl_mem> pool : this.devicePools.values()) {
            cl_mem buf;
            while ((buf = pool.poll()) != null) {
                CL.clReleaseMemObject((cl_mem)buf);
            }
        }
        this.devicePools.clear();
        this.hostPools.clear();
    }
}

