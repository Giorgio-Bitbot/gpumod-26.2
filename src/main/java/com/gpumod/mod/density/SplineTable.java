/*
 * Decompiled with CFR 0.152.
 */
package com.gpumod.mod.density;

import com.gpumod.mod.density.DensityUnsupportedException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

public final class SplineTable {
    private static final String CONSTANT = "net.minecraft.util.CubicSpline.Constant";
    private static final String MULTIPOINT = "net.minecraft.util.CubicSpline.Multipoint";
    private static final String COORDINATE = "net.minecraft.world.level.levelgen.DensityFunctions.Spline.Coordinate";
    static final int KIND_CONSTANT = 0;
    static final int KIND_MULTIPOINT = 1;
    private final List<Integer> kinds = new ArrayList<Integer>();
    private final List<Float> constants = new ArrayList<Float>();
    private final List<Integer> coordSlots = new ArrayList<Integer>();
    private final List<Integer> pointStarts = new ArrayList<Integer>();
    private final List<Integer> pointCounts = new ArrayList<Integer>();
    private final List<Float> locations = new ArrayList<Float>();
    private final List<Float> derivatives = new ArrayList<Float>();
    private final List<Integer> children = new ArrayList<Integer>();
    private final List<Object> coordinateFunctions = new ArrayList<Object>();

    public int nodeCount() {
        return this.kinds.size();
    }

    public int coordinateCount() {
        return this.coordinateFunctions.size();
    }

    public List<Object> coordinateFunctions() {
        return this.coordinateFunctions;
    }

    public int[] kinds() {
        return SplineTable.toIntArray(this.kinds);
    }

    public float[] constants() {
        return SplineTable.toFloatArray(this.constants);
    }

    public int[] coordSlots() {
        return SplineTable.toIntArray(this.coordSlots);
    }

    public int[] pointStarts() {
        return SplineTable.toIntArray(this.pointStarts);
    }

    public int[] pointCounts() {
        return SplineTable.toIntArray(this.pointCounts);
    }

    public float[] locations() {
        return SplineTable.toFloatArray(this.locations);
    }

    public float[] derivatives() {
        return SplineTable.toFloatArray(this.derivatives);
    }

    public int[] children() {
        return SplineTable.toIntArray(this.children);
    }

    public int add(Object spline) {
        if (SplineTable.isA(spline, CONSTANT)) {
            float value = ((Number)SplineTable.call(spline, "value")).floatValue();
            return this.addConstant(value);
        }
        if (!SplineTable.isA(spline, MULTIPOINT)) {
            throw new DensityUnsupportedException("unsupported spline node: " + String.valueOf(spline.getClass()));
        }
        float[] pointLocations = (float[])SplineTable.call(spline, "locations");
        float[] pointDerivatives = (float[])SplineTable.call(spline, "derivatives");
        Object valuesObject = SplineTable.call(spline, "values");
        if (!(valuesObject instanceof List)) {
            throw new DensityUnsupportedException("spline values are not a list");
        }
        List values = (List)valuesObject;
        if (pointLocations.length != values.size() || pointLocations.length != pointDerivatives.length) {
            throw new DensityUnsupportedException("spline arrays disagree in length");
        }
        int[] childIndices = new int[values.size()];
        for (int i = 0; i < values.size(); ++i) {
            childIndices[i] = this.add(values.get(i));
        }
        int coordSlot = this.addCoordinate(SplineTable.call(spline, "coordinate"));
        int pointStart = this.locations.size();
        for (int i = 0; i < pointLocations.length; ++i) {
            this.locations.add(Float.valueOf(pointLocations[i]));
            this.derivatives.add(Float.valueOf(pointDerivatives[i]));
            this.children.add(childIndices[i]);
        }
        this.kinds.add(1);
        this.constants.add(Float.valueOf(0.0f));
        this.coordSlots.add(coordSlot);
        this.pointStarts.add(pointStart);
        this.pointCounts.add(pointLocations.length);
        return this.kinds.size() - 1;
    }

    private int addConstant(float value) {
        this.kinds.add(0);
        this.constants.add(Float.valueOf(value));
        this.coordSlots.add(0);
        this.pointStarts.add(0);
        this.pointCounts.add(0);
        return this.kinds.size() - 1;
    }

    private int addCoordinate(Object coordinate) {
        if (!SplineTable.isA(coordinate, COORDINATE)) {
            throw new DensityUnsupportedException("unsupported spline coordinate: " + String.valueOf(coordinate.getClass()));
        }
        Object holder = SplineTable.call(coordinate, "function");
        this.coordinateFunctions.add(SplineTable.unwrapHolder(holder));
        return this.coordinateFunctions.size() - 1;
    }

    private static Object unwrapHolder(Object holder) {
        try {
            Method value = Class.forName("net.minecraft.core.Holder").getMethod("value", new Class[0]);
            value.setAccessible(true);
            Object function = value.invoke(holder, new Object[0]);
            if (function != null) {
                return function;
            }
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot unwrap spline coordinate holder: " + String.valueOf(e));
        }
        throw new DensityUnsupportedException("spline coordinate holder is unbound");
    }

    private static boolean isA(Object value, String typeName) {
        try {
            return Class.forName(typeName).isInstance(value);
        }
        catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static Object call(Object target, String accessor) {
        try {
            Method method = target.getClass().getMethod(accessor, new Class[0]);
            method.setAccessible(true);
            return method.invoke(target, new Object[0]);
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot read " + accessor + " on " + target.getClass().getName() + ": " + String.valueOf(e));
        }
    }

    private static int[] toIntArray(List<Integer> values) {
        int[] out = new int[Math.max(1, values.size())];
        for (int i = 0; i < values.size(); ++i) {
            out[i] = values.get(i);
        }
        return out;
    }

    private static float[] toFloatArray(List<Float> values) {
        float[] out = new float[Math.max(1, values.size())];
        for (int i = 0; i < values.size(); ++i) {
            out[i] = values.get(i).floatValue();
        }
        return out;
    }
}

