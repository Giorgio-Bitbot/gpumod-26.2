/*
 * Decompiled with CFR 0.152.
 */
package com.gpumod.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

public class ComputePipeline<R, T> {
    private final ReentrantLock lock = new ReentrantLock();
    private List<R> pendingRequests = new ArrayList<R>();
    private List<CompletableFuture<T>> pendingFutures = new ArrayList<CompletableFuture<T>>();
    private final BatchProcessor<R, T> processor;
    private final int minBatchSize;

    public ComputePipeline(BatchProcessor<R, T> processor, int minBatchSize) {
        this.processor = processor;
        this.minBatchSize = minBatchSize;
    }

    public CompletableFuture<T> enqueue(R request) {
        CompletableFuture future = new CompletableFuture();
        this.lock.lock();
        try {
            this.pendingRequests.add(request);
            this.pendingFutures.add(future);
        }
        finally {
            this.lock.unlock();
        }
        return future;
    }

    public int getPendingCount() {
        this.lock.lock();
        try {
            int n;
            int n2 = n = this.pendingRequests.size();
            return n2;
        }
        finally {
            this.lock.unlock();
        }
    }

    public void flush() {
        List<CompletableFuture<T>> futures;
        List<R> requests;
        this.lock.lock();
        try {
            if (this.pendingRequests.isEmpty()) {
                return;
            }
            requests = this.pendingRequests;
            futures = this.pendingFutures;
            this.pendingRequests = new ArrayList<R>();
            this.pendingFutures = new ArrayList<CompletableFuture<T>>();
        }
        finally {
            this.lock.unlock();
        }
        if (requests.size() < this.minBatchSize) {
            for (CompletableFuture<Object> completableFuture : futures) {
                completableFuture.complete(null);
            }
            return;
        }
        try {
            int i;
            List<T> results = this.processor.processBatch(requests);
            int n = Math.min(futures.size(), results == null ? 0 : results.size());
            for (i = 0; i < n; ++i) {
                futures.get(i).complete(results.get(i));
            }
            for (i = n; i < futures.size(); ++i) {
                futures.get(i).complete(null);
            }
        }
        catch (Exception e) {
            for (CompletableFuture<T> f : futures) {
                f.completeExceptionally(e);
            }
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public void flushWithCallback(Consumer<List<T>> callback) {
        List<CompletableFuture<T>> futures;
        List<R> requests;
        this.lock.lock();
        try {
            if (this.pendingRequests.isEmpty()) {
                return;
            }
            requests = this.pendingRequests;
            futures = this.pendingFutures;
            this.pendingRequests = new ArrayList<R>();
            this.pendingFutures = new ArrayList<CompletableFuture<T>>();
        }
        finally {
            this.lock.unlock();
        }
        if (requests.size() < this.minBatchSize) {
            for (CompletableFuture<Object> completableFuture : futures) {
                completableFuture.complete(null);
            }
            return;
        }
        try {
            int i;
            List<T> results = this.processor.processBatch(requests);
            int n = Math.min(futures.size(), results == null ? 0 : results.size());
            for (i = 0; i < n; ++i) {
                futures.get(i).complete(results.get(i));
            }
            for (i = n; i < futures.size(); ++i) {
                futures.get(i).complete(null);
            }
            callback.accept(results);
        }
        catch (Exception e) {
            for (CompletableFuture<T> f : futures) {
                f.completeExceptionally(e);
            }
        }
    }

    @FunctionalInterface
    public static interface BatchProcessor<R, T> {
        public List<T> processBatch(List<R> var1);
    }
}

