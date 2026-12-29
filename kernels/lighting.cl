/*
 * GPU-accelerated light propagation engine.
 * Replaces Minecraft's CPU BFS flood-fill with parallel iterative propagation.
 * Converges in at most 15 iterations (max light level).
 */

/**
 * Initialize sky light for a chunk region.
 * Sets sky light to 15 for all blocks above the highest opaque block in each column.
 *
 * Input: opacity[sizeX * sizeY * sizeZ] - block opacity values (0-15)
 * Output: skyLight[sizeX * sizeY * sizeZ] - sky light values (0-15)
 */
__kernel void init_sky_light(
    __global const uchar* opacity,
    __global uchar* skyLight,
    const int sizeX,
    const int sizeY,
    const int sizeZ
) {
    int x = get_global_id(0);
    int z = get_global_id(1);

    if (x >= sizeX || z >= sizeZ) return;

    // Scan from top down, sky light = 15 until we hit an opaque block
    int currentLight = 15;
    for (int y = sizeY - 1; y >= 0; y--) {
        int idx = (y * sizeZ + z) * sizeX + x;
        uchar op = opacity[idx];

        if (op > 0) {
            currentLight = max(0, currentLight - (int)op);
        }

        skyLight[idx] = (uchar)currentLight;

        if (currentLight == 0) {
            // Fill remaining with 0
            for (int yy = y - 1; yy >= 0; yy--) {
                int idx2 = (yy * sizeZ + z) * sizeX + x;
                skyLight[idx2] = 0;
            }
            break;
        }
    }
}

/**
 * Propagate block light one iteration. Each work-item processes one block.
 * Run iteratively until 'changed' flag is zero.
 *
 * Double-buffer approach: read from 'current', write to 'next'.
 *
 * Input:
 *   current[sizeX * sizeY * sizeZ] - current light levels
 *   emitters[sizeX * sizeY * sizeZ] - light emission values (0-15)
 *   opacity[sizeX * sizeY * sizeZ] - block opacity
 * Output:
 *   next[sizeX * sizeY * sizeZ] - updated light levels
 *   changed[1] - atomic flag, set to 1 if any value changed
 */
__kernel void propagate_block_light(
    __global const uchar* current,
    __global uchar* next,
    __global const uchar* emitters,
    __global const uchar* opacity,
    const int sizeX,
    const int sizeY,
    const int sizeZ,
    __global volatile int* changed
) {
    int x = get_global_id(0);
    int y = get_global_id(1);
    int z = get_global_id(2);

    if (x >= sizeX || y >= sizeY || z >= sizeZ) return;

    int idx = (y * sizeZ + z) * sizeX + x;
    int ownEmission = (int)emitters[idx];
    int ownOpacity = (int)opacity[idx];

    // Find max light from 6 neighbors
    int maxNeighbor = 0;

    if (x > 0)          maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + z) * sizeX + (x - 1)]);
    if (x < sizeX - 1)  maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + z) * sizeX + (x + 1)]);
    if (y > 0)          maxNeighbor = max(maxNeighbor, (int)current[((y - 1) * sizeZ + z) * sizeX + x]);
    if (y < sizeY - 1)  maxNeighbor = max(maxNeighbor, (int)current[((y + 1) * sizeZ + z) * sizeX + x]);
    if (z > 0)          maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + (z - 1)) * sizeX + x]);
    if (z < sizeZ - 1)  maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + (z + 1)) * sizeX + x]);

    // Propagated light = max neighbor - 1, reduced by opacity
    int propagated = max(0, maxNeighbor - 1 - ownOpacity);
    int newLight = max(ownEmission, propagated);
    newLight = clamp(newLight, 0, 15);

    next[idx] = (uchar)newLight;

    if (newLight != (int)current[idx]) {
        atomic_or(changed, 1);
    }
}

/**
 * Propagate sky light horizontally (after init_sky_light sets vertical propagation).
 * Same double-buffer approach as block light.
 */
__kernel void propagate_sky_light(
    __global const uchar* current,
    __global uchar* next,
    __global const uchar* opacity,
    const int sizeX,
    const int sizeY,
    const int sizeZ,
    __global volatile int* changed
) {
    int x = get_global_id(0);
    int y = get_global_id(1);
    int z = get_global_id(2);

    if (x >= sizeX || y >= sizeY || z >= sizeZ) return;

    int idx = (y * sizeZ + z) * sizeX + x;
    int ownOpacity = (int)opacity[idx];
    int currentVal = (int)current[idx];

    // Find max light from 6 neighbors, with special handling for downward propagation
    // Sky light propagating downward through air (opacity=0) should NOT decrease.
    int maxNeighbor = 0;

    // Horizontal neighbors: standard -1 reduction
    if (x > 0)          maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + z) * sizeX + (x - 1)] - 1);
    if (x < sizeX - 1)  maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + z) * sizeX + (x + 1)] - 1);
    if (z > 0)          maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + (z - 1)) * sizeX + x] - 1);
    if (z < sizeZ - 1)  maxNeighbor = max(maxNeighbor, (int)current[(y * sizeZ + (z + 1)) * sizeX + x] - 1);

    // Downward neighbor (y-1): standard -1 reduction
    if (y > 0)          maxNeighbor = max(maxNeighbor, (int)current[((y - 1) * sizeZ + z) * sizeX + x] - 1);

    // Upward neighbor (y+1): if this block has opacity 0 (air), sky light comes down without loss
    if (y < sizeY - 1) {
        int aboveLight = (int)current[((y + 1) * sizeZ + z) * sizeX + x];
        if (ownOpacity == 0) {
            // Sky light passes straight down through air without decreasing
            maxNeighbor = max(maxNeighbor, aboveLight);
        } else {
            maxNeighbor = max(maxNeighbor, aboveLight - 1);
        }
    }

    int propagated = max(0, maxNeighbor - ownOpacity);
    int newLight = max(currentVal, propagated);
    newLight = clamp(newLight, 0, 15);

    next[idx] = (uchar)newLight;

    if (newLight != currentVal) {
        atomic_or(changed, 1);
    }
}
