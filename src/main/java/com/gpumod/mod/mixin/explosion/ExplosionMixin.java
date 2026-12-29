/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.Explosion
 *  net.minecraft.core.BlockPos
 *  net.minecraft.world.phys.Vec3
 *  net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.server.level.ServerLevel
 *  net.minecraft.world.level.ServerExplosion
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable
 */
package com.gpumod.mod.mixin.explosion;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.task.ExplosionTask;
import java.util.List;
import net.minecraft.world.level.Explosion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={ServerExplosion.class})
public abstract class ExplosionMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");

    @Inject(method={"explode"}, at={@At(value="HEAD")}, cancellable=true)
    private void gpuExplosion(CallbackInfoReturnable<Integer> cir) {
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().explosionEnabled) {
            return;
        }
        try {
            Explosion self = (Explosion)this;
            ServerLevel world = self.level();
            Vec3 explosionPos = self.center();
            float power = self.radius();
            double x = explosionPos.x;
            double y = explosionPos.y;
            double z = explosionPos.z;
            GPUEngine engine = GPUEngine.getInstance();
            ExplosionTask task = new ExplosionTask(engine);
            int radius = (int)Math.ceil(power * 2.0f);
            int gridSize = radius * 2 + 1;
            int maxSteps = GPUConfig.getInstance().explosionMaxRaySteps;
            byte[] blastResistance = new byte[gridSize * gridSize * gridSize];
            int centerBX = (int)Math.floor(x);
            int centerBY = (int)Math.floor(y);
            int centerBZ = (int)Math.floor(z);
            for (int dy = -radius; dy <= radius; ++dy) {
                for (int dz = -radius; dz <= radius; ++dz) {
                    for (int dx = -radius; dx <= radius; ++dx) {
                        int idx = ((dy + radius) * gridSize + (dz + radius)) * gridSize + (dx + radius);
                        BlockPos bpos = new BlockPos(centerBX + dx, centerBY + dy, centerBZ + dz);
                        BlockState state = world.getBlockState(bpos);
                        blastResistance[idx] = (byte)Math.min(255, (int)(state.getBlock().getExplosionResistance() * 0.2f));
                    }
                }
            }
            ExplosionTask.ExplosionParams params = new ExplosionTask.ExplosionParams((float)x, (float)y, (float)z, power);
            ExplosionTask.Input input = new ExplosionTask.Input(List.of(params), blastResistance, gridSize, gridSize, gridSize, centerBX - radius, centerBY - radius, centerBZ - radius, maxSteps);
            ExplosionTask.Output output = task.executeSync(input);
            for (long packed : output.affectedBlockPositions) {
                BlockPos pos;
                int bx = (int)(packed >> 38);
                int bz = (int)(packed >> 12 & 0x3FFFFFFL);
                int by = (int)(packed & 0xFFFL);
                if (bx >= 0x2000000) {
                    bx -= 0x4000000;
                }
                if (bz >= 0x2000000) {
                    bz -= 0x4000000;
                }
                if (by >= 2048) {
                    by -= 4096;
                }
                if (world.getBlockState(pos = new BlockPos(bx, by, bz)).isAir()) continue;
                world.destroyBlock(pos, true);
            }
            cir.setReturnValue((Object)output.affectedBlockPositions.size());
            return;
        }
        catch (Throwable e) {
            LOGGER.warn("[GPUMod] Explosion GPU failed: " + e.getMessage());
            return;
        }
    }
}

