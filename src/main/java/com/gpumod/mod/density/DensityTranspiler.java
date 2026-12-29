/*
 * Decompiled with CFR 0.152.
 */
package com.gpumod.mod.density;

import com.gpumod.mod.density.DensityUnsupportedException;
import com.gpumod.mod.density.GpuDensityFunction;
import com.gpumod.mod.density.NoiseTable;
import com.gpumod.mod.density.SplineTable;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

public final class DensityTranspiler {
    private static final String PREFIX = "net.minecraft.world.level.levelgen.DensityFunctions$";
    private static final String CONSTANT = "net.minecraft.world.level.levelgen.DensityFunctions.Constant";
    private static final String TWO_ARG = "net.minecraft.world.level.levelgen.DensityFunctions.TwoArgumentSimpleFunction";
    private static final String UNARY = "net.minecraft.world.level.levelgen.DensityFunctions.Mapped";
    private static final String NOISE = "net.minecraft.world.level.levelgen.DensityFunctions.Noise";
    private static final String SHIFTED_NOISE = "net.minecraft.world.level.levelgen.DensityFunctions.ShiftedNoise";
    private static final String RANGE_CHOICE = "net.minecraft.world.level.levelgen.DensityFunctions.RangeChoice";
    private static final String CLAMP = "net.minecraft.world.level.levelgen.DensityFunctions.Clamp";
    private static final String Y_GRADIENT = "net.minecraft.world.level.levelgen.DensityFunctions.YClampedGradient";
    private static final String MARKER = "net.minecraft.world.level.levelgen.DensityFunctions.MarkerOrMarked";
    private static final String SHIFT_A = "net.minecraft.world.level.levelgen.DensityFunctions.ShiftA";
    private static final String SHIFT_B = "net.minecraft.world.level.levelgen.DensityFunctions.ShiftB";
    private static final String SHIFT = "net.minecraft.world.level.levelgen.DensityFunctions.Shift";
    private static final String BLEND_ALPHA = "net.minecraft.world.level.levelgen.DensityFunctions.BlendAlpha";
    private static final String BLEND_OFFSET = "net.minecraft.world.level.levelgen.DensityFunctions.BlendOffset";
    private static final String BLEND_DENSITY = "net.minecraft.world.level.levelgen.DensityFunctions.BlendDensity";
    private static final String BLENDED_NOISE = "net.minecraft.world.level.levelgen.synth.BlendedNoise";
    private static final String SPLINE = "net.minecraft.world.level.levelgen.DensityFunctions.Spline";
    private static final String REGISTRY_HOLDER = "net.minecraft.world.level.levelgen.DensityFunctions.HolderHolder";
    private static final String FIND_TOP_SURFACE = "net.minecraft.world.level.levelgen.DensityFunctions.FindTopSurface";
    private static final String WEIRD_SCALED = "net.minecraft.world.level.levelgen.DensityFunctions.WeirdScaledSampler";
    private final NoiseTable noiseTable = new NoiseTable();
    private final SplineTable splineTable = new SplineTable();
    private final Map<Object, String> emitted = new IdentityHashMap<Object, String>();
    private final List<String> statements = new ArrayList<String>();
    private int nextTemp;
    private boolean blendSensitive;

    public static Program transpile(Object root) {
        return DensityTranspiler.compile(root, DensityTranspiler.runtimeTemplate());
    }

    public static String runtimeTemplate() {
        String string;
        block9: {
            InputStream stream = DensityTranspiler.class.getResourceAsStream("/kernels/density_runtime.cl");
            try {
                if (stream == null) {
                    throw new IllegalStateException("kernels/density_runtime.cl is missing from the jar");
                }
                string = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                if (stream == null) break block9;
            }
            catch (Throwable throwable) {
                try {
                    if (stream != null) {
                        try {
                            stream.close();
                        }
                        catch (Throwable throwable2) {
                            throwable.addSuppressed(throwable2);
                        }
                    }
                    throw throwable;
                }
                catch (IOException e) {
                    throw new IllegalStateException("cannot read the density kernel runtime template", e);
                }
            }
            stream.close();
        }
        return string;
    }

