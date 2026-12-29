/*
 * Runtime support for transpiled Minecraft density functions.
 *
 * The tree itself is emitted as a straight-line `density_eval` body and pasted
 * in where GENERATED_BODY sits; everything below is the fixed support code it
 * calls. All arithmetic is double and matches Minecraft's operation order
 * step for step.
 *
 * FP_CONTRACT is off deliberately. Java never fuses a*b+c into a single rounded
 * FMA but NVIDIA's compiler does, and that alone is enough to make results drift
 * in the last ulp. With it off the GPU reproduces vanilla bit-for-bit; this was
 * measured, not assumed (see src/spike).
 */

#pragma OPENCL EXTENSION cl_khr_fp64 : enable
#pragma OPENCL FP_CONTRACT OFF

__constant int GRADIENTS[16][3] = {
    {1,1,0}, {-1,1,0}, {1,-1,0}, {-1,-1,0},
    {1,0,1}, {-1,0,1}, {1,0,-1}, {-1,0,-1},
    {0,1,1}, {0,-1,1}, {0,1,-1}, {0,-1,-1},
    {1,1,0}, {0,-1,1}, {-1,1,0}, {0,-1,-1}
};

/*
 * Octave layout. Every ImprovedNoise octave the tree uses is flattened into one
 * pair of arrays: a 256-byte permutation and three coordinate offsets, indexed
 * by a global octave id assigned at transpile time.
 */
typedef struct {
    __global const uchar *perms;    /* octave_count * 256 */
    __global const double *offsets; /* octave_count * 3 */
} NoiseData;

/* class_3532.method_15357 - floor to int */
static int mc_floor(double value) {
    int truncated = (int)value;
    return value < (double)truncated ? truncated - 1 : truncated;
}

/* class_3537.method_16452 - maintainPrecision */
static double maintain_precision(double value) {
    return value - (double)mc_floor(value / 3.3554432e7 + 0.5) * 3.3554432e7;
}

/* class_3532.method_16435 - perlin fade */
static double mc_fade(double t) {
    return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
}

static double mc_lerp(double t, double a, double b) {
    return a + t * (b - a);
}

/* class_3532.method_15390 - clampedLerp */
static double mc_clamped_lerp(double a, double b, double t) {
    if (t < 0.0) return a;
    if (t > 1.0) return b;
    return mc_lerp(t, a, b);
}

/* class_3532.method_15350 - clamp */
static double mc_clamp(double value, double lo, double hi) {
    return value < lo ? lo : (value > hi ? hi : value);
}

/* class_3532.method_33723 - inverse lerp, used by y_clamped_gradient */
static double mc_inverse_lerp(double value, double from, double to) {
    return (value - from) / (to - from);
}

static double grad_dot(int hash, double x, double y, double z) {
    __constant int *g = GRADIENTS[hash & 15];
    return (double)g[0] * x + (double)g[1] * y + (double)g[2] * z;
}

/* class_3756.method_16447 - ImprovedNoise sample with the y "smear" */
static double improved_noise(__global const uchar *perm,
                             double ox, double oy, double oz,
                             double x, double y, double z,
                             double y_scale, double y_max) {
    double cx = x + ox;
    double cy = y + oy;
    double cz = z + oz;

    int ix = mc_floor(cx);
    int iy = mc_floor(cy);
    int iz = mc_floor(cz);

    double fx = cx - (double)ix;
    double fy = cy - (double)iy;
    double fz = cz - (double)iz;

    double smear;
    if (y_scale != 0.0) {
        double bounded = (y_max >= 0.0 && y_max < fy) ? y_max : fy;
        smear = (double)mc_floor(bounded / y_scale + 1.0e-7) * y_scale;
    } else {
        smear = 0.0;
    }

    double dy = fy - smear;

    int a  = (int)perm[ix & 0xFF];
    int b  = (int)perm[(ix + 1) & 0xFF];
    int aa = (int)perm[(a + iy) & 0xFF];
    int ab = (int)perm[(a + iy + 1) & 0xFF];
    int ba = (int)perm[(b + iy) & 0xFF];
    int bb = (int)perm[(b + iy + 1) & 0xFF];

    double n000 = grad_dot((int)perm[(aa + iz) & 0xFF],     fx,       dy,       fz);
    double n100 = grad_dot((int)perm[(ba + iz) & 0xFF],     fx - 1.0, dy,       fz);
    double n010 = grad_dot((int)perm[(ab + iz) & 0xFF],     fx,       dy - 1.0, fz);
    double n110 = grad_dot((int)perm[(bb + iz) & 0xFF],     fx - 1.0, dy - 1.0, fz);
    double n001 = grad_dot((int)perm[(aa + iz + 1) & 0xFF], fx,       dy,       fz - 1.0);
    double n101 = grad_dot((int)perm[(ba + iz + 1) & 0xFF], fx - 1.0, dy,       fz - 1.0);
    double n011 = grad_dot((int)perm[(ab + iz + 1) & 0xFF], fx,       dy - 1.0, fz - 1.0);
    double n111 = grad_dot((int)perm[(bb + iz + 1) & 0xFF], fx - 1.0, dy - 1.0, fz - 1.0);

    double u = mc_fade(fx);
    double v = mc_fade(fy);
    double w = mc_fade(fz);

    return mc_lerp(w,
        mc_lerp(v, mc_lerp(u, n000, n100), mc_lerp(u, n010, n110)),
        mc_lerp(v, mc_lerp(u, n001, n101), mc_lerp(u, n011, n111)));
}

