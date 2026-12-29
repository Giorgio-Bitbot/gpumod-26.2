/*
 * Decompiled with CFR 0.152.
 */
package com.gpumod.core;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

public final class MemoryMarshaler {
    private MemoryMarshaler() {
    }

    public static void writeInts(ByteBuffer buffer, int[] data) {
        IntBuffer ib = buffer.asIntBuffer();
        ib.put(data);
        buffer.position(buffer.position() + data.length * 4);
    }

    public static int[] readInts(ByteBuffer buffer, int count) {
        int[] data = new int[count];
        IntBuffer ib = buffer.asIntBuffer();
        ib.get(data);
        buffer.position(buffer.position() + count * 4);
        return data;
    }

    public static void writeFloats(ByteBuffer buffer, float[] data) {
        FloatBuffer fb = buffer.asFloatBuffer();
        fb.put(data);
        buffer.position(buffer.position() + data.length * 4);
    }

    public static float[] readFloats(ByteBuffer buffer, int count) {
        float[] data = new float[count];
        FloatBuffer fb = buffer.asFloatBuffer();
        fb.get(data);
        buffer.position(buffer.position() + count * 4);
        return data;
    }

    public static void writeLong(ByteBuffer buffer, long value) {
        buffer.putLong(value);
    }

    public static void writeInt(ByteBuffer buffer, int value) {
        buffer.putInt(value);
    }

    public static void writeFloat(ByteBuffer buffer, float value) {
        buffer.putFloat(value);
    }

    public static byte pack4Bit(int high, int low) {
        return (byte)((high & 0xF) << 4 | low & 0xF);
    }

    public static int unpackHigh4(byte packed) {
        return packed >> 4 & 0xF;
    }

    public static int unpackLow4(byte packed) {
        return packed & 0xF;
    }

    public static int coordToIndex(int x, int y, int z, int sizeX, int sizeZ) {
        return (y * sizeZ + z) * sizeX + x;
    }

    public static int coordToIndex2D(int x, int z, int sizeX) {
        return z * sizeX + x;
    }

    public static void writeSoAPositions(ByteBuffer buffer, double[] x, double[] y, double[] z) {
        int i;
        int count = x.length;
        FloatBuffer fb = buffer.asFloatBuffer();
        for (i = 0; i < count; ++i) {
            fb.put((float)x[i]);
        }
        for (i = 0; i < count; ++i) {
            fb.put((float)y[i]);
        }
        for (i = 0; i < count; ++i) {
            fb.put((float)z[i]);
        }
        buffer.position(buffer.position() + count * 3 * 4);
    }

    public static void readSoAPositions(ByteBuffer buffer, float[] x, float[] y, float[] z) {
        int count = x.length;
        FloatBuffer fb = buffer.asFloatBuffer();
        fb.get(x);
        fb.get(y);
        fb.get(z);
        buffer.position(buffer.position() + count * 3 * 4);
    }
}