    public static Program compile(Object root, String runtimeTemplate) {
        DensityTranspiler transpiler = new DensityTranspiler();
        String result = transpiler.emit(root);
        StringBuilder function = new StringBuilder();
        function.append("static double density_eval(const NoiseData *noise, const SplineData *spline,\n").append("                          __global const double *amplitudes,\n").append("                          int x, int y, int z) {\n");
        int coordinateSlots = transpiler.splineTable.coordinateCount();
        if (coordinateSlots > 0) {
            function.append("    float spline_coords[").append(coordinateSlots).append("];\n");
        }
        for (String statement : transpiler.statements) {
            function.append("    ").append(statement).append('\n');
        }
        function.append("    return ").append(result).append(";\n}\n");
        String source = runtimeTemplate.replace("GENERATED_SPLINE_EVAL", transpiler.emitSplineEvaluator()).replace("GENERATED_BODY", function.toString());
        return new Program(source, transpiler.noiseTable, transpiler.splineTable, transpiler.blendSensitive);
    }

    private String emitSplineEvaluator() {
        int nodes = this.splineTable.nodeCount();
        if (nodes == 0) {
            return "static float spline_eval(const SplineData *spline, int node,\n                          const float *coords) {\n    return 0.0f;\n}\n";
        }
        return "#define SPLINE_NODE_COUNT %d\n\n/*\n * Evaluates every spline node bottom-up and returns the requested\n * one. Children always have lower indices than their parents, so a\n * single forward sweep suffices and no recursion is needed.\n */\nstatic float spline_eval(const SplineData *spline, int node,\n                          const float *coords) {\n    float values[SPLINE_NODE_COUNT];\n    for (int n = 0; n < SPLINE_NODE_COUNT; ++n) {\n        if (spline->kinds[n] == 0) {\n            values[n] = spline->constants[n];\n            continue;\n        }\n        float coordinate = coords[spline->coord_slots[n]];\n        int base = spline->point_starts[n];\n        int count = spline->point_counts[n];\n\n        /* findInterval: (first index with coordinate < location) - 1 */\n        int first = count;\n        for (int p = 0; p < count; ++p) {\n            if (coordinate < spline->locations[base + p]) {\n                first = p;\n                break;\n            }\n        }\n        int i = first - 1;\n        int last = count - 1;\n\n        if (i < 0) {\n            values[n] = spline_extend(coordinate,\n                    spline->locations[base],\n                    values[spline->children[base]],\n                    spline->derivatives[base]);\n        } else if (i == last) {\n            values[n] = spline_extend(coordinate,\n                    spline->locations[base + last],\n                    values[spline->children[base + last]],\n                    spline->derivatives[base + last]);\n        } else {\n            float g = spline->locations[base + i];\n            float h = spline->locations[base + i + 1];\n            float k = (coordinate - g) / (h - g);\n            float lo = values[spline->children[base + i]];\n            float hi = values[spline->children[base + i + 1]];\n            float dlo = spline->derivatives[base + i];\n            float dhi = spline->derivatives[base + i + 1];\n            float p1 = dlo * (h - g) - (hi - lo);\n            float q1 = -dhi * (h - g) + (hi - lo);\n            values[n] = mc_lerp_f(k, lo, hi)\n                    + k * (1.0f - k) * mc_lerp_f(k, p1, q1);\n        }\n    }\n    return values[node];\n}\n".formatted(nodes);
    }

    private DensityTranspiler() {
    }

    private String emit(Object node) {
        String existing = this.emitted.get(node);
        if (existing != null) {
            return existing;
        }
        String expression = this.emitUncached(node);
        String name = "t" + this.nextTemp++;
        this.statements.add("double " + name + " = " + expression + ";");
        this.emitted.put(node, name);
        return name;
    }

