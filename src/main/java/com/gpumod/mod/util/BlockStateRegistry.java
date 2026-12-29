/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.block.Blocks
 *  net.minecraft.world.level.block.Block
 *  net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.core.registries.BuiltInRegistries
 */
package com.gpumod.mod.util;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;

public class BlockStateRegistry {
    private static BlockStateRegistry instance;
    private final Map<BlockState, Integer> stateToId = new HashMap<BlockState, Integer>();
    private final Map<Integer, BlockState> idToState = new HashMap<Integer, BlockState>();
    private byte[] opacityTable;
    private byte[] blastResistance;
    private byte[] lightEmission;
    private byte[] isPassable;
    private int nextId = 0;

    public static synchronized BlockStateRegistry getInstance() {
        if (instance == null) {
            instance = new BlockStateRegistry();
            instance.buildRegistry();
        }
        return instance;
    }

    private void buildRegistry() {
        int totalStates = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            totalStates += block.getStateDefinition().getPossibleStates().size();
        }
        this.opacityTable = new byte[totalStates + 16];
        this.blastResistance = new byte[totalStates + 16];
        this.lightEmission = new byte[totalStates + 16];
        this.isPassable = new byte[totalStates + 16];
        this.registerSimpleBlocks();
        for (Block block : BuiltInRegistries.BLOCK) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                int id;
                if (this.stateToId.containsKey(state)) continue;
                ++this.nextId;
                this.stateToId.put(state, id);
                this.idToState.put(id, state);
                this.fillProperties(id, state);
            }
        }
    }

    private void registerSimpleBlocks() {
        this.registerState(Blocks.AIR.defaultBlockState(), 0);
        this.registerState(Blocks.STONE.defaultBlockState(), 1);
        this.registerState(Blocks.WATER.defaultBlockState(), 2);
        this.registerState(Blocks.BEDROCK.defaultBlockState(), 3);
        this.registerState(Blocks.DEEPSLATE.defaultBlockState(), 4);
        this.registerState(Blocks.DIRT.defaultBlockState(), 5);
        this.registerState(Blocks.GRASS_BLOCK.defaultBlockState(), 6);
    }

    private void registerState(BlockState state, int id) {
        this.stateToId.put(state, id);
        this.idToState.put(id, state);
        if (id >= this.nextId) {
            this.nextId = id + 1;
        }
        this.fillProperties(id, state);
    }

    private void fillProperties(int id, BlockState state) {
        if (id >= this.opacityTable.length) {
            return;
        }
        try {
            this.opacityTable[id] = (byte)Math.min(15, state.getLightDampening());
        }
        catch (NullPointerException e) {
            this.opacityTable[id] = 15;
        }
        this.blastResistance[id] = (byte)Math.min(255, (int)(state.getBlock().getExplosionResistance() * 0.2f));
        this.lightEmission[id] = (byte)state.getLightEmission();
        try {
            boolean passable = state.isAir() || !state.isRedstoneConductor(null, null) || state.getBlock() == Blocks.WATER;
            this.isPassable[id] = (byte)(passable ? 1 : 0);
        }
        catch (NullPointerException e) {
            this.isPassable[id] = 0;
        }
    }

    public int getGPUId(BlockState state) {
        Integer id = this.stateToId.get(state);
        return id != null ? id : 0;
    }

    public BlockState getBlockState(int gpuId) {
        BlockState state = this.idToState.get(gpuId);
        return state != null ? state : Blocks.AIR.defaultBlockState();
    }

    public byte[] getOpacityTable() {
        return this.opacityTable;
    }

    public byte[] getBlastResistanceTable() {
        return this.blastResistance;
    }

    public byte[] getLightEmissionTable() {
        return this.lightEmission;
    }

    public byte[] getPassabilityTable() {
        return this.isPassable;
    }

    public int getTotalStates() {
        return this.nextId;
    }
}

