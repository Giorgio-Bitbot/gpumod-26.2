/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.mojang.brigadier.CommandDispatcher
 *  com.mojang.brigadier.builder.LiteralArgumentBuilder
 *  net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
 *  net.minecraft.commands.CommandSourceStack
 *  net.minecraft.commands.Commands
 *  net.minecraft.network.chat.Component
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.gpumod.mod.command;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.compat.ChunkyIntegration;
import com.gpumod.mod.density.DensityIntegration;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class GpuStatusCommand {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static final Method HAS_PERMISSION_LEVEL = GpuStatusCommand.findPermissionCheck();

    public static void register() {
        try {
            CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> GpuStatusCommand.register((CommandDispatcher<CommandSourceStack>)dispatcher));
        }
        catch (Throwable e) {
            LOGGER.warn("[GPUMod] Could not register /gpumod: {}", (Object)e.toString());
        }
    }

    private static Method findPermissionCheck() {
        try {
            return CommandSourceStack.class.getMethod("method_9259", Integer.TYPE);
        }
        catch (NoSuchMethodException | RuntimeException e) {
            LOGGER.info("[GPUMod] No permission-level API on this Minecraft version; /gpumod is available to everyone (it only reports status).");
            return null;
        }
    }

    private static boolean canUse(CommandSourceStack source) {
        if (HAS_PERMISSION_LEVEL == null) {
            return true;
        }
        try {
            return (Boolean)HAS_PERMISSION_LEVEL.invoke((Object)source, 2);
        }
        catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal((String)"gpumod").requires(GpuStatusCommand::canUse)).executes(context -> {
            for (String line : GpuStatusCommand.status()) {
                ((CommandSourceStack)context.getSource()).sendSuccess(() -> Component.literal((String)line), false);
            }
            return 1;
        }));
    }

    public static List<String> status() {
        long verified;
        ArrayList<String> lines = new ArrayList<String>();
        GPUConfig config = GPUConfig.getInstance();
        if (!GPUMod.isGPUReady()) {
            lines.add("GPUMod: no GPU in use - every task is running on the CPU.");
        } else {
            lines.add("GPUMod: " + String.valueOf(GPUEngine.getInstance().getCapabilities()));
        }
        StringBuilder enabled = new StringBuilder();
        GpuStatusCommand.appendIf(enabled, config.chunkGenEnabled, "chunkgen");
        GpuStatusCommand.appendIf(enabled, config.lightingEnabled, "lighting");
        GpuStatusCommand.appendIf(enabled, config.pathfindingEnabled, "pathfinding");
        GpuStatusCommand.appendIf(enabled, config.explosionEnabled, "explosion");
        GpuStatusCommand.appendIf(enabled, config.redstoneEnabled, "redstone");
        GpuStatusCommand.appendIf(enabled, config.randomTickEnabled, "randomtick");
        GpuStatusCommand.appendIf(enabled, config.structureGenEnabled, "structuregen");
        GpuStatusCommand.appendIf(enabled, config.entityPhysicsEnabled, "entityphysics");
        lines.add("Enabled tasks: " + String.valueOf(enabled.length() == 0 ? "none" : enabled));
        long dispatches = DensityIntegration.dispatchCount();
        if (dispatches > 0L) {
            lines.add(String.format("Density: %d dispatches, %d samples (%d per dispatch), %d CPU fallbacks", dispatches, DensityIntegration.pointCount(), DensityIntegration.pointCount() / dispatches, DensityIntegration.dispatchFailures()));
        }
        if ((verified = DensityIntegration.verifiedSamples()) > 0L) {
            lines.add(String.format("Verification: %d samples checked, %d mismatched", verified, DensityIntegration.mismatches()));
        }
        if (ChunkyIntegration.isChunkyPresent()) {
            lines.add("Chunky: present" + (ChunkyIntegration.isPregenerationRunning() ? String.format(", pre-generating (%.1f%%)", ChunkyIntegration.lastProgress()) : ", idle"));
        }
        lines.add("Settings live in config/gpumod.properties and apply at restart.");
        return lines;
    }

    private static void appendIf(StringBuilder out, boolean on, String name) {
        if (on) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(name);
        }
    }

    private GpuStatusCommand() {
    }
}