    private String temp(String type, String expression) {
        String name = "t" + this.nextTemp++;
        this.statements.add(type + " " + name + " = " + expression + ";");
        return name;
    }

    private static boolean isA(Object node, String typeName) {
        try {
            return Class.forName(typeName).isInstance(node);
        }
        catch (ClassNotFoundException e) {
            return false;
        }
    }

    private String emitUncached(Object node) {
        if (node instanceof GpuDensityFunction) {
            GpuDensityFunction gpu = (GpuDensityFunction)node;
            return this.emit(gpu.unwrap());
        }
        String type = node.getClass().getName();
        if (DensityTranspiler.isA(node, TWO_ARG)) {
            return this.emitTwoArgument(node);
        }
        if (DensityTranspiler.isA(node, MARKER)) {
            return this.emitMarker(node);
        }
        if (type.equals(UNARY)) {
            return this.emitUnary(node);
        }
        if (type.equals(CONSTANT)) {
            return DensityTranspiler.literal(DensityTranspiler.component(node, 0, Double.TYPE));
        }
        if (type.equals(BLENDED_NOISE)) {
            return this.emitBlendedNoise(node);
        }
        if (type.equals(CLAMP)) {
            return this.emitClamp(node);
        }
        if (type.equals(Y_GRADIENT)) {
            return this.emitYGradient(node);
        }
        if (type.equals(RANGE_CHOICE)) {
            return this.emitRangeChoice(node);
        }
        if (type.equals(BLEND_ALPHA)) {
            this.blendSensitive = true;
            return DensityTranspiler.literal(1.0);
        }
        if (type.equals(BLEND_OFFSET)) {
            this.blendSensitive = true;
            return DensityTranspiler.literal(0.0);
        }
        if (type.equals(BLEND_DENSITY)) {
            this.blendSensitive = true;
            return this.emit(DensityTranspiler.wrapped(node));
        }
        if (type.equals(NOISE)) {
            return this.emitNoise(node);
        }
        if (type.equals(SHIFTED_NOISE)) {
            return this.emitShiftedNoise(node);
        }
        if (type.equals(SHIFT_A) || type.equals(SHIFT_B) || type.equals(SHIFT)) {
            return this.emitShift(node, type);
        }
        if (type.equals(SPLINE)) {
            return this.emitSpline(node);
        }
        if (type.equals(WEIRD_SCALED)) {
            return this.emitWeirdScaledSampler(node);
        }
        if (type.equals(REGISTRY_HOLDER)) {
            return this.emit(DensityTranspiler.unwrapHolder(DensityTranspiler.call(node, "function")));
        }
        if (type.equals(FIND_TOP_SURFACE)) {
            throw new DensityUnsupportedException("find_top_surface needs per-column iteration; left on the CPU");
        }
        throw new DensityUnsupportedException("unsupported density function: " + type);
    }

    private String emitSpline(Object node) {
        Object cubicSpline = DensityTranspiler.call(node, "spline");
        int firstCoordinate = this.splineTable.coordinateCount();
        int root = this.splineTable.add(cubicSpline);
        List<Object> coordinates = this.splineTable.coordinateFunctions();
        for (int slot = firstCoordinate; slot < coordinates.size(); ++slot) {
            String value = this.emit(coordinates.get(slot));
            this.statements.add("spline_coords[" + slot + "] = (float)" + value + ";");
        }
        return "(double)spline_eval(spline, " + root + ", spline_coords)";
    }

    private String emitWeirdScaledSampler(Object node) {
        String input = this.emit(DensityTranspiler.call(node, "input"));
        Object mapper = DensityTranspiler.call(node, "rarityValueMapper");
        RarityMapping rarity = RarityMapping.of(mapper);
        NoiseTable.NormalRef ref = this.noiseTable.addNormal(DensityTranspiler.normalNoiseOf(DensityTranspiler.call(node, "noise")));
        String rarityTemp = this.temp("double", rarity.emit(input));
        return "(" + rarityTemp + " * fabs(" + this.normalCall(ref, "(double)x / " + rarityTemp, "(double)y / " + rarityTemp, "(double)z / " + rarityTemp) + "))";
    }

