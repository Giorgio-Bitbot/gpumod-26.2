/*
 * GPU-accelerated random tick processing.
 * Handles crop growth, fire spread, ice melting, etc.
 * Each work-item processes one random tick position.
 */

// Block type IDs (simplified subset for GPU processing)
#define BLOCK_AIR           0
#define BLOCK_WHEAT         1
#define BLOCK_CARROTS       2
#define BLOCK_POTATOES      3
#define BLOCK_BEETROOT      4
#define BLOCK_NETHER_WART   5
#define BLOCK_FIRE          6
#define BLOCK_ICE           7
#define BLOCK_SNOW_LAYER    8
#define BLOCK_FARMLAND      9
#define BLOCK_SAPLING       10
#define BLOCK_SUGAR_CANE    11
#define BLOCK_CACTUS        12
#define BLOCK_VINE          13
#define BLOCK_GRASS_BLOCK   14
#define BLOCK_MYCELIUM      15
#define BLOCK_LEAVES        16

// Tick result codes
#define RESULT_NO_CHANGE    -1
#define RESULT_GROW         1  // increment growth stage
#define RESULT_REMOVE       2  // remove block (set to air)
#define RESULT_SPREAD       3  // spread to adjacent position
#define RESULT_DECAY        4  // leaf decay

/**
 * Xorshift RNG for GPU - fast and deterministic per seed.
 */
uint xorshift(uint state) {
    if (state == 0) state = 0x12345678u;
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return state;
}

/**
 * Classify pre-selected random-tick candidates.
 *
 * The host picks the candidate positions (as vanilla does) and uploads only
 * those, instead of streaming whole 4096-block sections to the GPU. That keeps
 * the transfer proportional to randomTickSpeed * sections rather than to the
 * total loaded block count.
 *
 * Input  (all indexed by candidate, length numTicks):
 *   blockTypes[]   block type ID
 *   metadata[]     growth stage / age
 *   lightLevels[]  light level at the candidate
 *   positions[]    numTicks * 3 world x,y,z
 *   seeds[]        per-candidate RNG seed
 * Output:
 *   tickResults[numTicks * 4]: resultCode, blockX, blockY, blockZ
 */
__kernel void process_random_ticks(
    __global const ushort* blockTypes,
    __global const uchar* blockMetadata,
    __global const uchar* lightLevels,
    __global const int* positions,
    __global const uint* seeds,
    __global int* tickResults,
    const int numTicks
) {
    int tickIdx = get_global_id(0);
    if (tickIdx >= numTicks) return;

    int worldX = positions[tickIdx * 3 + 0];
    int worldY = positions[tickIdx * 3 + 1];
    int worldZ = positions[tickIdx * 3 + 2];

    ushort blockType = blockTypes[tickIdx];
    uchar metadata = blockMetadata[tickIdx];
    uchar light = lightLevels[tickIdx];

    int result = RESULT_NO_CHANGE;

    uint rng = xorshift(seeds[tickIdx]);

    switch ((int)blockType) {
        case BLOCK_WHEAT:
        case BLOCK_CARROTS:
        case BLOCK_POTATOES: {
            // Crop growth: needs light >= 9, random chance, max stage 7
            if (light >= 9 && metadata < 7) {
                // ~1/3 chance to grow per random tick (simplified)
                if ((rng % 3) == 0) {
                    result = RESULT_GROW;
                }
            }
            break;
        }

        case BLOCK_BEETROOT: {
            // Beetroot: max growth stage is 3, not 7
            if (light >= 9 && metadata < 3) {
                if ((rng % 3) == 0) {
                    result = RESULT_GROW;
                }
            }
            break;
        }

        case BLOCK_NETHER_WART: {
            if (metadata < 3) {
                if ((rng % 10) == 0) {
                    result = RESULT_GROW;
                }
            }
            break;
        }

        case BLOCK_FIRE: {
            // Fire: chance to spread or extinguish
            if ((rng % 3) == 0) {
                result = RESULT_REMOVE; // extinguish
            } else if ((rng % 5) == 0) {
                result = RESULT_SPREAD; // spread
            }
            break;
        }

        case BLOCK_ICE: {
            // Ice melts if light > 11
            if (light > 11) {
                result = RESULT_REMOVE;
            }
            break;
        }

        case BLOCK_SNOW_LAYER: {
            // Snow melts if light > 11
            if (light > 11) {
                result = RESULT_REMOVE;
            }
            break;
        }

        case BLOCK_FARMLAND: {
            // Farmland dries out (simplified)
            if (metadata > 0 && (rng % 5) == 0) {
                result = RESULT_DECAY;
            }
            break;
        }

        case BLOCK_SAPLING: {
            // Sapling growth stage
            if (light >= 9) {
                if (metadata < 1) {
                    result = RESULT_GROW;
                } else if ((rng % 7) == 0) {
                    result = RESULT_SPREAD; // signal tree generation to CPU
                }
            }
            break;
        }

        case BLOCK_SUGAR_CANE:
        case BLOCK_CACTUS: {
            // Growth requires random chance, not unconditional
            if (metadata < 15 && (rng % 15) == 0) {
                result = RESULT_GROW;
            }
            break;
        }

        case BLOCK_GRASS_BLOCK:
        case BLOCK_MYCELIUM: {
            // Spread to adjacent dirt blocks
            if (light >= 4 && (rng % 4) == 0) {
                result = RESULT_SPREAD;
            }
            break;
        }

        case BLOCK_LEAVES: {
            // Leaf decay check (simplified)
            if ((rng % 20) == 0 && metadata == 0) {
                result = RESULT_DECAY;
            }
            break;
        }
    }

    tickResults[tickIdx * 4 + 0] = result;
    tickResults[tickIdx * 4 + 1] = worldX;
    tickResults[tickIdx * 4 + 2] = worldY;
    tickResults[tickIdx * 4 + 3] = worldZ;
}