/*
 * class_3537.method_16453 - PerlinNoise octave accumulation.
 *
 * `octave_base` is where this stack's octaves begin in the flattened arrays;
 * `amplitudes` holds one entry per octave (0 marks an absent octave, matching
 * vanilla's null octave slots).
 */
static double perlin_stack(const NoiseData *data,
                           int octave_base, int octave_count,
                           __global const double *amplitudes,
                           double lowest_input_factor, double lowest_value_factor,
                           double x, double y, double z) {
    double total = 0.0;
    double input_factor = lowest_input_factor;
    double value_factor = lowest_value_factor;
    for (int i = 0; i < octave_count; ++i) {
        double amplitude = amplitudes[octave_base + i];
        if (amplitude != 0.0) {
            int octave = octave_base + i;
            double sample = improved_noise(data->perms + octave * 256,
                                           data->offsets[octave * 3 + 0],
                                           data->offsets[octave * 3 + 1],
                                           data->offsets[octave * 3 + 2],
                                           maintain_precision(x * input_factor),
                                           maintain_precision(y * input_factor),
                                           maintain_precision(z * input_factor),
                                           0.0, 0.0);
            total += amplitude * sample * value_factor;
        }
        input_factor *= 2.0;
        value_factor /= 2.0;
    }
    return total;
}

/* class_5216.method_27406 - NormalNoise: two Perlin stacks, second one stretched. */
static double normal_noise(const NoiseData *data,
                           __global const double *amplitudes,
                           int first_base, int first_count,
                           double first_input, double first_value,
                           int second_base, int second_count,
                           double second_input, double second_value,
                           double value_factor,
                           double x, double y, double z) {
    double stretched = 1.0181268882175227;
    double first = perlin_stack(data, first_base, first_count, amplitudes,
                                first_input, first_value, x, y, z);
    double second = perlin_stack(data, second_base, second_count, amplitudes,
                                 second_input, second_value,
                                 x * stretched, y * stretched, z * stretched);
    return (first + second) * value_factor;
}

