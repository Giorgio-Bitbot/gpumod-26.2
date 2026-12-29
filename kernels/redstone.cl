/*
 * GPU-accelerated redstone signal propagation.
 * Iterative approach: each work-item handles one redstone component.
 * Run until convergence (max 15 iterations).
 */

// Component types
#define TYPE_WIRE       0
#define TYPE_REPEATER   1
#define TYPE_COMPARATOR 2
#define TYPE_TORCH      3
#define TYPE_BLOCK      4  // solid block that can carry weak power

/**
 * Propagate redstone signals one iteration.
 *
 * Input:
 *   power[numComponents]: current power level (0-15)
 *   types[numComponents]: component type
 *   neighbors[numComponents * 6]: indices of neighboring components (-1 = none)
 *   sources[numComponents]: whether this is a power source (lever, button, etc.)
 *   sourcePower[numComponents]: power from external sources
 *
 * Output:
 *   nextPower[numComponents]: updated power levels
 *   changed[1]: atomic flag
 */
__kernel void redstone_propagate(
    __global const int* power,
    __global int* nextPower,
    __global const uchar* types,
    __global const int* neighbors,
    __global const uchar* sources,
    __global const int* sourcePower,
    const int numComponents,
    __global volatile int* changed
) {
    int idx = get_global_id(0);
    if (idx >= numComponents) return;

    int type = (int)types[idx];
    int isSource = (int)sources[idx];
    int currentPower = power[idx];

    int newPower = 0;

    if (isSource) {
        // Power sources maintain their set power level
        newPower = sourcePower[idx];
    } else {
        switch (type) {
            case TYPE_WIRE: {
                // Wire: max(neighbor power) - 1, min 0
                int maxInput = 0;
                for (int n = 0; n < 6; n++) {
                    int neighborIdx = neighbors[idx * 6 + n];
                    if (neighborIdx >= 0 && neighborIdx < numComponents) {
                        int neighborType = (int)types[neighborIdx];
                        int neighborPower = power[neighborIdx];

                        if (neighborType == TYPE_WIRE) {
                            maxInput = max(maxInput, neighborPower - 1);
                        } else if (neighborType == TYPE_REPEATER || neighborType == TYPE_TORCH) {
                            maxInput = max(maxInput, neighborPower);
                        } else if (neighborType == TYPE_BLOCK) {
                            maxInput = max(maxInput, neighborPower);
                        }
                    }
                }
                newPower = max(0, maxInput);
                break;
            }

            case TYPE_REPEATER: {
                // Repeater: only accepts input from the rear direction.
                // The Java side must place the rear neighbor at index 0.
                int hasInput = 0;
                int neighborIdx = neighbors[idx * 6 + 0];
                if (neighborIdx >= 0 && neighborIdx < numComponents) {
                    if (power[neighborIdx] > 0) {
                        hasInput = 1;
                    }
                }
                newPower = hasInput ? 15 : 0;
                break;
            }

            case TYPE_COMPARATOR: {
                // Comparator: rear input vs side inputs
                // Simplified: take max of all inputs (full behavior handled on CPU)
                int maxInput = 0;
                for (int n = 0; n < 6; n++) {
                    int neighborIdx = neighbors[idx * 6 + n];
                    if (neighborIdx >= 0 && neighborIdx < numComponents) {
                        maxInput = max(maxInput, power[neighborIdx]);
                    }
                }
                newPower = maxInput;
                break;
            }

            case TYPE_TORCH: {
                // Torch: output 15 unless the block it's attached to is powered
                int attachedPowered = 0;
                // First neighbor is the attached block
                int attachedIdx = neighbors[idx * 6 + 0];
                if (attachedIdx >= 0 && attachedIdx < numComponents) {
                    if (power[attachedIdx] > 0) {
                        attachedPowered = 1;
                    }
                }
                newPower = attachedPowered ? 0 : 15;
                break;
            }

            case TYPE_BLOCK: {
                // Solid block: carries weak power from adjacent strong sources
                int maxInput = 0;
                for (int n = 0; n < 6; n++) {
                    int neighborIdx = neighbors[idx * 6 + n];
                    if (neighborIdx >= 0 && neighborIdx < numComponents) {
                        int nt = (int)types[neighborIdx];
                        if (nt == TYPE_REPEATER || nt == TYPE_TORCH || nt == TYPE_WIRE) {
                            maxInput = max(maxInput, power[neighborIdx]);
                        }
                    }
                }
                newPower = maxInput;
                break;
            }
        }
    }

    newPower = clamp(newPower, 0, 15);
    nextPower[idx] = newPower;

    if (newPower != currentPower) {
        atomic_or(changed, 1);
    }
}
