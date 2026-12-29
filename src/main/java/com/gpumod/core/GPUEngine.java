/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.jocl.CL
 *  org.jocl.cl_command_queue
 *  org.jocl.cl_context
 *  org.jocl.cl_context_properties
 *  org.jocl.cl_device_id
 *  org.jocl.cl_platform_id
 *  org.jocl.cl_queue_properties
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.gpumod.core;

import com.gpumod.core.BufferPool;
import com.gpumod.core.GPUCapabilities;
import com.gpumod.core.KernelManager;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.jocl.CL;
import org.jocl.cl_command_queue;
import org.jocl.cl_context;
import org.jocl.cl_context_properties;
import org.jocl.cl_device_id;
import org.jocl.cl_platform_id;
import org.jocl.cl_queue_properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GPUEngine {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static GPUEngine instance;
    private cl_context context;
    private cl_device_id device;
    private GPUCapabilities capabilities;
    private KernelManager kernelManager;
    private BufferPool bufferPool;
    private volatile boolean available;
    private final ConcurrentHashMap<String, cl_command_queue> queues = new ConcurrentHashMap();
    private final ExecutorService executor = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "GPUMod-Dispatch");
        t.setDaemon(true);
        return t;
    });
    public static final String QUEUE_CHUNK_GEN = "chunkgen";
    public static final String QUEUE_LIGHTING = "lighting";
    public static final String QUEUE_PATHFINDING = "pathfinding";
    public static final String QUEUE_PHYSICS = "physics";
    public static final String QUEUE_GENERAL = "general";

    private GPUEngine() {
    }

    public static synchronized GPUEngine getInstance() {
        if (instance == null) {
            instance = new GPUEngine();
        }
        return instance;
    }

    public boolean initialize() {
        try {
            cl_device_id[] devices;
            int result;
            int[] numDevices;
            CL.setExceptionsEnabled((boolean)false);
            int[] numPlatforms = new int[1];
            CL.clGetPlatformIDs((int)0, null, (int[])numPlatforms);
            if (numPlatforms[0] == 0) {
                LOGGER.warn("[GPUMod] No OpenCL platforms found");
                this.available = false;
                return false;
            }
            cl_platform_id[] platforms = new cl_platform_id[numPlatforms[0]];
            CL.clGetPlatformIDs((int)platforms.length, (cl_platform_id[])platforms, null);
            cl_device_id selectedDevice = null;
            cl_platform_id selectedPlatform = null;
            for (cl_platform_id platform : platforms) {
                numDevices = new int[1];
                result = CL.clGetDeviceIDs((cl_platform_id)platform, (long)4L, (int)0, null, (int[])numDevices);
                if (result != 0 || numDevices[0] <= 0) continue;
                devices = new cl_device_id[numDevices[0]];
                CL.clGetDeviceIDs((cl_platform_id)platform, (long)4L, (int)devices.length, (cl_device_id[])devices, null);
                selectedDevice = devices[0];
                selectedPlatform = platform;
                break;
            }
            if (selectedDevice == null) {
                for (cl_platform_id platform : platforms) {
                    numDevices = new int[1];
                    result = CL.clGetDeviceIDs((cl_platform_id)platform, (long)-1L, (int)0, null, (int[])numDevices);
                    if (result != 0 || numDevices[0] <= 0) continue;
                    devices = new cl_device_id[numDevices[0]];
                    CL.clGetDeviceIDs((cl_platform_id)platform, (long)-1L, (int)devices.length, (cl_device_id[])devices, null);
                    selectedDevice = devices[0];
                    selectedPlatform = platform;
                    break;
                }
            }
            if (selectedDevice == null) {
                LOGGER.warn("[GPUMod] No OpenCL devices found");
                this.available = false;
                return false;
            }
            this.device = selectedDevice;
            this.capabilities = new GPUCapabilities(this.device);
            LOGGER.info("[GPUMod] Found GPU: " + String.valueOf(this.capabilities));
            cl_context_properties contextProps = new cl_context_properties();
            contextProps.addProperty(4228L, selectedPlatform);
            int[] errCode = new int[1];
            this.context = CL.clCreateContext((cl_context_properties)contextProps, (int)1, (cl_device_id[])new cl_device_id[]{this.device}, null, null, (int[])errCode);
            if (errCode[0] != 0) {
                LOGGER.error("[GPUMod] Failed to create CL context: " + errCode[0]);
                this.available = false;
                return false;
            }
            String[] categories = new String[]{QUEUE_CHUNK_GEN, QUEUE_LIGHTING, QUEUE_PATHFINDING, QUEUE_PHYSICS, QUEUE_GENERAL};
            for (String category : categories) {
                cl_queue_properties queueProps = new cl_queue_properties();
                cl_command_queue queue = CL.clCreateCommandQueueWithProperties((cl_context)this.context, (cl_device_id)this.device, (cl_queue_properties)queueProps, (int[])errCode);
                if (errCode[0] != 0) {
                    queue = CL.clCreateCommandQueue((cl_context)this.context, (cl_device_id)this.device, (long)0L, (int[])errCode);
                }
                if (errCode[0] != 0) {
                    LOGGER.error("[GPUMod] Failed to create command queue '" + category + "': " + errCode[0]);
                    this.available = false;
                    return false;
                }
                this.queues.put(category, queue);
            }
            this.bufferPool = new BufferPool(this.context, this.capabilities.isUnifiedMemory());
            this.kernelManager = new KernelManager(this.context, this.device);
            this.loadAllKernels();
            this.available = true;
            LOGGER.info("[GPUMod] GPU engine initialized successfully!");
            return true;
        }
        catch (NoClassDefFoundError | UnsatisfiedLinkError e) {
            String reason = String.valueOf(e.getMessage());
            int firstLine = reason.indexOf(10);
            LOGGER.warn("[GPUMod] No OpenCL runtime available on this machine ({}). Every task stays on the CPU; the server is unaffected.", (Object)(firstLine > 0 ? reason.substring(0, firstLine) : reason));
            this.available = false;
            return false;
        }
        catch (Throwable e) {
            LOGGER.error("[GPUMod] GPU initialization failed: " + e.getMessage());
            this.available = false;
            return false;
        }
    }

    private void loadAllKernels() {
        this.kernelManager.loadProgram("/kernels/lighting.cl", "propagate_block_light", "propagate_sky_light", "init_sky_light");
        this.kernelManager.loadProgram("/kernels/pathfinding.cl", "batch_pathfind");
        this.kernelManager.loadProgram("/kernels/explosion.cl", "explosion_raytrace");
        this.kernelManager.loadProgram("/kernels/redstone.cl", "redstone_propagate");
        this.kernelManager.loadProgram("/kernels/random_tick.cl", "process_random_ticks");
        this.kernelManager.loadProgram("/kernels/structure_gen.cl", "compute_feature_positions");
        this.kernelManager.loadProgram("/kernels/entity_physics.cl", "update_entity_physics");
    }

    public cl_command_queue getQueue(String category) {
        cl_command_queue queue = this.queues.get(category);
        if (queue == null) {
            return this.queues.get(QUEUE_GENERAL);
        }
        return queue;
    }

    public cl_context getContext() {
        return this.context;
    }

    public cl_device_id getDevice() {
        return this.device;
    }

    public GPUCapabilities getCapabilities() {
        return this.capabilities;
    }

    public KernelManager getKernelManager() {
        return this.kernelManager;
    }

    public BufferPool getBufferPool() {
        return this.bufferPool;
    }

    public boolean isAvailable() {
        return this.available;
    }

    public ExecutorService getExecutor() {
        return this.executor;
    }

    public void shutdown() {
        LOGGER.info("[GPUMod] Shutting down GPU engine...");
        this.available = false;
        this.executor.shutdown();
        try {
            this.executor.awaitTermination(5L, TimeUnit.SECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        GPUEngine.release("kernels", () -> {
            if (this.kernelManager != null) {
                this.kernelManager.shutdown();
            }
        });
        GPUEngine.release("buffer pool", () -> {
            if (this.bufferPool != null) {
                this.bufferPool.shutdown();
            }
        });
        for (cl_command_queue queue : this.queues.values()) {
            GPUEngine.release("command queue", () -> CL.clReleaseCommandQueue((cl_command_queue)queue));
        }
        this.queues.clear();
        GPUEngine.release("context", () -> {
            if (this.context != null) {
                CL.clReleaseContext((cl_context)this.context);
            }
        });
        LOGGER.info("[GPUMod] GPU engine shut down.");
    }

    private static void release(String what, Runnable action) {
        try {
            action.run();
        }
        catch (Throwable e) {
            LOGGER.warn("[GPUMod] Failed to release {}: {}", (Object)what, (Object)e.toString());
        }
    }
}

