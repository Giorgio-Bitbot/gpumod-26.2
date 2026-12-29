/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.pathfinder.Path
 *  net.minecraft.world.entity.Mob
 *  net.minecraft.world.entity.ai.navigation.PathNavigation
 *  net.minecraft.core.BlockPos
 *  net.minecraft.world.level.pathfinder.Node
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Final
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.Shadow
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable
 */
package com.gpumod.mod.mixin.pathfinding;

import com.gpumod.core.ComputePipeline;
import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.task.PathfindingTask;
import com.gpumod.mod.util.PathfindingHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={PathNavigation.class})
public abstract class EntityNavigationMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    @Shadow
    @Final
    protected Mob mob;
    private static ComputePipeline<PathfindingTask.PathRequest, PathfindingTask.PathResult> pipeline;
    private static final Map<Long, PathfindingTask.PathResult> resultCache;

    @Inject(method={"createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;"}, at={@At(value="HEAD")}, cancellable=true)
    private void gpuFindPath(BlockPos target, int distance, CallbackInfoReturnable<Path> cir) {
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().pathfindingEnabled) {
            return;
        }
        try {
            int entityId;
            long key;
            PathfindingTask.PathResult cached;
            if (pipeline == null) {
                EntityNavigationMixin.initPipeline();
            }
            if ((cached = resultCache.remove(key = EntityNavigationMixin.cacheKey(entityId = this.mob.getId(), target))) != null && cached.success && cached.pathLength > 0) {
                ArrayList<Node> nodes = new ArrayList<Node>(cached.pathLength);
                for (int i = 0; i < cached.pathLength; ++i) {
                    nodes.add(new Node(cached.waypointsX[i], cached.waypointsY[i], cached.waypointsZ[i]));
                }
                Path path = new Path(nodes, target, true);
                cir.setReturnValue(path);
                return;
            }
            BlockPos entityPos = this.mob.blockPosition();
            PathfindingTask.PathRequest request = new PathfindingTask.PathRequest(entityPos.getX(), entityPos.getY(), entityPos.getZ(), target.getX(), target.getY(), target.getZ(), 0, this.mob.maxUpStep(), this.mob.level());
            CompletableFuture<PathfindingTask.PathResult> future = pipeline.enqueue(request);
            future.thenAccept(result -> {
                if (result != null && result.success) {
                    resultCache.put(key, (PathfindingTask.PathResult)result);
                }
            });
        }
        catch (Throwable e) {
            GPUMod.logTaskFailure("[GPUMod] Pathfinding GPU enqueue failed", e);
        }
    }

    private static long cacheKey(int entityId, BlockPos target) {
        return (long)entityId << 32 ^ PathfindingTask.packGoal(target.getX(), target.getY(), target.getZ());
    }

    private static synchronized void initPipeline() {
        if (pipeline != null) {
            return;
        }
        GPUEngine engine = GPUEngine.getInstance();
        final PathfindingTask task = new PathfindingTask(engine);
        pipeline = new ComputePipeline<PathfindingTask.PathRequest, PathfindingTask.PathResult>(new ComputePipeline.BatchProcessor<PathfindingTask.PathRequest, PathfindingTask.PathResult>(){

            @Override
            public List<PathfindingTask.PathResult> processBatch(List<PathfindingTask.PathRequest> requests) {
                return PathfindingHelper.solveBatch(task, requests);
            }
        }, GPUConfig.getInstance().pathfindingMinBatch);
        PathfindingHelper.setPipeline(pipeline);
    }

    static {
        resultCache = new ConcurrentHashMap<Long, PathfindingTask.PathResult>();
    }
}