    private String emitMarker(Object node) {
        String wrapping;
        switch (wrapping = DensityTranspiler.enumName(DensityTranspiler.call(node, "type"))) {
            case "cache_2d": 
            case "cache_once": 
            case "cache_all_in_cell": {
                break;
            }
            default: {
                throw new DensityUnsupportedException(wrapping + " changes the sampled value; the GPU node belongs below it");
            }
        }
        return this.emit(DensityTranspiler.call(node, "wrapped"));
    }

    private String emitBlendedNoise(Object node) {
        NoiseTable.BlendedRef ref = this.noiseTable.addBlended(node);
        return String.format(Locale.ROOT, "blended_noise(noise, amplitudes, %d, %d, %d, %s, %s, %s, %s, %s, (double)x, (double)y, (double)z)", ref.minBase(), ref.maxBase(), ref.mainBase(), DensityTranspiler.literal(ref.xzScale()), DensityTranspiler.literal(ref.yScale()), DensityTranspiler.literal(ref.xzFactor()), DensityTranspiler.literal(ref.yFactor()), DensityTranspiler.literal(ref.smear()));
    }

    private String emitNoise(Object node) {
        Object holder = DensityTranspiler.component(node, 0, Object.class);
        double xzScale = DensityTranspiler.component(node, 1, Double.TYPE);
        double yScale = DensityTranspiler.component(node, 2, Double.TYPE);
        NoiseTable.NormalRef ref = this.noiseTable.addNormal(DensityTranspiler.normalNoiseOf(holder));
        return this.normalCall(ref, "(double)x * " + DensityTranspiler.literal(xzScale), "(double)y * " + DensityTranspiler.literal(yScale), "(double)z * " + DensityTranspiler.literal(xzScale));
    }

    private String emitShiftedNoise(Object node) {
        String shiftX = this.emit(DensityTranspiler.component(node, 0, Object.class));
        String shiftY = this.emit(DensityTranspiler.component(node, 1, Object.class));
        String shiftZ = this.emit(DensityTranspiler.component(node, 2, Object.class));
        double xzScale = DensityTranspiler.component(node, 3, Double.TYPE);
        double yScale = DensityTranspiler.component(node, 4, Double.TYPE);
        Object holder = DensityTranspiler.component(node, 5, Object.class);
        NoiseTable.NormalRef ref = this.noiseTable.addNormal(DensityTranspiler.normalNoiseOf(holder));
        return this.normalCall(ref, "(double)x * " + DensityTranspiler.literal(xzScale) + " + " + shiftX, "(double)y * " + DensityTranspiler.literal(yScale) + " + " + shiftY, "(double)z * " + DensityTranspiler.literal(xzScale) + " + " + shiftZ);
    }

    private String emitShift(Object node, String type) {
        Object holder = DensityTranspiler.component(node, 0, Object.class);
        NoiseTable.NormalRef ref = this.noiseTable.addNormal(DensityTranspiler.normalNoiseOf(holder));
        String call = switch (type) {
            case SHIFT_A -> this.normalCall(ref, "(double)x * 0.25", "0.0", "(double)z * 0.25");
            case SHIFT_B -> this.normalCall(ref, "(double)z * 0.25", "(double)x * 0.25", "0.0");
            default -> this.normalCall(ref, "(double)x * 0.25", "(double)y * 0.25", "(double)z * 0.25");
        };
        return "(" + call + " * 4.0)";
    }

    private String normalCall(NoiseTable.NormalRef ref, String x, String y, String z) {
        return String.format(Locale.ROOT, "normal_noise(noise, amplitudes, %d, %d, %s, %s, %d, %d, %s, %s, %s, %s, %s, %s)", ref.first().base(), ref.first().count(), DensityTranspiler.literal(ref.first().inputFactor()), DensityTranspiler.literal(ref.first().valueFactor()), ref.second().base(), ref.second().count(), DensityTranspiler.literal(ref.second().inputFactor()), DensityTranspiler.literal(ref.second().valueFactor()), DensityTranspiler.literal(ref.valueFactor()), x, y, z);
    }

