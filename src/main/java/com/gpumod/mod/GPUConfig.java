/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.slf4j.Logger
 *  org.slf4j.LoggerFactory
 */
package com.gpumod.mod;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GPUConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger((String)"GPUMod");
    private static GPUConfig instance;
    public boolean chunkGenEnabled = false;
    public boolean lightingEnabled = false;
    public boolean pathfindingEnabled = false;
    public boolean explosionEnabled = false;
    public boolean redstoneEnabled = false;
    public boolean randomTickEnabled = false;
    public boolean structureGenEnabled = false;
    public boolean entityPhysicsEnabled = false;
    public boolean chunkGenVerify = false;
    public int chunkGenMinSubtree = 8;
    public int chunkGenMaxBatch = 1;
    public long chunkGenMinLingerMicros = 25L;
    public long chunkGenMaxLingerMicros = 400L;
    public int pathfindingMinBatch = 4;
    public int physicsMinEntities = 16;
    public int lightingMaxIterations = 15;
    public int pathfindingMaxIterations = 200;
    public int explosionMaxRaySteps = 32;
    public boolean debugMode = false;
    public boolean logPerformance = false;
    private static final String HEADER = "GPUMod Configuration - GPU Server Acceleration\n\nEvery task below defaults to false. Each one trades vanilla behaviour for\nGPU throughput, so enable them individually and knowingly:\n\n  chunkgen      Moves the noise density evaluation onto the GPU. This one\n                does NOT trade away vanilla behaviour: the density kernel\n                is transpiled from the world's own noise router and is\n                bit-for-bit identical to vanilla, so caves, biomes, ores,\n                surface rules and structures are all unchanged, and a\n                chunk generated on the CPU cannot be told from one\n                generated on the GPU. Any subtree the transpiler does not\n                recognise simply stays on the CPU.\n\n                MEASURED: correct but currently SLOWER than the CPU. A\n                1521-chunk Chunky pre-generation took 11s with it on\n                against 6s off. Minecraft asks for one cell column at a\n                time (49 values) and only one thread is in the noise\n                stage at once, so each dispatch is ~60us of latency for\n                ~30us of arithmetic and there is nothing to batch with.\n                The kernel itself runs at 46M samples/s; in situ it\n                manages 0.8M. Enable it for the bit-exactness, or to\n                experiment, not to go faster today.\n  lighting      REPLACES vanilla lighting. A 3x3 chunk neighbourhood is\n                flooded on the GPU and the centre chunk's light kept, so\n                light does cross chunk borders - but only one chunk's\n                worth. Vanilla's engine is global and incremental.\n\n                MEASURED: only ~23% of light values match vanilla, and it\n                writes light sections vanilla leaves empty. This is NOT a\n                vanilla-equivalent light engine and will look wrong.\n  pathfinding   REPLACES vanilla mob paths with a GPU A* over a nav grid.\n                Mobs will not route identically to vanilla.\n  explosion     REPLACES vanilla explosions. Blocks are removed, but there\n                is no entity damage, knockback, sound, or particles.\n  redstone      REPLACES vanilla wire updates with a batched GPU solve.\n                Only wire and directly adjacent power sources are modelled.\n  randomtick    RUNS IN ADDITION TO vanilla random ticks, so crops, fire and\n                ice effectively tick twice as often.\n  structuregen  RUNS IN ADDITION TO vanilla feature placement, so enabling it\n                adds ore on top of what vanilla already generated.\n  entityphysics RUNS IN ADDITION TO vanilla entity movement, so gravity and\n                drag are applied twice. Players are always excluded.\n\nSet debug=true and logPerformance=true to verify GPU offloading is working.";

    public static synchronized GPUConfig getInstance() {
        if (instance == null) {
            instance = new GPUConfig();
        }
        return instance;
    }

    public void load(Path configDir) {
        Path configFile = configDir.resolve("gpumod.properties");
        if (!Files.exists(configFile, new LinkOption[0])) {
            this.save(configFile);
            return;
        }
        Properties props = new Properties();
        try (InputStream is = Files.newInputStream(configFile, new OpenOption[0]);){
            props.load(is);
            this.chunkGenEnabled = this.getBool(props, "chunkgen.enabled", this.chunkGenEnabled);
            this.lightingEnabled = this.getBool(props, "lighting.enabled", this.lightingEnabled);
            this.pathfindingEnabled = this.getBool(props, "pathfinding.enabled", this.pathfindingEnabled);
            this.explosionEnabled = this.getBool(props, "explosion.enabled", this.explosionEnabled);
            this.redstoneEnabled = this.getBool(props, "redstone.enabled", this.redstoneEnabled);
            this.randomTickEnabled = this.getBool(props, "randomtick.enabled", this.randomTickEnabled);
            this.structureGenEnabled = this.getBool(props, "structuregen.enabled", this.structureGenEnabled);
            this.entityPhysicsEnabled = this.getBool(props, "entityphysics.enabled", this.entityPhysicsEnabled);
            this.chunkGenMaxBatch = this.getInt(props, "chunkgen.maxBatch", this.chunkGenMaxBatch);
            this.chunkGenVerify = this.getBool(props, "chunkgen.verify", this.chunkGenVerify);
            this.chunkGenMinSubtree = this.getInt(props, "chunkgen.minSubtree", this.chunkGenMinSubtree);
            this.chunkGenMinLingerMicros = this.getInt(props, "chunkgen.minLingerMicros", (int)this.chunkGenMinLingerMicros);
            this.chunkGenMaxLingerMicros = this.getInt(props, "chunkgen.maxLingerMicros", (int)this.chunkGenMaxLingerMicros);
            this.pathfindingMinBatch = this.getInt(props, "pathfinding.minBatch", this.pathfindingMinBatch);
            this.physicsMinEntities = this.getInt(props, "physics.minEntities", this.physicsMinEntities);
            this.lightingMaxIterations = this.getInt(props, "lighting.maxIterations", this.lightingMaxIterations);
            this.pathfindingMaxIterations = this.getInt(props, "pathfinding.maxIterations", this.pathfindingMaxIterations);
            this.explosionMaxRaySteps = this.getInt(props, "explosion.maxRaySteps", this.explosionMaxRaySteps);
            this.debugMode = this.getBool(props, "debug", this.debugMode);
            this.logPerformance = this.getBool(props, "logPerformance", this.logPerformance);
            LOGGER.info("[GPUMod] Configuration loaded from {}", (Object)configFile);
        }
        catch (IOException e) {
            LOGGER.warn("[GPUMod] Failed to load config: {}", (Object)e.getMessage());
            return;
        }
        this.save(configFile);
    }

    public void save(Path configFile) {
        Properties props = new Properties();
        props.setProperty("chunkgen.enabled", String.valueOf(this.chunkGenEnabled));
        props.setProperty("lighting.enabled", String.valueOf(this.lightingEnabled));
        props.setProperty("pathfinding.enabled", String.valueOf(this.pathfindingEnabled));
        props.setProperty("explosion.enabled", String.valueOf(this.explosionEnabled));
        props.setProperty("redstone.enabled", String.valueOf(this.redstoneEnabled));
        props.setProperty("randomtick.enabled", String.valueOf(this.randomTickEnabled));
        props.setProperty("structuregen.enabled", String.valueOf(this.structureGenEnabled));
        props.setProperty("entityphysics.enabled", String.valueOf(this.entityPhysicsEnabled));
        props.setProperty("chunkgen.maxBatch", String.valueOf(this.chunkGenMaxBatch));
        props.setProperty("chunkgen.verify", String.valueOf(this.chunkGenVerify));
        props.setProperty("chunkgen.minSubtree", String.valueOf(this.chunkGenMinSubtree));
        props.setProperty("chunkgen.minLingerMicros", String.valueOf(this.chunkGenMinLingerMicros));
        props.setProperty("chunkgen.maxLingerMicros", String.valueOf(this.chunkGenMaxLingerMicros));
        props.setProperty("pathfinding.minBatch", String.valueOf(this.pathfindingMinBatch));
        props.setProperty("physics.minEntities", String.valueOf(this.physicsMinEntities));
        props.setProperty("lighting.maxIterations", String.valueOf(this.lightingMaxIterations));
        props.setProperty("pathfinding.maxIterations", String.valueOf(this.pathfindingMaxIterations));
        props.setProperty("explosion.maxRaySteps", String.valueOf(this.explosionMaxRaySteps));
        props.setProperty("debug", String.valueOf(this.debugMode));
        props.setProperty("logPerformance", String.valueOf(this.logPerformance));
        try {
            Files.createDirectories(configFile.getParent(), new FileAttribute[0]);
            try (OutputStream os = Files.newOutputStream(configFile, new OpenOption[0]);){
                props.store(os, HEADER);
            }
        }
        catch (IOException e) {
            LOGGER.warn("[GPUMod] Failed to save config: {}", (Object)e.getMessage());
        }
    }

    private boolean getBool(Properties props, String key, boolean defaultVal) {
        return Boolean.parseBoolean(props.getProperty(key, String.valueOf(defaultVal)));
    }

    private int getInt(Properties props, String key, int defaultVal) {
        try {
            return Integer.parseInt(props.getProperty(key, String.valueOf(defaultVal)));
        }
        catch (NumberFormatException e) {
            return defaultVal;
        }
    }
}

