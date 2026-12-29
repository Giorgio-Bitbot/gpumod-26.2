/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.levelgen.synth.NormalNoise.NoiseParameters
 *  net.minecraft.world.level.levelgen.NoiseGeneratorSettings
 *  net.minecraft.world.level.levelgen.NoiseRouter
 *  net.minecraft.world.level.levelgen.RandomState
 *  net.minecraft.core.HolderGetter
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Final
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.Mutable
 *  org.spongepowered.asm.mixin.Shadow
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfo
 */
package com.gpumod.mod.mixin.chunk;

import com.gpumod.mod.density.DensityIntegration;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.core.HolderGetter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={RandomState.class})
public abstract class NoiseConfigMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    @Shadow
    @Final
    @Mutable
    private NoiseRouter router;

    @Inject(method={"<init>"}, at={@At(value="TAIL")})
    private void gpuInstallDensityFunctions(NoiseGeneratorSettings settings, HolderGetter<NormalNoise.NoiseParameters> noiseParameters, long seed, CallbackInfo ci) {
        try {
            this.router = DensityIntegration.installRouter(this.router, seed);
        }
        catch (Throwable e) {
            LOGGER.error("[GPUMod] Could not install GPU density functions; keeping vanilla for this dimension", e);
        }
    }
}