    private String emitTwoArgument(Object node) {
        Object operation = DensityTranspiler.call(node, "type");
        String left = this.emit(DensityTranspiler.call(node, "argument1"));
        String right = this.emit(DensityTranspiler.call(node, "argument2"));
        return switch (DensityTranspiler.enumName(operation)) {
            case "add" -> "(" + left + " + " + right + ")";
            case "mul" -> "(" + left + " * " + right + ")";
            case "min" -> "fmin(" + left + ", " + right + ")";
            case "max" -> "fmax(" + left + ", " + right + ")";
            default -> throw new DensityUnsupportedException("unknown binary op " + DensityTranspiler.enumName(operation));
        };
    }

    private String emitUnary(Object node) {
        Object operation = DensityTranspiler.call(node, "type");
        String input = this.emit(DensityTranspiler.call(node, "input"));
        return switch (DensityTranspiler.enumName(operation)) {
            case "abs" -> "fabs(" + input + ")";
            case "square" -> "(" + input + " * " + input + ")";
            case "cube" -> "(" + input + " * " + input + " * " + input + ")";
            case "half_negative" -> "(" + input + " > 0.0 ? " + input + " : " + input + " * 0.5)";
            case "quarter_negative" -> "(" + input + " > 0.0 ? " + input + " : " + input + " * 0.25)";
            case "invert" -> "(1.0 / " + input + ")";
            case "squeeze" -> "({ double s = mc_clamp(" + input + ", -1.0, 1.0); s / 2.0 - s * s * s / 24.0; })";
            default -> throw new DensityUnsupportedException("unknown unary op " + DensityTranspiler.enumName(operation));
        };
    }

    private String emitClamp(Object node) {
        String input = this.emit(DensityTranspiler.call(node, "input"));
        double min = (Double)DensityTranspiler.call(node, "minValue");
        double max = (Double)DensityTranspiler.call(node, "maxValue");
        return "mc_clamp(" + input + ", " + DensityTranspiler.literal(min) + ", " + DensityTranspiler.literal(max) + ")";
    }

    private String emitYGradient(Object node) {
        double fromY = DensityTranspiler.component(node, 0, Integer.TYPE).intValue();
        double toY = DensityTranspiler.component(node, 1, Integer.TYPE).intValue();
        double fromValue = DensityTranspiler.component(node, 2, Double.TYPE);
        double toValue = DensityTranspiler.component(node, 3, Double.TYPE);
        return "mc_clamped_lerp(" + DensityTranspiler.literal(fromValue) + ", " + DensityTranspiler.literal(toValue) + ", mc_inverse_lerp((double)y, " + DensityTranspiler.literal(fromY) + ", " + DensityTranspiler.literal(toY) + "))";
    }

    private String emitRangeChoice(Object node) {
        String input = this.emit(DensityTranspiler.component(node, 0, Object.class));
        double min = DensityTranspiler.component(node, 1, Double.TYPE);
        double max = DensityTranspiler.component(node, 2, Double.TYPE);
        String inRange = this.emit(DensityTranspiler.component(node, 3, Object.class));
        String outOfRange = this.emit(DensityTranspiler.component(node, 4, Object.class));
        return "((" + input + " >= " + DensityTranspiler.literal(min) + " && " + input + " < " + DensityTranspiler.literal(max) + ") ? " + inRange + " : " + outOfRange + ")";
    }

