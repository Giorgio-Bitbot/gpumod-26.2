/*
 * Decompiled with CFR 0.152.
 */
package com.gpumod.mod.batch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

public final class BatchCoalescer<Q, R> {
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition joined = this.lock.newCondition();
    private final Condition published = this.lock.newCondition();
    private final Function<List<Q>, List<R>> processor;
    private volatile BooleanSupplier bulkMode = () -> false;
    private final int maxBatch;
    private final long minLingerNanos;
    private final long maxLingerNanos;
    private final List<Q> pending = new ArrayList<Q>();
    private final Map<Long, Completed<R>> completed = new HashMap<Long, Completed<R>>();
    private long generation;
    private long lingerNanos;
    private volatile long batches;
    private volatile long items;
    private volatile int largestBatch;
    private final Object NOT_READY = new Object();

    public BatchCoalescer(int maxBatch, long minLinger, long maxLinger, Function<List<Q>, List<R>> processor) {
        this.maxBatch = Math.max(1, maxBatch);
        this.minLingerNanos = minLinger;
        this.maxLingerNanos = Math.max(minLinger, maxLinger);
        this.lingerNanos = minLinger;
        this.processor = processor;
    }

    public long batches() {
        return this.batches;
    }

    public long items() {
        return this.items;
    }

    public int largestBatch() {
        return this.largestBatch;
    }

    public void setBulkModeSignal(BooleanSupplier signal) {
        this.bulkMode = signal;
    }

    public double lingerMillis() {
        return (double)this.lingerNanos / 1000000.0;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public R submit(Q request) {
        this.lock.lock();
        try {
            List<R> results;
            long myGeneration = this.generation;
            int index = this.pending.size();
            this.pending.add(request);
            if (index > 0) {
                if (this.pending.size() >= this.maxBatch) {
                    this.joined.signalAll();
                }
                while (true) {
                    R result;
                    if ((result = this.takeSlot(myGeneration, index)) != this.NOT_READY) {
                        R r = result;
                        return r;
                    }
                    this.published.awaitUninterruptibly();
                }
            }
            if (this.maxBatch > 1) {
                long remaining;
                long l = remaining = this.bulkMode.getAsBoolean() ? this.maxLingerNanos : this.lingerNanos;
                while (this.pending.size() < this.maxBatch && remaining > 0L) {
                    try {
                        remaining = this.joined.awaitNanos(remaining);
                    }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            ArrayList<Q> batch = new ArrayList<Q>(this.pending);
            this.pending.clear();
            ++this.generation;
            this.adaptWindow(batch.size());
            this.recordStats(batch.size());
            this.lock.unlock();
            try {
                results = this.processor.apply(batch);
            }
            catch (RuntimeException e) {
                List results2 = List.of();
                this.lock.lock();
                try {
                    this.publish(myGeneration, batch.size(), results2);
                }
                finally {
                    this.lock.unlock();
                }
                throw e;
            }
            this.lock.lock();
            this.publish(myGeneration, batch.size(), results);
            R own = this.takeSlot(myGeneration, index);
            R r = own == this.NOT_READY ? null : (R)own;
            return r;
        }
        finally {
            if (this.lock.isHeldByCurrentThread()) {
                this.lock.unlock();
            }
        }
    }

    private void adaptWindow(int batchSize) {
        this.lingerNanos = batchSize > 1 ? Math.min(this.maxLingerNanos, this.lingerNanos + this.lingerNanos / 2L + 1L) : Math.max(this.minLingerNanos, this.lingerNanos - this.lingerNanos / 4L);
    }

    private void recordStats(int batchSize) {
        ++this.batches;
        this.items += (long)batchSize;
        if (batchSize > this.largestBatch) {
            this.largestBatch = batchSize;
        }
    }

    private void publish(long forGeneration, int count, List<R> results) {
        ArrayList<Object> slots = new ArrayList<Object>(count);
        for (int i = 0; i < count; ++i) {
            slots.add(i < results.size() ? (Object)results.get(i) : null);
        }
        this.completed.put(forGeneration, new Completed(slots, count));
        this.published.signalAll();
    }

    private R takeSlot(long forGeneration, int index) {
        R value;
        Completed<R> batch = this.completed.get(forGeneration);
        if (batch == null) {
            return (R)this.NOT_READY;
        }
        Object object = value = index < batch.slots.size() ? batch.slots.set(index, null) : null;
        if (--batch.outstanding == 0) {
            this.completed.remove(forGeneration);
        }
        return value;
    }

    private static final class Completed<R> {
        private final List<R> slots;
        private int outstanding;

        Completed(List<R> slots, int outstanding) {
            this.slots = slots;
            this.outstanding = outstanding;
        }
    }
}

