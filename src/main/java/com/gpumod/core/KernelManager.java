/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.jocl.CL
 *  org.jocl.Pointer
 *  org.jocl.cl_context
 *  org.jocl.cl_device_id
 *  org.jocl.cl_kernel
 *  org.jocl.cl_program
 */
package com.gpumod.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jocl.CL;
import org.jocl.Pointer;
import org.jocl.cl_context;
import org.jocl.cl_device_id;
import org.jocl.cl_kernel;
import org.jocl.cl_program;

public class KernelManager {
    private final cl_context context;
    private final cl_device_id device;
    private final ConcurrentHashMap<String, cl_program> programs;
    private final ConcurrentHashMap<String, cl_kernel> kernels;
    private final ConcurrentHashMap<String, cl_program> kernelPrograms = new ConcurrentHashMap();
    private final ConcurrentHashMap<String, ConcurrentLinkedQueue<cl_kernel>> kernelPool = new ConcurrentHashMap();
    private final ConcurrentLinkedQueue<cl_kernel> allPooled = new ConcurrentLinkedQueue();
    private static final String BUILD_OPTIONS = "-cl-fast-relaxed-math -cl-mad-enable";
    public static final String EXACT_BUILD_OPTIONS = "-cl-fp32-correctly-rounded-divide-sqrt";

    public KernelManager(cl_context context, cl_device_id device) {
        this.context = context;
        this.device = device;
        this.programs = new ConcurrentHashMap();
        this.kernels = new ConcurrentHashMap();
    }

    public void loadProgram(String resourcePath, String ... kernelNames) {
        this.buildProgram(resourcePath, this.readResource(resourcePath), BUILD_OPTIONS, kernelNames);
    }

    public void loadGeneratedProgram(String key, String source, String buildOptions, String ... kernelNames) {
        this.buildProgram(key, source, buildOptions, kernelNames);
    }

    public void unloadProgram(String key, String ... kernelNames) {
        for (String kernelName : kernelNames) {
            cl_kernel kernel = this.kernels.remove(kernelName);
            if (kernel != null) {
                CL.clReleaseKernel((cl_kernel)kernel);
            }
            this.kernelPrograms.remove(kernelName);
            ConcurrentLinkedQueue<cl_kernel> pool = this.kernelPool.remove(kernelName);
            if (pool == null) continue;
            for (cl_kernel pooled : pool) {
                this.allPooled.remove(pooled);
                CL.clReleaseKernel((cl_kernel)pooled);
            }
        }
        cl_program program = this.programs.remove(key);
        if (program != null) {
            CL.clReleaseProgram((cl_program)program);
        }
    }

    private void buildProgram(String key, String source, String buildOptions, String ... kernelNames) {
        int[] errCode = new int[1];
        cl_program program = CL.clCreateProgramWithSource((cl_context)this.context, (int)1, (String[])new String[]{source}, (long[])new long[]{source.length()}, (int[])errCode);
        if (errCode[0] != 0) {
            throw new RuntimeException("Failed to create program from " + key + ": " + errCode[0]);
        }
        int buildResult = CL.clBuildProgram((cl_program)program, (int)1, (cl_device_id[])new cl_device_id[]{this.device}, (String)buildOptions, null, null);
        if (buildResult != 0) {
            String buildLog = this.getBuildLog(program);
            throw new RuntimeException("Failed to compile " + key + ":\n" + buildLog);
        }
        this.programs.put(key, program);
        for (String kernelName : kernelNames) {
            cl_kernel kernel = CL.clCreateKernel((cl_program)program, (String)kernelName, (int[])errCode);
            if (errCode[0] != 0) {
                throw new RuntimeException("Failed to create kernel '" + kernelName + "' from " + key + ": " + errCode[0]);
            }
            this.kernels.put(kernelName, kernel);
            this.kernelPrograms.put(kernelName, program);
        }
    }

    public cl_kernel getKernel(String kernelName) {
        cl_kernel kernel = this.kernels.get(kernelName);
        if (kernel == null) {
            throw new IllegalStateException("Kernel not loaded: " + kernelName);
        }
        return kernel;
    }

    public cl_kernel borrowKernel(String kernelName) {
        ConcurrentLinkedQueue pool = this.kernelPool.computeIfAbsent(kernelName, k -> new ConcurrentLinkedQueue());
        cl_kernel pooled = (cl_kernel)pool.poll();
        if (pooled != null) {
            return pooled;
        }
        cl_program program = this.kernelPrograms.get(kernelName);
        if (program == null) {
            throw new IllegalStateException("Kernel not loaded: " + kernelName);
        }
        int[] errCode = new int[1];
        cl_kernel created = CL.clCreateKernel((cl_program)program, (String)kernelName, (int[])errCode);
        if (errCode[0] != 0) {
            throw new RuntimeException("Failed to create pooled kernel '" + kernelName + "': " + errCode[0]);
        }
        this.allPooled.add(created);
        return created;
    }

    public void releaseKernel(String kernelName, cl_kernel kernel) {
        ConcurrentLinkedQueue<cl_kernel> pool = this.kernelPool.get(kernelName);
        if (pool != null) {
            pool.offer(kernel);
        }
    }

    public boolean hasKernel(String kernelName) {
        return this.kernels.containsKey(kernelName);
    }

    private String getBuildLog(cl_program program) {
        long[] logSize = new long[1];
        CL.clGetProgramBuildInfo((cl_program)program, (cl_device_id)this.device, (int)4483, (long)0L, null, (long[])logSize);
        byte[] logData = new byte[(int)logSize[0]];
        CL.clGetProgramBuildInfo((cl_program)program, (cl_device_id)this.device, (int)4483, (long)logData.length, (Pointer)Pointer.to((byte[])logData), null);
        return new String(logData, StandardCharsets.UTF_8).trim();
    }

    private String readResource(String path) {
        String string;
        block9: {
            InputStream is = this.getClass().getResourceAsStream(path);
            try {
                if (is == null) {
                    throw new RuntimeException("Kernel resource not found: " + path);
                }
                string = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                if (is == null) break block9;
            }
            catch (Throwable throwable) {
                try {
                    if (is != null) {
                        try {
                            is.close();
                        }
                        catch (Throwable throwable2) {
                            throwable.addSuppressed(throwable2);
                        }
                    }
                    throw throwable;
                }
                catch (IOException e) {
                    throw new RuntimeException("Failed to read kernel resource: " + path, e);
                }
            }
            is.close();
        }
        return string;
    }

    public void shutdown() {
        for (cl_kernel kernel : this.kernels.values()) {
            CL.clReleaseKernel((cl_kernel)kernel);
        }
        for (cl_kernel kernel : this.allPooled) {
            CL.clReleaseKernel((cl_kernel)kernel);
        }
        this.allPooled.clear();
        this.kernelPool.clear();
        this.kernelPrograms.clear();
        for (cl_program program : this.programs.values()) {
            CL.clReleaseProgram((cl_program)program);
        }
        this.kernels.clear();
        this.programs.clear();
    }
}

