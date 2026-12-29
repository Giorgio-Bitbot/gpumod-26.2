/*
 * GPU-accelerated batch pathfinding using A* algorithm.
 * Each work-item runs one complete pathfinding query for one entity.
 * Optimized for processing hundreds of mob pathfinding requests simultaneously.
 */

#define MAX_OPEN_SET 128
#define MAX_PATH_LENGTH 64
#define VISITED_BITMAP_SIZE 512

typedef struct {
    int x, y, z;
    float g, f;
    int parentIdx;
    int valid;
} PathNode;

// Manhattan distance heuristic
float heuristic(int x1, int y1, int z1, int x2, int y2, int z2) {
    return (float)(abs(x1 - x2) + abs(y1 - y2) + abs(z1 - z2));
}

// Check if a position is walkable in the nav grid
int is_walkable(__global const uchar* navGrid,
                int x, int y, int z,
                int gridSizeX, int gridSizeY, int gridSizeZ,
                int gridOffsetX, int gridOffsetY, int gridOffsetZ) {
    int lx = x - gridOffsetX;
    int ly = y - gridOffsetY;
    int lz = z - gridOffsetZ;

    if (lx < 0 || lx >= gridSizeX || ly < 0 || ly >= gridSizeY || lz < 0 || lz >= gridSizeZ)
        return 0;

    int idx = (ly * gridSizeZ + lz) * gridSizeX + lx;
    return (navGrid[idx] & 1) != 0;
}

// Check if entity can stand at position (2 blocks tall, solid ground below)
int can_stand(__global const uchar* navGrid,
              int x, int y, int z,
              int gridSizeX, int gridSizeY, int gridSizeZ,
              int gridOffsetX, int gridOffsetY, int gridOffsetZ) {
    // Need walkable at (x,y,z) and (x,y+1,z), and solid at (x,y-1,z)
    return is_walkable(navGrid, x, y, z, gridSizeX, gridSizeY, gridSizeZ, gridOffsetX, gridOffsetY, gridOffsetZ)
        && is_walkable(navGrid, x, y + 1, z, gridSizeX, gridSizeY, gridSizeZ, gridOffsetX, gridOffsetY, gridOffsetZ)
        && !is_walkable(navGrid, x, y - 1, z, gridSizeX, gridSizeY, gridSizeZ, gridOffsetX, gridOffsetY, gridOffsetZ);
}

// Hash a position for visited bitmap
uint pos_hash(int x, int y, int z) {
    uint h = (uint)((x * 73856093) ^ (y * 19349663) ^ (z * 83492791));
    return h % (VISITED_BITMAP_SIZE * 32u);
}

/**
 * Batch pathfinding kernel. One work-item per pathfinding request.
 *
 * Input:
 *   requests: [numRequests * 8 ints] - startX,startY,startZ, goalX,goalY,goalZ, entityType, stepHeight
 *   navGrid: 3D navigability grid (1 = passable, 0 = solid)
 *
 * Output:
 *   results: [numRequests * (2 + MAX_PATH_LENGTH*3) ints]
 *     [0] = success (1/0)
 *     [1] = pathLength
 *     [2..] = waypoint x,y,z triples
 */
