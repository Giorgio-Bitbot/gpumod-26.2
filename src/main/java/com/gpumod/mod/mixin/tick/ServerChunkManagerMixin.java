/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.ChunkPos
 *  net.minecraft.world.level.gamerules.GameRules
 *  net.minecraft.world.level.Level
 *  net.minecraft.core.BlockPos
 *  net.minecraft.core.BlockPos.MutableBlockPos
 *  net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.world.level.block.state.properties.Property
 *  net.minecraft.world.level.chunk.LevelChunk
 *  net.minecraft.world.level.chunk.LevelChunkSection
 *  net.minecraft.server.level.ServerChunkCache
 *  net.minecraft.server.level.ServerLevel
 *  net.minecraft.server.level.ServerPlayer
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Final
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.Shadow
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfo
 */
package com.gpumod.mod.mixin.tick;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.task.RandomTickTask;
import com.gpumod.mod.util.PathfindingHelper;
import com.gpumod.mod.util.RedstoneHelper;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={ServerChunkCache.class})
public abstract class ServerChunkManagerMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static final int MAX_CANDIDATES_PER_TICK = 16384;
    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method={"tickChunks"}, at={@At(value="HEAD")})
    private void gpuTickStart(CallbackInfo ci) {
        try {
            PathfindingHelper.flushPathfindingBatch();
        }
        catch (Throwable e) {
            GPUMod.logTaskFailure("[GPUMod] Pathfinding flush failed", e);
        }
        try {
            RedstoneHelper.flushRedstoneUpdates((Level)this.level);
        }
        catch (Throwable e) {
            GPUMod.logTaskFailure("[GPUMod] Redstone flush failed", e);
        }
    }

    @Inject(method={"tickChunks"}, at={@At(value="TAIL")})
    private void gpuRandomTick(CallbackInfo ci) {
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().randomTickEnabled) {
            return;
        }
        try {
            int tickSpeed = this.getRandomTickSpeed();
            if (tickSpeed <= 0) {
                return;
            }
            Random rng = new Random();
            BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
            ArrayList<RandomTickTask.Candidate> candidates = new ArrayList<RandomTickTask.Candidate>();
            block6: for (LevelChunk chunk : this.getLoadedChunks()) {
                ChunkPos pos = chunk.getPos();
                LevelChunkSection[] sections = chunk.getSections();
                for (int sectionIdx = 0; sectionIdx < sections.length; ++sectionIdx) {
                    LevelChunkSection section = sections[sectionIdx];
                    if (section == null || section.hasOnlyAir()) continue;
                    int sectionY = chunk.getSectionYFromSectionIndex(sectionIdx);
                    for (int n = 0; n < tickSpeed; ++n) {
                        int lz;
                        int ly;
                        if (candidates.size() >= 16384) break block6;
                        int bits = rng.nextInt();
                        int lx = bits & 0xF;
                        BlockState state = section.getBlockState(lx, ly = bits >> 8 & 0xF, lz = bits >> 16 & 0xF);
                        int type = this.mapBlockType(state);
                        if (type == 0) continue;
                        int wx = pos.x() * 16 + lx;
                        int wy = sectionY * 16 + ly;
                        int wz = pos.z() * 16 + lz;
                        cursor.set(wx, wy, wz);
                        candidates.add(new RandomTickTask.Candidate((short)type, ServerChunkManagerMixin.extractAge(state), (byte)this.level.getMaxLocalRawBrightness((BlockPos)cursor), wx, wy, wz));
                    }
                }
            }
            if (candidates.isEmpty()) {
                return;
            }
            GPUEngine engine = GPUEngine.getInstance();
            RandomTickTask task = new RandomTickTask(engine);
            RandomTickTask.Output output = task.executeSync(new RandomTickTask.Input(candidates));
            for (RandomTickTask.TickResult result : output.results) {
                BlockPos pos = new BlockPos(result.worldX, result.worldY, result.worldZ);
                BlockState currentState = this.level.getBlockState(pos);
                switch (result.resultCode) {
                    case 1: 
                    case 3: {
                        currentState.randomTick(this.level, pos, this.level.getRandom());
                        break;
                    }
                    case 2: 
                    case 4: {
                        this.level.removeBlock(pos, false);
                    }
                }
            }
            if (GPUConfig.getInstance().logPerformance) {
                LOGGER.info("[GPUMod] RandomTick GPU: {} candidates -> {} actions", (Object)candidates.size(), (Object)output.results.size());
            }
        }
        catch (Throwable e) {
            GPUMod.logTaskFailure("[GPUMod] Random tick GPU failed", e);
        }
    }

    private static byte extractAge(BlockState state) {
        for (Property.Value<?> entry : state.getValues().toList()) {
            Comparable value;
            String name = entry.property().getName();
            if (!"age".equals(name) && !"level".equals(name) && !"stage".equals(name) || !((value = (Comparable)entry.value()) instanceof Integer)) continue;
            return (byte)Math.min(255, (Integer)value);
        }
        return 0;
    }

    private List<LevelChunk> getLoadedChunks() {
        ArrayList<LevelChunk> chunks = new ArrayList<LevelChunk>();
        HashSet<Long> seen = new HashSet<Long>();
        int simDistance = this.level.getServer().getPlayerList().getSimulationDistance();
        for (ServerPlayer player : this.level.players()) {
            int cx = player.chunkPosition().x();
            int cz = player.chunkPosition().z();
            for (int dx = -simDistance; dx <= simDistance; ++dx) {
                for (int dz = -simDistance; dz <= simDistance; ++dz) {
                    LevelChunk chunk;
                    if (!seen.add(ChunkPos.pack((int)(cx + dx), (int)(cz + dz))) || (chunk = this.level.getChunkSource().getChunkNow(cx + dx, cz + dz)) == null) continue;
                    chunks.add(chunk);
                }
            }
        }
        return chunks;
    }

    private int getRandomTickSpeed() {
        try {
            Class<?> grClass = Class.forName("net.minecraft.world.rule.GameRules");
            Object ruleKey = grClass.getField("RANDOM_TICK_SPEED").get(null);
            GameRules gameRules = this.level.getGameRules();
            Object result = gameRules.getClass().getMethod("get", Class.forName("net.minecraft.world.rule.GameRule")).invoke((Object)gameRules, ruleKey);
            return (Integer)result;
        }
        catch (Throwable e1) {
            try {
                Class<?> grClass = Class.forName("net.minecraft.world.GameRules");
                Object ruleKey = grClass.getField("RANDOM_TICK_SPEED").get(null);
                GameRules gameRules = this.level.getGameRules();
                return (Integer)gameRules.getClass().getMethod("getInt", ruleKey.getClass()).invoke((Object)gameRules, ruleKey);
            }
            catch (Throwable e2) {
                return 3;
            }
        }
    }

    private int mapBlockType(BlockState state) {
        String name = state.getBlock().getDescriptionId();
        if (name.contains("wheat")) {
            return 1;
        }
        if (name.contains("carrot")) {
            return 2;
        }
        if (name.contains("potato")) {
            return 3;
        }
        if (name.contains("beetroot")) {
            return 4;
        }
        if (name.contains("nether_wart")) {
            return 5;
        }
        if (name.contains("fire")) {
            return 6;
        }
        if (name.contains("ice")) {
            return 7;
        }
        if (name.contains("snow")) {
            return 8;
        }
        if (name.contains("farmland")) {
            return 9;
        }
        if (name.contains("sapling")) {
            return 10;
        }
        if (name.contains("sugar_cane")) {
            return 11;
        }
        if (name.contains("cactus")) {
            return 12;
        }
        if (name.contains("vine")) {
            return 13;
        }
        if (name.contains("grass_block")) {
            return 14;
        }
        if (name.contains("mycelium")) {
            return 15;
        }
        if (name.contains("leaves")) {
            return 16;
        }
        return 0;
    }
}

