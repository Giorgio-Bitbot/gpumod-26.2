/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.Level
 *  net.minecraft.core.BlockPos
 *  net.minecraft.world.level.block.RedStoneWireBlock
 *  net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.world.level.redstone.Orientation
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfo
 */
package com.gpumod.mod.mixin.redstone;

import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.util.RedstoneHelper;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.redstone.Orientation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={RedStoneWireBlock.class})
public abstract class RedstoneWireBlockMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");

    @Inject(method={"updatePowerStrength"}, at={@At(value="HEAD")}, cancellable=true)
    private void gpuRedstoneUpdate(Level world, BlockPos pos, BlockState state, Orientation orientation, boolean bl, CallbackInfo ci) {
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().redstoneEnabled) {
            return;
        }
        if (RedstoneHelper.isProcessingBatch()) {
            return;
        }
        try {
            RedstoneHelper.addPendingUpdate(pos.immutable());
        }
        catch (Throwable e) {
            LOGGER.warn("[GPUMod] Redstone queue failed; leaving this update to vanilla", e);
            return;
        }
        ci.cancel();
    }
}

