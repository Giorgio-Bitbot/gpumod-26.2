/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.Level
 *  org.jocl.CL
 *  org.jocl.NativePointerObject
 *  org.jocl.Pointer
 *  org.jocl.Sizeof
 *  org.jocl.cl_command_queue
 *  org.jocl.cl_kernel
 *  org.jocl.cl_mem
 */
package com.gpumod.mod.task;

import com.gpumod.core.ComputeTask;
import com.gpumod.core.GPUEngine;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.Level;
import org.jocl.CL;
import org.jocl.NativePointerObject;
import org.jocl.Pointer;
import org.jocl.Sizeof;
import org.jocl.cl_command_queue;
import org.jocl.cl_kernel;
import org.jocl.cl_mem;

public class PathfindingTask
extends ComputeTask<PathfindingTask.Input, PathfindingTask.Output> {
    public static final int MAX_PATH_LENGTH = 64;
    private static final int RESULT_INTS_PER_REQUEST = 194;
    private final ThreadLocal<cl_mem> navInFlight = new ThreadLocal();

    public PathfindingTask(GPUEngine engine) {
        super(engine);
    }

    @Override
    public String getQueueCategory() {
        return "pathfinding";
    }

    @Override
    public String getKernelName() {
        return "batch_pathfind";
    }

    @Override
    public int getInputBufferSize(Input input) {
        return input.requests.size() * 8 * 4;
    }

    @Override
    public int getOutputBufferSize(Input input) {
        return input.requests.size() * 194 * 4;
    }

    @Override
    public void marshal(Input input, ByteBuffer buffer) {
        for (PathRequest req : input.requests) {
            buffer.putInt(req.startX);
            buffer.putInt(req.startY);
            buffer.putInt(req.startZ);
            buffer.putInt(req.goalX);
            buffer.putInt(req.goalY);
            buffer.putInt(req.goalZ);
            buffer.putInt(req.entityType);
            buffer.putInt(Float.floatToIntBits(req.stepHeight));
        }
    }

    @Override
    public Output unmarshal(Input input, ByteBuffer buffer) {
        ArrayList<PathResult> results = new ArrayList<PathResult>();
        for (int i = 0; i < input.requests.size(); ++i) {
            int success = buffer.getInt();
            int pathLen = buffer.getInt();
            if (pathLen < 0) {
                pathLen = 0;
            }
            if (pathLen > 64) {
                pathLen = 64;
            }
            int[] wx = new int[pathLen];
            int[] wy = new int[pathLen];
            int[] wz = new int[pathLen];
            for (int j = 0; j < 64; ++j) {
                int x = buffer.getInt();
                int y = buffer.getInt();
                int z = buffer.getInt();
                if (j >= pathLen) continue;
                wx[j] = x;
                wy[j] = y;
                wz[j] = z;
            }
            results.add(new PathResult(success == 1, pathLen, wx, wy, wz));
        }
        return new Output(results);
    }

    @Override
    public long[] getGlobalWorkSize(Input input) {
        return new long[]{input.requests.size()};
    }

    @Override
    protected void setExtraKernelArgs(cl_kernel kernel, Input input, int argIndex) {
        cl_command_queue queue = this.engine.getQueue(this.getQueueCategory());
        int navBytes = input.navGridLength;
        cl_mem navBuffer = this.engine.getBufferPool().acquireDevice(navBytes);
        this.navInFlight.set(navBuffer);
        ByteBuffer hNav = this.engine.getBufferPool().acquireHost(navBytes);
        hNav.put(input.navGrid, 0, navBytes);
        hNav.flip();
        CL.clEnqueueWriteBuffer((cl_command_queue)queue, (cl_mem)navBuffer, (boolean)true, (long)0L, (long)navBytes, (Pointer)Pointer.to((Buffer)hNav), (int)0, null, null);
        this.engine.getBufferPool().releaseHost(hNav);
        CL.clSetKernelArg((cl_kernel)kernel, (int)argIndex, (long)Sizeof.cl_mem, (Pointer)Pointer.to((NativePointerObject)navBuffer));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 1), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridSizeX}));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 2), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridSizeY}));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 3), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridSizeZ}));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 4), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridOffsetX}));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 5), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridOffsetY}));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 6), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.gridOffsetZ}));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 7), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.requests.size()}));
        CL.clSetKernelArg((cl_kernel)kernel, (int)(argIndex + 8), (long)4L, (Pointer)Pointer.to((int[])new int[]{input.maxIterations}));
    }

    @Override
    protected void releaseExtraKernelArgs(Input input) {
        cl_mem nav = this.navInFlight.get();
        if (nav != null) {
            this.navInFlight.remove();
            this.engine.getBufferPool().releaseDevice(nav, input.navGridLength);
        }
    }

    public static long packGoal(int x, int y, int z) {
        return (long)(x & 0x3FFFFFF) << 38 | (long)(z & 0x3FFFFFF) << 12 | (long)(y & 0xFFF);
    }

    public static class Input {
        public final List<PathRequest> requests;
        public final byte[] navGrid;
        public final int navGridLength;
        public final int gridSizeX;
        public final int gridSizeY;
        public final int gridSizeZ;
        public final int gridOffsetX;
        public final int gridOffsetY;
        public final int gridOffsetZ;
        public final int maxIterations;

        public Input(List<PathRequest> requests, byte[] navGrid, int navGridLength, int gridSizeX, int gridSizeY, int gridSizeZ, int gridOffsetX, int gridOffsetY, int gridOffsetZ, int maxIterations) {
            this.requests = requests;
            this.navGrid = navGrid;
            this.navGridLength = navGridLength;
            this.gridSizeX = gridSizeX;
            this.gridSizeY = gridSizeY;
            this.gridSizeZ = gridSizeZ;
            this.gridOffsetX = gridOffsetX;
            this.gridOffsetY = gridOffsetY;
            this.gridOffsetZ = gridOffsetZ;
            this.maxIterations = maxIterations;
        }
    }

    public static class PathRequest {
        public final int startX;
        public final int startY;
        public final int startZ;
        public final int goalX;
        public final int goalY;
        public final int goalZ;
        public final int entityType;
        public final float stepHeight;
        public final Level world;
        public final long goalKey;

        public PathRequest(int startX, int startY, int startZ, int goalX, int goalY, int goalZ, int entityType, float stepHeight, Level world) {
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
            this.goalX = goalX;
            this.goalY = goalY;
            this.goalZ = goalZ;
            this.entityType = entityType;
            this.stepHeight = stepHeight;
            this.world = world;
            this.goalKey = PathfindingTask.packGoal(goalX, goalY, goalZ);
        }
    }

    public static class PathResult {
        public final boolean success;
        public final int[] waypointsX;
        public final int[] waypointsY;
        public final int[] waypointsZ;
        public final int pathLength;

        public PathResult(boolean success, int pathLength, int[] waypointsX, int[] waypointsY, int[] waypointsZ) {
            this.success = success;
            this.pathLength = pathLength;
            this.waypointsX = waypointsX;
            this.waypointsY = waypointsY;
            this.waypointsZ = waypointsZ;
        }
    }

    public static class Output {
        public final List<PathResult> results;

        public Output(List<PathResult> results) {
            this.results = results;
        }
    }
}