__kernel void batch_pathfind(
    __global const int* requests,
    __global int* results,
    __global const uchar* navGrid,
    const int gridSizeX,
    const int gridSizeY,
    const int gridSizeZ,
    const int gridOffsetX,
    const int gridOffsetY,
    const int gridOffsetZ,
    const int numRequests,
    const int maxIterations
) {
    int entityIdx = get_global_id(0);
    if (entityIdx >= numRequests) return;

    // Read request
    int reqOffset = entityIdx * 8;
    int startX = requests[reqOffset + 0];
    int startY = requests[reqOffset + 1];
    int startZ = requests[reqOffset + 2];
    int goalX  = requests[reqOffset + 3];
    int goalY  = requests[reqOffset + 4];
    int goalZ  = requests[reqOffset + 5];

    int resultSize = 2 + MAX_PATH_LENGTH * 3;
    int resOffset = entityIdx * resultSize;

    // Open set stored in private memory
    PathNode openSet[MAX_OPEN_SET];
    int openCount = 0;

    // Visited bitmap (closed set) to prevent revisiting nodes
    uint visited[VISITED_BITMAP_SIZE];
    for (int i = 0; i < VISITED_BITMAP_SIZE; i++) {
        visited[i] = 0;
    }

    // Initialize with start node
    openSet[0].x = startX;
    openSet[0].y = startY;
    openSet[0].z = startZ;
    openSet[0].g = 0.0f;
    openSet[0].f = heuristic(startX, startY, startZ, goalX, goalY, goalZ);
    openSet[0].parentIdx = -1;
    openSet[0].valid = 1;
    openCount = 1;

    // Mark start as visited
    uint startHash = pos_hash(startX, startY, startZ);
    visited[startHash / 32u] |= (1u << (startHash % 32u));

    int foundPath = 0;
    int endNodeIdx = -1;

    // 6-directional neighbors + 4 step-up directions
    int dx[10] = {1, -1, 0, 0, 0, 0, 1, -1, 0, 0};
    int dy[10] = {0, 0, 1, -1, 0, 0, 1, 1, 1, 1};
    int dz[10] = {0, 0, 0, 0, 1, -1, 0, 0, 1, -1};

    for (int iter = 0; iter < maxIterations && !foundPath; iter++) {
        // Find node with lowest f in open set
        int bestIdx = -1;
        float bestF = 1e20f;
        for (int i = 0; i < openCount; i++) {
            if (openSet[i].valid && openSet[i].f < bestF) {
                bestF = openSet[i].f;
                bestIdx = i;
            }
        }

        if (bestIdx < 0) break; // No path found

        PathNode current = openSet[bestIdx];
        openSet[bestIdx].valid = 0; // Move to closed set

        // Check if we reached the goal
        if (current.x == goalX && current.y == goalY && current.z == goalZ) {
            foundPath = 1;
            endNodeIdx = bestIdx;
            // Restore for backtracking
            openSet[bestIdx] = current;
            openSet[bestIdx].valid = 0;
            break;
        }

        // Expand neighbors (all 10 directions including step-up)
        for (int n = 0; n < 10; n++) {
            int nx = current.x + dx[n];
            int ny = current.y + dy[n];
            int nz = current.z + dz[n];

            // Check visited bitmap first
            uint nh = pos_hash(nx, ny, nz);
            if (visited[nh / 32u] & (1u << (nh % 32u)))
                continue;

            // Every reachable node must be a position the entity could stand in.
            // Step-up moves previously only required the target to be walkable,
            // which admitted mid-air nodes: each expansion then added four
            // floating neighbours and filled MAX_OPEN_SET before the goal was
            // ever reached, so open terrain reported "no path".
            if (!can_stand(navGrid, nx, ny, nz,
                           gridSizeX, gridSizeY, gridSizeZ,
                           gridOffsetX, gridOffsetY, gridOffsetZ))
                continue;

            float newG = current.g + 1.0f;
            if (ny != current.y) newG += 0.5f; // Vertical movement costs more

            // Check if already in open set with better g
            int existing = -1;
            for (int i = 0; i < openCount; i++) {
                if (openSet[i].valid && openSet[i].x == nx && openSet[i].y == ny && openSet[i].z == nz) {
                    existing = i;
                    break;
                }
            }

            if (existing >= 0) {
                if (newG < openSet[existing].g) {
                    openSet[existing].g = newG;
                    openSet[existing].f = newG + heuristic(nx, ny, nz, goalX, goalY, goalZ);
                    openSet[existing].parentIdx = bestIdx;
                }
            } else if (openCount < MAX_OPEN_SET) {
                // Mark as visited
                visited[nh / 32u] |= (1u << (nh % 32u));

                openSet[openCount].x = nx;
                openSet[openCount].y = ny;
                openSet[openCount].z = nz;
                openSet[openCount].g = newG;
                openSet[openCount].f = newG + heuristic(nx, ny, nz, goalX, goalY, goalZ);
                openSet[openCount].parentIdx = bestIdx;
                openSet[openCount].valid = 1;
                openCount++;
            }
        }
    }

    // Write results
    if (foundPath) {
        // Count chain length first so we can emit start->goal without a scratch array.
        int pathLen = 0;
        for (int n = endNodeIdx; n >= 0 && pathLen < MAX_PATH_LENGTH; n = openSet[n].parentIdx)
            pathLen++;

        results[resOffset + 0] = 1; // success
        results[resOffset + 1] = pathLen;

        // Walk goal->start again, writing each node to its reversed slot.
        int i = pathLen - 1;
        for (int n = endNodeIdx; n >= 0 && i >= 0; n = openSet[n].parentIdx, i--) {
            results[resOffset + 2 + i * 3 + 0] = openSet[n].x;
            results[resOffset + 2 + i * 3 + 1] = openSet[n].y;
            results[resOffset + 2 + i * 3 + 2] = openSet[n].z;
        }
    } else {
        results[resOffset + 0] = 0; // failure
        results[resOffset + 1] = 0;
    }
}
