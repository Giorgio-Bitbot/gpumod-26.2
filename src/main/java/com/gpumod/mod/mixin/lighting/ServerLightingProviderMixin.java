/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.ChunkPos
 *  net.minecraft.world.level.LightLayer
 *  net.minecraft.world.level.chunk.ChunkAccess
 *  net.minecraft.world.level.chunk.DataLayer
 *  net.minecraft.server.level.ThreadedLevelLightEngine
 *  net.minecraft.world.level.lighting.LevelLightEngine
 *  net.minecraft.core.SectionPos
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable
 */
package com.gpumod.mod.mixin.lighting;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.task.LightingTask;
import com.gpumod.mod.util.ChunkDataSerializer;
import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.core.SectionPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value={ThreadedLevelLightEngine.class})
public abstract class ServerLightingProviderMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static final int SPAN = 48;
    private static LightingTask lightingTask;
    private static ChunkDataSerializer serializer;
    private static volatile Field chunkProviderField;
    private static volatile boolean chunkProviderUnavailable;

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    @Inject(method={"lightChunk"}, at={@At(value="HEAD")}, cancellable=true)
    private void gpuLight(ChunkAccess chunk, boolean excludeBlocks, CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().lightingEnabled) {
            return;
        }
        try {
            Class<ServerLightingProviderMixin> clazz = ServerLightingProviderMixin.class;
            synchronized (ServerLightingProviderMixin.class) {
                if (lightingTask == null) {
                    lightingTask = new LightingTask(GPUEngine.getInstance());
                    serializer = new ChunkDataSerializer();
                }
                // ** MonitorExit[var4_4] (shouldn't be in output)
                ChunkPos chunkPos = chunk.getPos();
                ChunkAccess[] neighbourhood = this.neighbourhood(chunk, chunkPos);
                if (neighbourhood == null) {
                    return;
                }
                int minY = chunk.getMinY();
                int maxY = minY + chunk.getHeight();
                int height = maxY - minY;
                byte[][] extracted = serializer.extractNeighbourhood(neighbourhood, minY, maxY);
                byte[] opacity = extracted[0];
                byte[] emission = extracted[1];
                int iterations = GPUConfig.getInstance().lightingMaxIterations;
                byte[] blockLight = lightingTask.computeBlockLight(new LightingTask.LightInput(opacity, emission, null, 48, height, 48, iterations));
                byte[] skyLight = lightingTask.computeSkyLight(new LightingTask.LightInput(opacity, new byte[opacity.length], null, 48, height, 48, iterations));
                this.applyCentreChunk((LevelLightEngine)(Object)this, chunkPos, blockLight, skyLight, minY, height);
                cir.setReturnValue(CompletableFuture.completedFuture(chunk));
            }
        }
        catch (Throwable e) {
            LOGGER.warn("[GPUMod] Lighting GPU failed; vanilla will light this chunk", e);
        }
    }

    private void applyCentreChunk(LevelLightEngine provider, ChunkPos chunkPos, byte[] blockLight, byte[] skyLight, int minY, int height) {
        int sections = height / 16;
        for (int sectionIndex = 0; sectionIndex < sections; ++sectionIndex) {
            SectionPos sectionPos = SectionPos.of((ChunkPos)chunkPos, (int)(minY / 16 + sectionIndex));
            DataLayer blockNibble = new DataLayer();
            DataLayer skyNibble = new DataLayer();
            for (int y = 0; y < 16; ++y) {
                int layer = (sectionIndex * 16 + y) * 48 * 48;
                for (int z = 0; z < 16; ++z) {
                    int row = layer + (16 + z) * 48 + 16;
                    for (int x = 0; x < 16; ++x) {
                        blockNibble.set(x, y, z, blockLight[row + x] & 0xF);
                        skyNibble.set(x, y, z, skyLight[row + x] & 0xF);
                    }
                }
            }
            provider.queueSectionData(LightLayer.BLOCK, sectionPos, blockNibble);
            provider.queueSectionData(LightLayer.SKY, sectionPos, skyNibble);
        }
    }

    private ChunkAccess[] neighbourhood(ChunkAccess centre, ChunkPos centrePos) {
        Object chunkProvider = this.chunkProvider();
        if (chunkProvider == null) {
            return null;
        }
        ChunkAccess[] chunks = new ChunkAccess[9];
        for (int dz = -1; dz <= 1; ++dz) {
            for (int dx = -1; dx <= 1; ++dx) {
                int slot = (dz + 1) * 3 + (dx + 1);
                if (dx == 0 && dz == 0) {
                    chunks[slot] = centre;
                    continue;
                }
                Object view = ServerLightingProviderMixin.lightChunk(chunkProvider, centrePos.x() + dx, centrePos.z() + dz);
                if (!(view instanceof ChunkAccess)) {
                    return null;
                }
                ChunkAccess neighbour = (ChunkAccess)view;
                chunks[slot] = neighbour;
            }
        }
        return chunks;
    }

    private static Object lightChunk(Object chunkProvider, int x, int z) {
        try {
            return chunkProvider.getClass().getMethod("getChunkForLighting", Integer.TYPE, Integer.TYPE).invoke(chunkProvider, x, z);
        }
        catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private Object chunkProvider() {
        if (chunkProviderUnavailable) {
            return null;
        }
        try {
            LevelLightEngine provider = (LevelLightEngine)(Object)this;
            Field blockProvider = LevelLightEngine.class.getDeclaredField("blockEngine");
            blockProvider.setAccessible(true);
            Object lightProvider = blockProvider.get(provider);
            Field field = chunkProviderField;
            if (field == null) {
                field = ServerLightingProviderMixin.findChunkProviderField(lightProvider.getClass());
                field.setAccessible(true);
                chunkProviderField = field;
            }
            return field.get(lightProvider);
        }
        catch (ReflectiveOperationException | RuntimeException e) {
            chunkProviderUnavailable = true;
            LOGGER.warn("[GPUMod] Cannot reach the light engine's chunk source; GPU lighting stays off ({})", (Object)e.toString());
            return null;
        }
    }

    private static Field findChunkProviderField(Class<?> type) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField("chunkSource");
            }
            catch (NoSuchFieldException noSuchFieldException) {
                continue;
            }
        }
        throw new NoSuchFieldException("chunkSource (ChunkLightProvider.chunkProvider)");
    }
}

