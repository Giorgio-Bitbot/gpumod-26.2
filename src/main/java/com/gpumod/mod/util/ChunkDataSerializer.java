/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.world.level.chunk.ChunkAccess
 *  net.minecraft.world.level.chunk.LevelChunkSection
 */
package com.gpumod.mod.util;

import com.gpumod.mod.util.BlockStateRegistry;
import java.util.Arrays;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

public class ChunkDataSerializer {
    private final BlockStateRegistry registry = BlockStateRegistry.getInstance();

    public byte[] extractOpacity(ChunkAccess chunk, int minY, int maxY) {
        int height = maxY - minY;
        byte[] opacity = new byte[16 * height * 16];
        for (int y = minY; y < maxY; ++y) {
            int sectionIdx = chunk.getSectionIndex(y);
            LevelChunkSection section = chunk.getSection(sectionIdx);
            if (section == null) continue;
            for (int z = 0; z < 16; ++z) {
                for (int x = 0; x < 16; ++x) {
                    BlockState state = section.getBlockState(x, y & 0xF, z);
                    int idx = ((y - minY) * 16 + z) * 16 + x;
                    int gpuId = this.registry.getGPUId(state);
                    opacity[idx] = this.registry.getOpacityTable()[gpuId];
                }
            }
        }
        return opacity;
    }

    public byte[] extractLightEmission(ChunkAccess chunk, int minY, int maxY) {
        int height = maxY - minY;
        byte[] emission = new byte[16 * height * 16];
        for (int y = minY; y < maxY; ++y) {
            int sectionIdx = chunk.getSectionIndex(y);
            LevelChunkSection section = chunk.getSection(sectionIdx);
            if (section == null) continue;
            for (int z = 0; z < 16; ++z) {
                for (int x = 0; x < 16; ++x) {
                    BlockState state = section.getBlockState(x, y & 0xF, z);
                    int idx = ((y - minY) * 16 + z) * 16 + x;
                    int gpuId = this.registry.getGPUId(state);
                    emission[idx] = this.registry.getLightEmissionTable()[gpuId];
                }
            }
        }
        return emission;
    }

    public byte[][] extractNeighbourhood(ChunkAccess[] neighbours, int minY, int maxY) {
        int height = maxY - minY;
        int span = 48;
        byte[] opacity = new byte[48 * height * 48];
        byte[] emission = new byte[48 * height * 48];
        Arrays.fill(opacity, (byte)15);
        for (int chunkZ = 0; chunkZ < 3; ++chunkZ) {
            for (int chunkX = 0; chunkX < 3; ++chunkX) {
                ChunkAccess chunk = neighbours[chunkZ * 3 + chunkX];
                if (chunk == null) continue;
                int originX = chunkX * 16;
                int originZ = chunkZ * 16;
                for (int y = minY; y < maxY; ++y) {
                    int z;
                    LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
                    int layer = (y - minY) * 48 * 48;
                    if (section == null) {
                        for (z = 0; z < 16; ++z) {
                            int row = layer + (originZ + z) * 48 + originX;
                            Arrays.fill(opacity, row, row + 16, (byte)0);
                        }
                        continue;
                    }
                    for (z = 0; z < 16; ++z) {
                        for (int x = 0; x < 16; ++x) {
                            BlockState state = section.getBlockState(x, y & 0xF, z);
                            int gpuId = this.registry.getGPUId(state);
                            int idx = layer + (originZ + z) * 48 + originX + x;
                            opacity[idx] = this.registry.getOpacityTable()[gpuId];
                            emission[idx] = this.registry.getLightEmissionTable()[gpuId];
                        }
                    }
                }
            }
        }
        return new byte[][]{opacity, emission};
    }

    public byte[] extractBlastResistance(ChunkAccess chunk, int cx, int cy, int cz, int radius) {
        int size = radius * 2 + 1;
        byte[] resistance = new byte[size * size * size];
        for (int dy = -radius; dy <= radius; ++dy) {
            for (int dz = -radius; dz <= radius; ++dz) {
                for (int dx = -radius; dx <= radius; ++dx) {
                    int x = cx + dx;
                    int y = cy + dy;
                    int z = cz + dz;
                    int idx = ((dy + radius) * size + (dz + radius)) * size + (dx + radius);
                    if (y >= chunk.getMinY() && y < chunk.getMinY() + chunk.getHeight() && x >= 0 && x < 16 && z >= 0 && z < 16) {
                        int sectionIdx = chunk.getSectionIndex(y);
                        LevelChunkSection section = chunk.getSection(sectionIdx);
                        BlockState state = section.getBlockState(x, y & 0xF, z);
                        int gpuId = this.registry.getGPUId(state);
                        resistance[idx] = this.registry.getBlastResistanceTable()[gpuId];
                        continue;
                    }
                    resistance[idx] = 0;
                }
            }
        }
        return resistance;
    }

    public byte[] extractNavigability(ChunkAccess chunk, int minY, int maxY) {
        int height = maxY - minY;
        byte[] nav = new byte[16 * height * 16];
        for (int y = minY; y < maxY; ++y) {
            int sectionIdx = chunk.getSectionIndex(y);
            LevelChunkSection section = chunk.getSection(sectionIdx);
            if (section == null) continue;
            for (int z = 0; z < 16; ++z) {
                for (int x = 0; x < 16; ++x) {
                    BlockState state = section.getBlockState(x, y & 0xF, z);
                    int idx = ((y - minY) * 16 + z) * 16 + x;
                    int gpuId = this.registry.getGPUId(state);
                    nav[idx] = this.registry.getPassabilityTable()[gpuId];
                }
            }
        }
        return nav;
    }

    public void applyBlockStates(ChunkAccess chunk, int[] gpuBlockStates, int minY, int maxY) {
        int height = maxY - minY;
        for (int y = minY; y < maxY; ++y) {
            int sectionIdx = chunk.getSectionIndex(y);
            LevelChunkSection section = chunk.getSection(sectionIdx);
            if (section == null) continue;
            for (int z = 0; z < 16; ++z) {
                for (int x = 0; x < 16; ++x) {
                    int idx = ((y - minY) * 16 + z) * 16 + x;
                    int gpuId = gpuBlockStates[idx];
                    if (gpuId < 0) continue;
                    BlockState state = this.registry.getBlockState(gpuId);
                    section.setBlockState(x, y & 0xF, z, state);
                }
            }
        }
    }
}

