/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.Level
 *  net.minecraft.core.BlockPos
 *  net.minecraft.world.level.block.RedStoneWireBlock
 *  net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.world.level.block.state.properties.Property
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.gpumod.mod.util;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.task.RedstoneTask;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RedstoneHelper {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static final List<BlockPos> pendingUpdates = Collections.synchronizedList(new ArrayList());
    private static volatile boolean processingBatch = false;

    public static boolean isProcessingBatch() {
        return processingBatch;
    }

    public static void addPendingUpdate(BlockPos pos) {
        pendingUpdates.add(pos);
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static void flushRedstoneUpdates(Level world) {
        ArrayList<BlockPos> updates;
        List<BlockPos> list;
        if (pendingUpdates.isEmpty()) {
            return;
        }
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().redstoneEnabled) {
            pendingUpdates.clear();
            return;
        }
        List<BlockPos> list2 = list = pendingUpdates;
        synchronized (list2) {
            updates = new ArrayList<BlockPos>(pendingUpdates);
            pendingUpdates.clear();
        }
        try {
            int i;
            processingBatch = true;
            HashSet<BlockPos> scanned = new HashSet<BlockPos>();
            ArrayList<BlockPos> components = new ArrayList<BlockPos>();
            for (BlockPos pos : updates) {
                RedstoneHelper.scanRedstoneNetwork(world, pos, scanned, components);
            }
            if (components.isEmpty()) {
                return;
            }
            int n = components.size();
            int[] power = new int[n];
            byte[] types = new byte[n];
            int[] neighbors = new int[n * 6];
            byte[] sources = new byte[n];
            int[] sourcePower = new int[n];
            HashMap<BlockPos, Integer> posToIdx = new HashMap<BlockPos, Integer>();
            for (i = 0; i < n; ++i) {
                posToIdx.put(components.get(i), i);
            }
            Arrays.fill(neighbors, -1);
            for (i = 0; i < n; ++i) {
                BlockPos pos = components.get(i);
                BlockState state = world.getBlockState(pos);
                if (state.getBlock() instanceof RedStoneWireBlock) {
                    types[i] = 0;
                    power[i] = (Integer)state.getValue((Property)RedStoneWireBlock.POWER);
                    RedStoneWireBlock wire = (RedStoneWireBlock)state.getBlock();
                    int injected = wire.getBlockSignal(world, pos);
                    if (injected > 0) {
                        sources[i] = 1;
                        sourcePower[i] = Math.min(15, injected);
                    }
                }
                BlockPos[] dirs = new BlockPos[]{pos.east(), pos.west(), pos.above(), pos.below(), pos.south(), pos.north()};
                for (int d = 0; d < 6; ++d) {
                    Integer neighborIdx = (Integer)posToIdx.get(dirs[d]);
                    if (neighborIdx == null) continue;
                    neighbors[i * 6 + d] = neighborIdx;
                }
            }
            GPUEngine engine = GPUEngine.getInstance();
            RedstoneTask task = new RedstoneTask(engine);
            RedstoneTask.RedstoneNetwork network = new RedstoneTask.RedstoneNetwork(power, types, neighbors, sources, sourcePower, n);
            int[] newPower = task.solve(network, 15);
            for (int i2 = 0; i2 < n; ++i2) {
                BlockPos pos;
                BlockState state;
                if (newPower[i2] == power[i2] || !((state = world.getBlockState(pos = components.get(i2))).getBlock() instanceof RedStoneWireBlock)) continue;
                world.setBlock(pos, (BlockState)state.setValue((Property)RedStoneWireBlock.POWER, (Comparable)Integer.valueOf(newPower[i2])), 2);
            }
        }
        catch (Exception e) {
            LOGGER.warn("[GPUMod] Redstone GPU failed: " + e.getMessage());
        }
        finally {
            processingBatch = false;
        }
    }

    private static void scanRedstoneNetwork(Level world, BlockPos start, Set<BlockPos> scanned, List<BlockPos> components) {
        if (scanned.contains(start)) {
            return;
        }
        LinkedList<BlockPos> queue = new LinkedList<BlockPos>();
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos pos = (BlockPos)queue.poll();
            if (scanned.contains(pos)) continue;
            scanned.add(pos);
            BlockState state = world.getBlockState(pos);
            if (!(state.getBlock() instanceof RedStoneWireBlock)) continue;
            components.add(pos);
            queue.add(pos.east());
            queue.add(pos.west());
            queue.add(pos.north());
            queue.add(pos.south());
            queue.add(pos.above());
            queue.add(pos.below());
        }
    }
}

