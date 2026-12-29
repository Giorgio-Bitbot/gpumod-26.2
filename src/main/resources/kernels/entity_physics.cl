/*
 * GPU-accelerated entity physics processing.
 * Handles position updates, velocity, gravity, drag, and basic collision response
 * for all entities in parallel.
 */

/**
 * Update entity positions and velocities.
 * One work-item per entity.
 *
 * Uses Structure of Arrays (SoA) layout for coalesced memory access:
 *   posX[N], posY[N], posZ[N], velX[N], velY[N], velZ[N], ...
 *
 * Input/Output (in-place update):
 *   positions[numEntities * 3]: x,y,z (SoA: first N x's, then N y's, then N z's)
 *   velocities[numEntities * 3]: vx,vy,vz (SoA layout)
 *
 * Input:
 *   entityProps[numEntities * 4]: drag, gravity, stepHeight, onGround (packed)
 *   dt: delta time (usually 0.05 for 20 TPS)
 *   numEntities: count
 */
__kernel void update_entity_physics(
    __global float* positions,
    __global float* velocities,
    __global const float* entityProps,
    const float dt,
    const int numEntities
) {
    int idx = get_global_id(0);
    if (idx >= numEntities) return;

    // Read properties (AoS for props since accessed once)
    float drag     = entityProps[idx * 4 + 0];
    float gravity  = entityProps[idx * 4 + 1];
    float stepH    = entityProps[idx * 4 + 2];
    int onGround   = (int)entityProps[idx * 4 + 3];

    // Read positions (SoA)
    float px = positions[idx];
    float py = positions[numEntities + idx];
    float pz = positions[numEntities * 2 + idx];

    // Read velocities (SoA)
    float vx = velocities[idx];
    float vy = velocities[numEntities + idx];
    float vz = velocities[numEntities * 2 + idx];

    // Apply gravity if not on ground
    if (onGround == 0) {
        vy -= gravity * dt;
    }

    // Apply drag
    if (onGround != 0) {
        // Ground friction
        float friction = drag * 0.6f; // block slipperiness factor
        vx *= friction;
        vz *= friction;
        // On ground: zero out vertical velocity instead of applying drag
        vy = 0.0f;
    } else {
        // Air resistance
        vx *= 0.98f;
        vy *= 0.98f;
        vz *= 0.98f;
    }

    // Clamp velocity to prevent physics explosion
    float maxVel = 10.0f;
    vx = clamp(vx, -maxVel, maxVel);
    vy = clamp(vy, -maxVel, maxVel);
    vz = clamp(vz, -maxVel, maxVel);

    // Very small velocities -> zero BEFORE position update (prevent floating point drift)
    if (fabs(vx) < 0.003f) vx = 0.0f;
    if (fabs(vy) < 0.003f) vy = 0.0f;
    if (fabs(vz) < 0.003f) vz = 0.0f;

    // Update position
    px += vx * dt;
    py += vy * dt;
    pz += vz * dt;

    // Write back positions (SoA)
    positions[idx] = px;
    positions[numEntities + idx] = py;
    positions[numEntities * 2 + idx] = pz;

    // Write back velocities (SoA)
    velocities[idx] = vx;
    velocities[numEntities + idx] = vy;
    velocities[numEntities * 2 + idx] = vz;
}
