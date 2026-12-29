/*
 * GPU-accelerated structure/feature placement computation.
 * Pre-computes where features (trees, ores, flowers, etc.) should be placed
 * using noise and seed-based RNG on the GPU.
 */

#define MAX_PLACEMENTS_PER_CHUNK 256

// Feature types
#define FEATURE_TREE_OAK      0
#define FEATURE_TREE_BIRCH     1
#define FEATURE_TREE_SPRUCE    2
#define FEATURE_ORE_IRON       3
#define FEATURE_ORE_COAL       4
#define FEATURE_ORE_GOLD       5
#define FEATURE_ORE_DIAMOND    6
#define FEATURE_ORE_COPPER     7
#define FEATURE_FLOWERS        8
#define FEATURE_TALL_GRASS     9
#define FEATURE_LAKE           10
#define FEATURE_DUNGEON        11

/**
 * LCG-based RNG seeded from chunk coordinates and world seed.
 */
uint chunk_rng(long worldSeed, int chunkX, int chunkZ, int salt) {
    // Additive mixing to avoid collapse when chunkX=0 or chunkZ=0
    long seed = worldSeed * 6364136223846793005L + (long)chunkX * 1442695040888963407L;
    seed = seed * 6364136223846793005L + (long)chunkZ * 1442695040888963407L;
    seed = seed + (long)salt;
    return (uint)(seed >> 16);
}

uint next_rng(uint state) {
    // Xorshift for better low-bit quality than LCG
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return state;
}

/**
 * Compute feature placement positions for chunks.
 * One work-item per (chunk, featureType) pair.
 *
 * Input:
 *   chunkCoords[numChunks * 2]: chunkX, chunkZ pairs
 *   worldSeed: packed as two ints
 *   heightmap[numChunks * 256]: surface heights per column
 *
 * Output:
 *   placements[numChunks * numFeatureTypes * MAX_PLACEMENTS_PER_CHUNK * 3]: x,y,z positions
 *   placementCounts[numChunks * numFeatureTypes]: count per (chunk, feature)
 */
/*
 * Output is a SINGLE buffer laid out exactly as the Java side reads it:
 *   [0 .. numChunks*numFeatureTypes*MAX_PLACEMENTS_PER_CHUNK*3)  packed x,y,z placements
 *   [that .. + numChunks*numFeatureTypes)                        per-(chunk,feature) counts
 * Keeping it in one allocation is what lets the arg list match the host.
 */
__kernel void compute_feature_positions(
    __global const int* chunkCoords,
    __global const int* heightmap,
    __global int* output,
    const int seedLow,
    const int seedHigh,
    const int numChunks,
    const int numFeatureTypes,
    const int seaLevel
) {
    __global int* placements = output;
    __global int* placementCounts =
        output + (numChunks * numFeatureTypes * MAX_PLACEMENTS_PER_CHUNK * 3);
    int globalIdx = get_global_id(0);
    int chunkIdx = globalIdx / numFeatureTypes;
    int featureType = globalIdx % numFeatureTypes;

    if (chunkIdx >= numChunks) return;

    int chunkX = chunkCoords[chunkIdx * 2 + 0];
    int chunkZ = chunkCoords[chunkIdx * 2 + 1];
    long worldSeed = ((long)seedHigh << 32) | ((long)seedLow & 0xFFFFFFFFL);

    uint rng = chunk_rng(worldSeed, chunkX, chunkZ, featureType * 10000);

    int outBase = (chunkIdx * numFeatureTypes + featureType) * MAX_PLACEMENTS_PER_CHUNK * 3;
    int count = 0;

    // Determine number of attempts and conditions based on feature type
    int attempts;
    int minY = 0;
    int maxY = 256;

    switch (featureType) {
        case FEATURE_TREE_OAK:
        case FEATURE_TREE_BIRCH:
        case FEATURE_TREE_SPRUCE:
            attempts = 3;
            break;
        case FEATURE_ORE_COAL:
            attempts = 20;
            minY = 0; maxY = 128;
            break;
        case FEATURE_ORE_IRON:
            attempts = 20;
            minY = -64; maxY = 72;
            break;
        case FEATURE_ORE_GOLD:
            attempts = 2;
            minY = -64; maxY = 32;
            break;
        case FEATURE_ORE_DIAMOND:
            attempts = 1;
            minY = -64; maxY = 16;
            break;
        case FEATURE_ORE_COPPER:
            attempts = 16;
            minY = -16; maxY = 112;
            break;
        case FEATURE_FLOWERS:
        case FEATURE_TALL_GRASS:
            attempts = 8;
            break;
        case FEATURE_LAKE:
            attempts = 1;
            break;
        case FEATURE_DUNGEON:
            attempts = 1;
            break;
        default:
            attempts = 0;
            break;
    }

    for (int a = 0; a < attempts && count < MAX_PLACEMENTS_PER_CHUNK; a++) {
        rng = next_rng(rng);
        int localX = (int)(rng % 16);
        rng = next_rng(rng);
        int localZ = (int)(rng % 16);
        rng = next_rng(rng);

        int hmIdx = chunkIdx * 256 + localZ * 16 + localX;
        int surfaceY = heightmap[hmIdx];

        int placeX = chunkX * 16 + localX;
        int placeZ = chunkZ * 16 + localZ;
        int placeY;

        switch (featureType) {
            case FEATURE_TREE_OAK:
            case FEATURE_TREE_BIRCH:
            case FEATURE_TREE_SPRUCE:
                // Trees go on the surface
                placeY = surfaceY + 1;
                if (placeY <= seaLevel) continue; // No underwater trees
                break;

            case FEATURE_ORE_COAL:
            case FEATURE_ORE_IRON:
            case FEATURE_ORE_GOLD:
            case FEATURE_ORE_DIAMOND:
            case FEATURE_ORE_COPPER:
                // Ores at random Y within their range
                placeY = minY + (int)(rng % (uint)(maxY - minY));
                break;

            case FEATURE_FLOWERS:
            case FEATURE_TALL_GRASS:
                placeY = surfaceY + 1;
                if (placeY <= seaLevel) continue;
                break;

            case FEATURE_LAKE:
                rng = next_rng(rng);
                placeY = (int)(rng % 128);
                break;

            case FEATURE_DUNGEON:
                rng = next_rng(rng);
                placeY = (int)(rng % 64);
                break;

            default:
                placeY = surfaceY;
                break;
        }

        placements[outBase + count * 3 + 0] = placeX;
        placements[outBase + count * 3 + 1] = placeY;
        placements[outBase + count * 3 + 2] = placeZ;
        count++;
    }

    placementCounts[chunkIdx * numFeatureTypes + featureType] = count;
}
