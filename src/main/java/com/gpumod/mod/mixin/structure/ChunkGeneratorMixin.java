/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.block.Blocks
 *  net.minecraft.core.BlockPos
 *  net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.world.level.chunk.ChunkAccess
 *  net.minecraft.world.level.chunk.ChunkGenerator
 *  net.minecraft.world.level.StructureManager
 *  net.minecraft.world.level.WorldGenLevel
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfo
 */
package com.gpumod.mod.mixin.structure;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.task.StructureGenTask;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={ChunkGenerator.class})
public abstract class ChunkGeneratorMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static int chunkCounter = 0;

    @Inject(method={"applyBiomeDecoration"}, at={@At(value="HEAD")})
    private void gpuPrecomputeFeatures(WorldGenLevel world, ChunkAccess chunk, StructureManager structureAccessor, CallbackInfo ci) {
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().structureGenEnabled) {
            return;
        }
        try {
            GPUEngine engine = GPUEngine.getInstance();
            StructureGenTask task = new StructureGenTask(engine);
            int chunkX = chunk.getPos().x();
            int chunkZ = chunk.getPos().z();
            int[] heightmap = new int[256];
            for (int x = 0; x < 16; ++x) {
                block13: for (int z = 0; z < 16; ++z) {
                    for (int y = chunk.getMinY() + chunk.getHeight() - 1; y >= chunk.getMinY(); --y) {
                        if (chunk.getBlockState(new BlockPos(x, y, z)).isAir()) continue;
                        heightmap[z * 16 + x] = y;
                        continue block13;
                    }
                }
            }
            StructureGenTask.Input input = new StructureGenTask.Input(new int[]{chunkX}, new int[]{chunkZ}, heightmap, world.getSeed(), 63);
            StructureGenTask.Output output = task.executeSync(input);
            List<StructureGenTask.FeaturePlacement> placements = output.placementsPerChunk[0];
            int placedCount = 0;
            for (StructureGenTask.FeaturePlacement placement : placements) {
                if (placement.featureType >= 8) continue;
                int hash = placement.x * 73856093 ^ placement.y * 19349663 ^ placement.z * 83492791;
                int veinSize = 3 + (hash & Integer.MAX_VALUE) % 6;
                block16: for (int i = 0; i < veinSize; ++i) {
                    BlockState oreBlock;
                    int dx = 0;
                    int dy = 0;
                    int dz = 0;
                    if (i > 0) {
                        int offsetHash = hash ^ i * 48611;
                        dx = offsetHash % 3 - 1;
                        dy = (offsetHash >> 4) % 3 - 1;
                        dz = (offsetHash >> 8) % 3 - 1;
                    }
                    int bx = placement.x + dx;
                    int by = placement.y + dy;
                    int bz = placement.z + dz;
                    BlockPos pos = new BlockPos(bx, by, bz);
                    BlockState existing = world.getBlockState(pos);
                    boolean isStone = existing.is(Blocks.STONE);
                    boolean isDeepslate = existing.is(Blocks.DEEPSLATE);
                    if (!isStone && !isDeepslate) continue;
                    boolean useDeepslate = by < 0;
                    switch (placement.featureType) {
                        case 0: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_COAL_ORE : Blocks.COAL_ORE).defaultBlockState();
                            break;
                        }
                        case 1: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_IRON_ORE : Blocks.IRON_ORE).defaultBlockState();
                            break;
                        }
                        case 2: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_GOLD_ORE : Blocks.GOLD_ORE).defaultBlockState();
                            break;
                        }
                        case 3: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_DIAMOND_ORE : Blocks.DIAMOND_ORE).defaultBlockState();
                            break;
                        }
                        case 4: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_LAPIS_ORE : Blocks.LAPIS_ORE).defaultBlockState();
                            break;
                        }
                        case 5: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_REDSTONE_ORE : Blocks.REDSTONE_ORE).defaultBlockState();
                            break;
                        }
                        case 6: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_EMERALD_ORE : Blocks.EMERALD_ORE).defaultBlockState();
                            break;
                        }
                        case 7: {
                            oreBlock = (useDeepslate ? Blocks.DEEPSLATE_COPPER_ORE : Blocks.COPPER_ORE).defaultBlockState();
                            break;
                        }
                        default: {
                            continue block16;
                        }
                    }
                    world.setBlock(pos, oreBlock, 2);
                    ++placedCount;
                }
            }
            if (GPUConfig.getInstance().logPerformance && ++chunkCounter % 50 == 0) {
                LOGGER.info("[GPUMod] Placed " + placedCount + " ore blocks from " + placements.size() + " GPU placements for chunk [" + chunkX + ", " + chunkZ + "] (chunk #" + chunkCounter + ")");
            }
        }
        catch (Throwable e) {
            GPUMod.logTaskFailure("[GPUMod] Structure gen GPU failed: ", e);
        }
    }
}

