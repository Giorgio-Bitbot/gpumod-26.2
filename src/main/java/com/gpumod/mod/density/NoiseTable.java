/*
 * Decompiled with CFR 0.152.
 */
package com.gpumod.mod.density;

import com.gpumod.mod.density.DensityUnsupportedException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

public final class NoiseTable {
    private static final String IMPROVED_NOISE = "net.minecraft.world.level.levelgen.synth.ImprovedNoise";
    private static final String PERLIN_NOISE = "net.minecraft.world.level.levelgen.synth.PerlinNoise";
    private static final String NORMAL_NOISE = "net.minecraft.world.level.levelgen.synth.NormalNoise";
    private static final String BLENDED_NOISE = "net.minecraft.world.level.levelgen.synth.BlendedNoise";
    private final List<byte[]> permutations = new ArrayList<byte[]>();
    private final List<double[]> offsets = new ArrayList<double[]>();
    private final List<Double> amplitudes = new ArrayList<Double>();
    private int stacks;

    public int stackCount() {
        return this.stacks;
    }

    public int octaveCount() {
        return this.permutations.size();
    }

    public byte[] permutations() {
        byte[] flat = new byte[this.permutations.size() * 256];
        for (int i = 0; i < this.permutations.size(); ++i) {
            System.arraycopy(this.permutations.get(i), 0, flat, i * 256, 256);
        }
        return flat;
    }

    public double[] offsets() {
        double[] flat = new double[this.offsets.size() * 3];
        for (int i = 0; i < this.offsets.size(); ++i) {
            System.arraycopy(this.offsets.get(i), 0, flat, i * 3, 3);
        }
        return flat;
    }

    public double[] amplitudes() {
        double[] flat = new double[this.amplitudes.size()];
        for (int i = 0; i < flat.length; ++i) {
            flat[i] = this.amplitudes.get(i);
        }
        return flat;
    }

    public PerlinRef addPerlin(Object perlinNoise) {
        return this.addPerlin(perlinNoise, false);
    }

    public PerlinRef addPerlin(Object perlinNoise, boolean reversed) {
        ++this.stacks;
        int base = this.permutations.size();
        Object[] octaves = (Object[])NoiseTable.readField(perlinNoise, PERLIN_NOISE, "noiseLevels");
        Object amplitudeList = NoiseTable.readField(perlinNoise, PERLIN_NOISE, "amplitudes");
        double valueFactor = (Double)NoiseTable.readField(perlinNoise, PERLIN_NOISE, "lowestFreqValueFactor");
        double inputFactor = (Double)NoiseTable.readField(perlinNoise, PERLIN_NOISE, "lowestFreqInputFactor");
        for (int i = 0; i < octaves.length; ++i) {
            int source = reversed ? octaves.length - 1 - i : i;
            Object octave = octaves[source];
            if (octave == null) {
                this.permutations.add(new byte[256]);
                this.offsets.add(new double[3]);
                this.amplitudes.add(0.0);
                continue;
            }
            this.permutations.add((byte[])NoiseTable.readField(octave, IMPROVED_NOISE, "p"));
            this.offsets.add(new double[]{(Double)NoiseTable.readField(octave, IMPROVED_NOISE, "xo"), (Double)NoiseTable.readField(octave, IMPROVED_NOISE, "yo"), (Double)NoiseTable.readField(octave, IMPROVED_NOISE, "zo")});
            this.amplitudes.add(NoiseTable.amplitudeAt(amplitudeList, source));
        }
        return new PerlinRef(base, octaves.length, inputFactor, valueFactor);
    }

    public NormalRef addNormal(Object normalNoise) {
        double valueFactor = (Double)NoiseTable.readField(normalNoise, NORMAL_NOISE, "valueFactor");
        PerlinRef first = this.addPerlin(NoiseTable.readField(normalNoise, NORMAL_NOISE, "first"));
        PerlinRef second = this.addPerlin(NoiseTable.readField(normalNoise, NORMAL_NOISE, "second"));
        return new NormalRef(first, second, valueFactor);
    }

    public BlendedRef addBlended(Object blendedNoise) {
        Object[] stacks = NoiseTable.blendedStacks(blendedNoise);
        int minBase = this.addPerlin(stacks[0], true).base();
        int maxBase = this.addPerlin(stacks[1], true).base();
        int mainBase = this.addPerlin(stacks[2], true).base();
        return new BlendedRef(minBase, maxBase, mainBase, (Double)NoiseTable.readField(blendedNoise, BLENDED_NOISE, "xzScale"), (Double)NoiseTable.readField(blendedNoise, BLENDED_NOISE, "yScale"), (Double)NoiseTable.readField(blendedNoise, BLENDED_NOISE, "xzFactor"), (Double)NoiseTable.readField(blendedNoise, BLENDED_NOISE, "yFactor"), (Double)NoiseTable.readField(blendedNoise, BLENDED_NOISE, "smearScaleMultiplier"));
    }

    private static Object[] blendedStacks(Object blendedNoise) {
        try {
            Class<?> perlin = Class.forName(PERLIN_NOISE);
            ArrayList<Object> found = new ArrayList<Object>(3);
            for (Field field : Class.forName(BLENDED_NOISE).getDeclaredFields()) {
                if (field.getType() != perlin) continue;
                field.setAccessible(true);
                found.add(field.get(blendedNoise));
            }
            if (found.size() != 3) {
                throw new DensityUnsupportedException("BlendedNoise should hold 3 Perlin stacks, found " + found.size());
            }
            return found.toArray();
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot read BlendedNoise stacks: " + String.valueOf(e));
        }
    }

    private static double amplitudeAt(Object doubleList, int index) {
        try {
            return (Double)doubleList.getClass().getMethod("getDouble", Integer.TYPE).invoke(doubleList, index);
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot read octave amplitude: " + String.valueOf(e));
        }
    }

    private static Object readField(Object instance, String className, String fieldName) {
        try {
            Field field = Class.forName(className).getDeclaredField(fieldName);
            field.setAccessible(true);
            return field.get(instance);
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot read " + className + "." + fieldName + " (mapping change?): " + String.valueOf(e));
        }
    }

    public record PerlinRef(int base, int count, double inputFactor, double valueFactor) {
    }

    public record NormalRef(PerlinRef first, PerlinRef second, double valueFactor) {
    }

    public record BlendedRef(int minBase, int maxBase, int mainBase, double xzScale, double yScale, double xzFactor, double yFactor, double smear) {
    }
}