/* class_5822 - BlendedNoise (old_blended_noise). */
static double blended_noise(const NoiseData *data,
                            __global const double *amplitudes,
                            int min_base, int max_base, int main_base,
                            double xz_scale, double y_scale,
                            double xz_factor, double y_factor, double smear,
                            double px, double py, double pz) {
    double scaled_xz = 684.412 * xz_scale;
    double scaled_y = 684.412 * y_scale;

    double d = px * scaled_xz;
    double e = py * scaled_y;
    double f = pz * scaled_xz;
    double g = d / xz_factor;
    double h = e / y_factor;
    double i = f / xz_factor;
    double j = scaled_y * smear;
    double k = j / y_factor;

    double main_sum = 0.0;
    double octave_scale = 1.0;
    for (int o = 0; o < 8; ++o) {
        int octave = main_base + o;
        if (amplitudes[octave] != 0.0) {
            main_sum += improved_noise(data->perms + octave * 256,
                                       data->offsets[octave * 3 + 0],
                                       data->offsets[octave * 3 + 1],
                                       data->offsets[octave * 3 + 2],
                                       maintain_precision(g * octave_scale),
                                       maintain_precision(h * octave_scale),
                                       maintain_precision(i * octave_scale),
                                       k * octave_scale,
                                       h * octave_scale) / octave_scale;
        }
        octave_scale /= 2.0;
    }

    double blend = (main_sum / 10.0 + 1.0) / 2.0;
    bool skip_min = blend >= 1.0;
    bool skip_max = blend <= 0.0;

    double min_sum = 0.0;
    double max_sum = 0.0;
    octave_scale = 1.0;
    for (int o = 0; o < 16; ++o) {
        double s = maintain_precision(d * octave_scale);
        double t = maintain_precision(e * octave_scale);
        double u = maintain_precision(f * octave_scale);
        double v = j * octave_scale;
        double y_bound = e * octave_scale;

        int min_octave = min_base + o;
        if (!skip_min && amplitudes[min_octave] != 0.0) {
            min_sum += improved_noise(data->perms + min_octave * 256,
                                      data->offsets[min_octave * 3 + 0],
                                      data->offsets[min_octave * 3 + 1],
                                      data->offsets[min_octave * 3 + 2],
                                      s, t, u, v, y_bound) / octave_scale;
        }
        int max_octave = max_base + o;
        if (!skip_max && amplitudes[max_octave] != 0.0) {
            max_sum += improved_noise(data->perms + max_octave * 256,
                                      data->offsets[max_octave * 3 + 0],
                                      data->offsets[max_octave * 3 + 1],
                                      data->offsets[max_octave * 3 + 2],
                                      s, t, u, v, y_bound) / octave_scale;
        }
        octave_scale /= 2.0;
    }

    return mc_clamped_lerp(min_sum / 512.0, max_sum / 512.0, blend) / 128.0;
}

/*
 * Spline evaluation (CubicSpline).
 *
 * Minecraft evaluates splines in SINGLE precision, unlike the double-precision
 * density arithmetic around them, so everything here is float on purpose.
 *
 * OpenCL C has no recursion, so instead of walking the tree the whole node table
 * is evaluated bottom-up in one pass. SplineTable numbers nodes so every child
 * has a lower index than its parent, which makes a single forward sweep enough.
 * Evaluating every node rather than only the two adjacent to the interval costs
 * a little extra arithmetic but cannot change the result: the nodes are pure
 * functions of coordinates already computed.
 */
typedef struct {
    __global const int *kinds;
    __global const float *constants;
    __global const int *coord_slots;
    __global const int *point_starts;
    __global const int *point_counts;
    __global const float *locations;
    __global const float *derivatives;
    __global const int *children;
} SplineData;

/* class_3532.method_16439 - float lerp */
static float mc_lerp_f(float t, float a, float b) {
    return a + t * (b - a);
}

/*
 * class_6492$class_6738.method_41297 - the linear extension used outside the
 * spline's defined range.
 */
static float spline_extend(float coordinate, float location, float value, float derivative) {
    if (derivative == 0.0f) {
        return value;
    }
    return value + derivative * (coordinate - location);
}

GENERATED_SPLINE_EVAL

/*
 * The transpiled tree. `x`, `y`, `z` are block coordinates.
 */
GENERATED_BODY

__kernel void density_fill(
    __global const int *positions,
    __global double *out,
    __global const uchar *perms,
    __global const double *offsets,
    __global const double *amplitudes,
    __global const int *spline_kinds,
    __global const float *spline_constants,
    __global const int *spline_coord_slots,
    __global const int *spline_point_starts,
    __global const int *spline_point_counts,
    __global const float *spline_locations,
    __global const float *spline_derivatives,
    __global const int *spline_children,
    const int num_points
) {
    int gid = get_global_id(0);
    if (gid >= num_points) return;

    NoiseData noise;
    noise.perms = perms;
    noise.offsets = offsets;

    SplineData spline;
    spline.kinds = spline_kinds;
    spline.constants = spline_constants;
    spline.coord_slots = spline_coord_slots;
    spline.point_starts = spline_point_starts;
    spline.point_counts = spline_point_counts;
    spline.locations = spline_locations;
    spline.derivatives = spline_derivatives;
    spline.children = spline_children;

    int x = positions[gid * 3 + 0];
    int y = positions[gid * 3 + 1];
    int z = positions[gid * 3 + 2];

    out[gid] = density_eval(&noise, &spline, amplitudes, x, y, z);
}