    private static Object call(Object node, String accessor) {
        try {
            Method method = node.getClass().getMethod(accessor, new Class[0]);
            method.setAccessible(true);
            return method.invoke(node, new Object[0]);
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot read " + accessor + " on " + node.getClass().getName() + ": " + String.valueOf(e));
        }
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
            throw new DensityUnsupportedException("cannot unwrap registry holder: " + String.valueOf(e));
        }
        throw new DensityUnsupportedException("registry holder is unbound: " + String.valueOf(holder.getClass()));
    }

    private static Object wrapped(Object node) {
        try {
            Class<?> densityFunction = Class.forName("net.minecraft.world.level.levelgen.DensityFunction");
            for (Method method : node.getClass().getMethods()) {
                if (method.getParameterCount() != 0 || !densityFunction.isAssignableFrom(method.getReturnType())) continue;
                method.setAccessible(true);
                return method.invoke(node, new Object[0]);
            }
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot unwrap " + String.valueOf(node.getClass()) + ": " + String.valueOf(e));
        }
        throw new DensityUnsupportedException("no wrapped function on " + String.valueOf(node.getClass()));
    }

    private static <T> T component(Object node, int index, Class<T> expected) {
        RecordComponent[] components = node.getClass().getRecordComponents();
        if (components == null) {
            throw new DensityUnsupportedException(String.valueOf(node.getClass()) + " is not a record");
        }
        int seen = 0;
        for (RecordComponent component : components) {
            if (DensityTranspiler.isBound(component.getName())) continue;
            if (seen == index) {
                try {
                    Method accessor = component.getAccessor();
                    accessor.setAccessible(true);
                    return (T)accessor.invoke(node, new Object[0]);
                }
                catch (ReflectiveOperationException e) {
                    throw new DensityUnsupportedException("cannot read component: " + String.valueOf(e));
                }
            }
            ++seen;
        }
        throw new DensityUnsupportedException("component " + index + " missing on " + String.valueOf(node.getClass()));
    }

    private static boolean isBound(String componentName) {
        return "minValue".equals(componentName) || "maxValue".equals(componentName);
    }

    private static String enumName(Object value) {
        try {
            Method serialized = value.getClass().getMethod("getSerializedName", new Class[0]);
            serialized.setAccessible(true);
            return (String)serialized.invoke(value, new Object[0]);
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot read operation name from " + String.valueOf(value.getClass()) + ": " + String.valueOf(e));
        }
    }

    private static Object normalNoiseOf(Object holder) {
        try {
            Class<?> normalNoise = Class.forName("net.minecraft.world.level.levelgen.synth.NormalNoise");
            for (Method method : holder.getClass().getMethods()) {
                if (method.getParameterCount() != 0 || method.getReturnType() != normalNoise) continue;
                method.setAccessible(true);
                Object noise = method.invoke(holder, new Object[0]);
                if (noise == null) {
                    throw new DensityUnsupportedException("noise holder is unbound");
                }
                return noise;
            }
        }
        catch (ReflectiveOperationException e) {
            throw new DensityUnsupportedException("cannot read noise holder: " + String.valueOf(e));
        }
        throw new DensityUnsupportedException("no NormalNoise on " + String.valueOf(holder.getClass()));
    }

    private static String literal(double value) {
        if (value == (double)((long)value) && Math.abs(value) < 1.0E15) {
            return String.format(Locale.ROOT, "%d.0", (long)value);
        }
        return String.format(Locale.ROOT, "%.17g", value);
    }

    public record Program(String source, NoiseTable noiseTable, SplineTable splineTable, boolean blendSensitive) {
        public String fingerprint() {
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            }
            catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 is required", e);
            }
            digest.update(this.source.getBytes(StandardCharsets.UTF_8));
            digest.update(this.noiseTable.permutations());
            Program.update(digest, this.noiseTable.offsets());
            Program.update(digest, this.noiseTable.amplitudes());
            Program.update(digest, this.splineTable.kinds());
            Program.update(digest, this.splineTable.constants());
            Program.update(digest, this.splineTable.coordSlots());
            Program.update(digest, this.splineTable.pointStarts());
            Program.update(digest, this.splineTable.pointCounts());
            Program.update(digest, this.splineTable.locations());
            Program.update(digest, this.splineTable.derivatives());
            Program.update(digest, this.splineTable.children());
            return HexFormat.of().formatHex(digest.digest());
        }

        private static void update(MessageDigest digest, double[] values) {
            ByteBuffer buffer = ByteBuffer.allocate(values.length * 8 + 8);
            buffer.putInt(values.length).putInt(0);
            for (double value : values) {
                buffer.putDouble(value);
            }
            digest.update(buffer.array());
        }

        private static void update(MessageDigest digest, float[] values) {
            ByteBuffer buffer = ByteBuffer.allocate(values.length * 4 + 8);
            buffer.putInt(values.length).putInt(1);
            for (float value : values) {
                buffer.putFloat(value);
            }
            digest.update(buffer.array());
        }

        private static void update(MessageDigest digest, int[] values) {
            ByteBuffer buffer = ByteBuffer.allocate(values.length * 4 + 8);
            buffer.putInt(values.length).putInt(2);
            for (int value : values) {
                buffer.putInt(value);
            }
            digest.update(buffer.array());
        }
    }

    private record RarityMapping(String label, double[] thresholds, double[] values) {
        private static final int PROBES = 4096;

        static RarityMapping of(Object mapper) {
            RarityMapping[] candidates = new RarityMapping[]{new RarityMapping("type_1", new double[]{-0.5, 0.0, 0.5}, new double[]{0.75, 1.0, 1.5, 2.0}), new RarityMapping("type_2", new double[]{-0.75, -0.5, 0.5, 0.75}, new double[]{0.5, 0.75, 1.0, 2.0, 3.0})};
            DoubleUnaryOperator actual = RarityMapping.scaleFunction(mapper);
            for (RarityMapping candidate : candidates) {
                if (!candidate.matches(actual)) continue;
                return candidate;
            }
            throw new DensityUnsupportedException("weird_scaled_sampler uses an unrecognised rarity mapping");
        }

        private boolean matches(DoubleUnaryOperator actual) {
            for (double threshold : this.thresholds) {
                for (double probe : new double[]{Math.nextDown(threshold), threshold, Math.nextUp(threshold)}) {
                    if (Double.compare(this.apply(probe), actual.applyAsDouble(probe)) == 0) continue;
                    return false;
                }
            }
            for (int i = 0; i < 4096; ++i) {
                double probe = -2.0 + 4.0 * (double)i / 4095.0;
                if (Double.compare(this.apply(probe), actual.applyAsDouble(probe)) == 0) continue;
                return false;
            }
            return true;
        }

        private double apply(double value) {
            for (int i = 0; i < this.thresholds.length; ++i) {
                if (!(value < this.thresholds[i])) continue;
                return this.values[i];
            }
            return this.values[this.values.length - 1];
        }

        String emit(String input) {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < this.thresholds.length; ++i) {
                out.append('(').append(input).append(" < ").append(DensityTranspiler.literal(this.thresholds[i])).append(" ? ").append(DensityTranspiler.literal(this.values[i])).append(" : ");
            }
            out.append(DensityTranspiler.literal(this.values[this.values.length - 1]));
            out.append(")".repeat(this.thresholds.length));
            return out.toString();
        }

        private static DoubleUnaryOperator scaleFunction(Object mapper) {
            try {
                Field field = mapper.getClass().getDeclaredField("mapper");
                field.setAccessible(true);
                Object function = field.get(mapper);
                Method get = function.getClass().getMethod("get", Double.TYPE);
                get.setAccessible(true);
                return value -> {
                    try {
                        return (Double)get.invoke(function, value);
                    }
                    catch (ReflectiveOperationException e) {
                        throw new DensityUnsupportedException("rarity mapping is not callable: " + String.valueOf(e));
                    }
                };
            }
            catch (ReflectiveOperationException e) {
                throw new DensityUnsupportedException("cannot read the rarity mapping: " + String.valueOf(e));
            }
        }
    }
}

