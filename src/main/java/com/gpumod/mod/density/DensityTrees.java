/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.world.level.levelgen.DensityFunction
 */
package com.gpumod.mod.density;

import com.gpumod.mod.density.GpuDensityFunction;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.levelgen.DensityFunction;

public final class DensityTrees {
    private static final String HOLDER = "net.minecraft.core.Holder";

    public static int size(Object node) {
        int total = 1;
        for (Object child : DensityTrees.children(node)) {
            total += DensityTrees.size(child);
        }
        return total;
    }

    public static void collectWrappers(Object node, List<GpuDensityFunction> out) {
        if (node instanceof GpuDensityFunction) {
            GpuDensityFunction wrapper = (GpuDensityFunction)node;
            out.add(wrapper);
            return;
        }
        for (Object child : DensityTrees.children(node)) {
            DensityTrees.collectWrappers(child, out);
        }
    }

    public static List<Object> children(Object node) {
        ArrayList<Object> found = new ArrayList<Object>();
        if (node instanceof GpuDensityFunction) {
            GpuDensityFunction wrapper = (GpuDensityFunction)node;
            found.add(wrapper.unwrap());
            return found;
        }
        RecordComponent[] components = node.getClass().getRecordComponents();
        if (components == null) {
            return found;
        }
        for (RecordComponent component : components) {
            Object inner;
            Object value;
            try {
                Method accessor = component.getAccessor();
                accessor.setAccessible(true);
                value = accessor.invoke(node, new Object[0]);
            }
            catch (ReflectiveOperationException e) {
                continue;
            }
            if (value == null) continue;
            if (value instanceof DensityFunction) {
                found.add(value);
                continue;
            }
            if (!DensityTrees.isA(value, HOLDER) || !((inner = DensityTrees.holderValue(value)) instanceof DensityFunction)) continue;
            found.add(inner);
        }
        return found;
    }

    private static Object holderValue(Object holder) {
        try {
            Method value = Class.forName(HOLDER).getMethod("value", new Class[0]);
            value.setAccessible(true);
            return value.invoke(holder, new Object[0]);
        }
        catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static boolean isA(Object value, String typeName) {
        try {
            return Class.forName(typeName).isInstance(value);
        }
        catch (ClassNotFoundException e) {
            return false;
        }
    }

    private DensityTrees() {
    }
}

