/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.entity.Entity
 *  net.minecraft.world.entity.player.Player
 *  net.minecraft.server.level.ServerLevel
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfo
 */
package com.gpumod.mod.mixin.physics;

import com.gpumod.core.GPUEngine;
import com.gpumod.mod.GPUConfig;
import com.gpumod.mod.GPUMod;
import com.gpumod.mod.task.EntityPhysicsTask;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={ServerLevel.class})
public abstract class EntityPhysicsMixin {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");

    @Inject(method={"tick"}, at={@At(value="HEAD")})
    private void gpuEntityPhysics(BooleanSupplier shouldKeepTicking, CallbackInfo ci) {
        if (!GPUMod.isGPUReady() || !GPUConfig.getInstance().entityPhysicsEnabled) {
            return;
        }
        ServerLevel world = (ServerLevel)(Object)this;
        try {
            ArrayList<Entity> entities = new ArrayList<Entity>();
            for (Entity entity : world.getAllEntities()) {
                if (entity instanceof Player || entity.isPassenger() || entity.isVehicle()) continue;
                entities.add(entity);
            }
            if (entities.size() < GPUConfig.getInstance().physicsMinEntities) {
                return;
            }
            int n = entities.size();
            float[] positions = new float[n * 3];
            float[] velocities = new float[n * 3];
            float[] properties = new float[n * 4];
            for (int i = 0; i < n; ++i) {
                Entity e = (Entity)entities.get(i);
                positions[i] = (float)e.getX();
                positions[n + i] = (float)e.getY();
                positions[n * 2 + i] = (float)e.getZ();
                velocities[i] = (float)e.getDeltaMovement().x;
                velocities[n + i] = (float)e.getDeltaMovement().y;
                velocities[n * 2 + i] = (float)e.getDeltaMovement().z;
                properties[i * 4] = 0.91f;
                properties[i * 4 + 1] = 0.08f;
                properties[i * 4 + 2] = e.maxUpStep();
                properties[i * 4 + 3] = e.onGround() ? 1.0f : 0.0f;
            }
            GPUEngine engine = GPUEngine.getInstance();
            EntityPhysicsTask task = new EntityPhysicsTask(engine);
            EntityPhysicsTask.Input input = new EntityPhysicsTask.Input(positions, velocities, properties, n, 1.0f);
            EntityPhysicsTask.Output output = task.executeSync(input);
            for (int i = 0; i < n; ++i) {
                Entity e = (Entity)entities.get(i);
                double newX = output.positions[i];
                double newY = output.positions[n + i];
                double newZ = output.positions[n * 2 + i];
                double newVX = output.velocities[i];
                double newVY = output.velocities[n + i];
                double newVZ = output.velocities[n * 2 + i];
                e.setPos(newX, newY, newZ);
                e.setDeltaMovement(newVX, newVY, newVZ);
            }
            if (GPUConfig.getInstance().logPerformance) {
                LOGGER.info("[GPUMod] GPU physics updated " + n + " entities");
            }
        }
        catch (Throwable e) {
            GPUMod.logTaskFailure("[GPUMod] Entity physics GPU failed", e);
        }
    }
}

