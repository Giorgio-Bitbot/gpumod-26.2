/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.Level
 *  net.minecraft.core.BlockPos
 *  net.minecraft.core.BlockPos.MutableBlockPos
 *  net.minecraft.world.level.block.state.BlockState
 */
package com.gpumod.mod.util;

import com.gpumod.core.ComputePipeline;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.task.PathfindingTask;
import com.gpumod.mod.util.BlockStateRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public class PathfindingHelper {
    private static final int MAX_DIM_XZ = 64;
    private static final int MAX_DIM_Y = 48;
    private static volatile ComputePipeline<?, ?> pipeline;
    private static byte[] gridScratch;

    public static void setPipeline(ComputePipeline<?, ?> p) {
        pipeline = p;
    }

    public static ComputePipeline<?, ?> getPipeline() {
        return pipeline;
    }

    public static void flushPathfindingBatch() {
        ComputePipeline<?, ?> p = pipeline;
        if (p != null && p.getPendingCount() > 0) {
            p.flush();
        }
    }

    public static List<PathfindingTask.PathResult> solveBatch(PathfindingTask task, List<PathfindingTask.PathRequest> requests) {
        PathfindingTask.PathResult[] out = new PathfindingTask.PathResult[requests.size()];
        HashMap<Level, List> byWorld = new HashMap<Level, List>();
        for (int i = 0; i < requests.size(); ++i) {
            Level w = requests.get((int)i).world;
            if (w == null) continue;
            byWorld.computeIfAbsent(w, k -> new ArrayList()).add(i);
        }
        for (Map.Entry entry : byWorld.entrySet()) {
            PathfindingHelper.solveWorldGroup(task, requests, (Level)entry.getKey(), (List)entry.getValue(), out);
        }
        return Arrays.asList(out);
    }

    private static void solveWorldGroup(PathfindingTask task, List<PathfindingTask.PathRequest> all, Level world, List<Integer> indices, PathfindingTask.PathResult[] out) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (int idx : indices) {
            PathfindingTask.PathRequest r = all.get(idx);
            minX = Math.min(minX, Math.min(r.startX, r.goalX));
            minY = Math.min(minY, Math.min(r.startY, r.goalY));
            minZ = Math.min(minZ, Math.min(r.startZ, r.goalZ));
            maxX = Math.max(maxX, Math.max(r.startX, r.goalX));
            maxY = Math.max(maxY, Math.max(r.startY, r.goalY));
            maxZ = Math.max(maxZ, Math.max(r.startZ, r.goalZ));
        }
        int sizeX = (maxX += 2) - (minX -= 2) + 1;
        int sizeY = (maxY += 2) - (minY -= 2) + 1;
        int sizeZ = (maxZ += 2) - (minZ -= 2) + 1;
        if (sizeX > 64 || sizeZ > 64 || sizeY > 48) {
            return;
        }
        int total = sizeX * sizeY * sizeZ;
        if (gridScratch.length < total) {
            gridScratch = new byte[total];
        }
        byte[] nav = gridScratch;
        BlockStateRegistry registry = BlockStateRegistry.getInstance();
        byte[] passability = registry.getPassabilityTable();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = 0; y < sizeY; ++y) {
            for (int z = 0; z < sizeZ; ++z) {
                for (int x = 0; x < sizeX; ++x) {
                    cursor.set(minX + x, minY + y, minZ + z);
                    BlockState state = world.getBlockState((BlockPos)cursor);
                    int id = registry.getGPUId(state);
                    nav[(y * sizeZ + z) * sizeX + x] = id < passability.length ? passability[id] : (byte)0;
                }
            }
        }
        ArrayList<PathfindingTask.PathRequest> sub = new ArrayList<PathfindingTask.PathRequest>(indices.size());
        for (int idx : indices) {
            sub.add(all.get(idx));
        }
        PathfindingTask.Input input = new PathfindingTask.Input(sub, nav, total, sizeX, sizeY, sizeZ, minX, minY, minZ, GPUConfig.getInstance().pathfindingMaxIterations);
        PathfindingTask.Output output = (PathfindingTask.Output)task.executeSync(input);
        for (int i = 0; i < indices.size() && i < output.results.size(); ++i) {
            out[indices.get((int)i).intValue()] = output.results.get(i);
        }
    }

    static {
        gridScratch = new byte[0];
    }
}

