/*
 * GPU-accelerated explosion ray casting.
 * Minecraft explosions cast 1352 rays from center. Each ray is independent.
 * Perfect workload for GPU parallelism.
 */

#define NUM_RAYS 1352
#define RAY_STEP 0.3f

/**
 * Pre-compute ray directions on the unit sphere.
 * This is called once on initialization; the directions are reused.
 */
__kernel void init_ray_directions(__global float* rayDirs) {
    // Minecraft uses a 16x16x16 grid on the unit cube faces
    // But we simplify to uniformly distributed rays
    int idx = get_global_id(0);
    if (idx >= NUM_RAYS) return;

    // Fibonacci sphere for uniform distribution
    float golden = (1.0f + sqrt(5.0f)) / 2.0f;
    float theta = 2.0f * M_PI_F * (float)idx / golden;
    float phi = acos(1.0f - 2.0f * ((float)idx + 0.5f) / (float)NUM_RAYS);

    rayDirs[idx * 3 + 0] = sin(phi) * cos(theta);
    rayDirs[idx * 3 + 1] = sin(phi) * sin(theta);
    rayDirs[idx * 3 + 2] = cos(phi);
}

/**
 * Cast explosion rays. One work-item per ray per explosion.
 *
 * Input:
 *   blastResistance[gridX * gridY * gridZ] - blast resistance per block (0-255 mapped to 0.0-1200.0)
 *   explosionParams[numExplosions * 5]: centerX, centerY, centerZ, power, maxRadius (floats)
 *
 * Output:
 *   affectedBlocks[numExplosions * NUM_RAYS * maxSteps * 3] - block positions hit by each ray
 *   affectedCounts[numExplosions * NUM_RAYS] - number of blocks affected per ray
 */
__kernel void explosion_raytrace(
    __global const float* rayDirs,
    __global const uchar* blastResistance,
    __global const float* explosionParams,
    __global int* affectedBlocks,
    __global int* affectedCounts,
    const int gridSizeX,
    const int gridSizeY,
    const int gridSizeZ,
    const int gridOffsetX,
    const int gridOffsetY,
    const int gridOffsetZ,
    const int numExplosions,
    const int maxStepsPerRay
) {
    int globalId = get_global_id(0);
    int explosionIdx = globalId / NUM_RAYS;
    int rayIdx = globalId % NUM_RAYS;

    if (explosionIdx >= numExplosions) return;

    // Read explosion parameters
    float centerX = explosionParams[explosionIdx * 5 + 0];
    float centerY = explosionParams[explosionIdx * 5 + 1];
    float centerZ = explosionParams[explosionIdx * 5 + 2];
    float power   = explosionParams[explosionIdx * 5 + 3];

    // Ray direction
    float dirX = rayDirs[rayIdx * 3 + 0];
    float dirY = rayDirs[rayIdx * 3 + 1];
    float dirZ = rayDirs[rayIdx * 3 + 2];

    // Trace ray
    float posX = centerX;
    float posY = centerY;
    float posZ = centerZ;
    float strength = 0.7f + ((float)((rayIdx * 7 + explosionIdx * 13) % 100)) / 100.0f * 0.6f;
    strength *= power;

    int outBase = (explosionIdx * NUM_RAYS + rayIdx) * maxStepsPerRay * 3;
    int count = 0;

    for (int step = 0; step < maxStepsPerRay && strength > 0.0f; step++) {
        int bx = (int)floor(posX);
        int by = (int)floor(posY);
        int bz = (int)floor(posZ);

        // Convert to grid coordinates
        int gx = bx - gridOffsetX;
        int gy = by - gridOffsetY;
        int gz = bz - gridOffsetZ;

        if (gx >= 0 && gx < gridSizeX && gy >= 0 && gy < gridSizeY && gz >= 0 && gz < gridSizeZ) {
            int gridIdx = (gy * gridSizeZ + gz) * gridSizeX + gx;
            float resistance = (float)blastResistance[gridIdx] * 4.7f; // Scale to MC values

            strength -= (resistance + 0.3f) * RAY_STEP;

            if (strength > 0.0f && count < maxStepsPerRay) {
                affectedBlocks[outBase + count * 3 + 0] = bx;
                affectedBlocks[outBase + count * 3 + 1] = by;
                affectedBlocks[outBase + count * 3 + 2] = bz;
                count++;
            }
        } else {
            break; // Outside grid
        }

        posX += dirX * RAY_STEP;
        posY += dirY * RAY_STEP;
        posZ += dirZ * RAY_STEP;
    }

    affectedCounts[explosionIdx * NUM_RAYS + rayIdx] = count;
}
