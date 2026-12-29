/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.fabricmc.api.DedicatedServerModInitializer
 *  net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
 *  net.fabricmc.loader.api.FabricLoader
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.gpumod.mod;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.command.GpuStatusCommand;
import com.gpumod.mod.density.DensityIntegration;
import java.nio.file.Path;
import java.util.ArrayList;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GPUMod
implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    public static final String MOD_ID = "gpumod";
    private static boolean gpuReady = false;

    public void onInitializeServer() {
        LOGGER.info("=========================================");
        LOGGER.info("  GPUMod - GPU Server Acceleration");
        LOGGER.info("  Offloading server tasks to GPU...");
        LOGGER.info("=========================================");
        try {
            Path configDir = FabricLoader.getInstance().getConfigDir();
            GPUConfig.getInstance().load(configDir);
            GPUEngine engine = GPUEngine.getInstance();
            gpuReady = engine.initialize();
            if (gpuReady) {
                LOGGER.info("[GPUMod] GPU acceleration ACTIVE: " + String.valueOf(engine.getCapabilities()));
                this.logEnabledTasks();
            } else {
                LOGGER.warn("[GPUMod] GPU not available - all tasks will use CPU fallback");
            }
        }
        catch (Throwable e) {
            gpuReady = false;
            LOGGER.error("[GPUMod] Startup failed; every task will use the CPU. The server is otherwise unaffected.", e);
        }
        GpuStatusCommand.register();
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            LOGGER.info("[GPUMod] Server stopping - shutting down GPU engine...");
            try {
                DensityIntegration.shutdown();
                GPUEngine.getInstance().shutdown();
            }
            catch (Throwable e) {
                LOGGER.warn("[GPUMod] GPU shutdown failed: {}", (Object)e.toString());
            }
        });
    }

    private void logEnabledTasks() {
        GPUConfig cfg = GPUConfig.getInstance();
        StringBuilder enabled = new StringBuilder();
        ArrayList<String> caveats = new ArrayList<String>();
        ArrayList<String> notes = new ArrayList<String>();
        if (cfg.chunkGenEnabled) {
            enabled.append("ChunkGen ");
            notes.add("ChunkGen: terrain is bit-identical to vanilla, but measured SLOWER than the CPU on this call pattern");
        }
        if (cfg.lightingEnabled) {
            enabled.append("Lighting ");
            caveats.add("Lighting: REPLACES vanilla lighting and matches it only ~23% of the time; expect visibly wrong light");
        }
        if (cfg.pathfindingEnabled) {
            enabled.append("Pathfinding ");
            caveats.add("Pathfinding: mobs will not route the way vanilla routes them");
        }
        if (cfg.explosionEnabled) {
            enabled.append("Explosion ");
            caveats.add("Explosion: blocks break, but there is no entity damage, knockback, sound or particles");
        }
        if (cfg.redstoneEnabled) {
            enabled.append("Redstone ");
            caveats.add("Redstone: only wire and directly adjacent power is modelled; complex circuits will misbehave");
        }
        if (cfg.randomTickEnabled) {
            enabled.append("RandomTick ");
            caveats.add("RandomTick: runs IN ADDITION to vanilla, so crops, fire and ice tick roughly twice as often");
        }
        if (cfg.structureGenEnabled) {
            enabled.append("StructureGen ");
            caveats.add("StructureGen: runs IN ADDITION to vanilla, adding ore on top of what vanilla already placed");
        }
        if (cfg.entityPhysicsEnabled) {
            enabled.append("EntityPhysics ");
            caveats.add("EntityPhysics: runs IN ADDITION to vanilla movement, so gravity is applied twice");
        }
        if (enabled.length() == 0) {
            LOGGER.info("[GPUMod] No GPU tasks are enabled - every task defaults to off. See config/gpumod.properties for what each one trades away.");
            return;
        }
        LOGGER.info("[GPUMod] Enabled GPU tasks: {}", (Object)enabled.toString().trim());
        for (String note : notes) {
            LOGGER.info("[GPUMod]   - {}", (Object)note);
        }
        if (!caveats.isEmpty()) {
            LOGGER.warn("[GPUMod] These tasks change server behaviour. Do not enable them on a world you care about without a backup:");
            for (String caveat : caveats) {
                LOGGER.warn("[GPUMod]   - {}", (Object)caveat);
            }
        }
    }

    public static void logTaskFailure(String message, Throwable t) {
        if (GPUConfig.getInstance().debugMode) {
            LOGGER.warn(message, t);
        } else {
            LOGGER.debug(message, t);
        }
    }

    public static boolean isGPUReady() {
        return gpuReady;
    }
}

