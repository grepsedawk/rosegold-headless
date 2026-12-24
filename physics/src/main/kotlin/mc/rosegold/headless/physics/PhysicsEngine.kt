package mc.rosegold.headless.physics

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Axis-aligned bounding box used for basic vanilla collision checks.
 */
data class AABB(
    val minX: Double,
    val minY: Double,
    val minZ: Double,
    val maxX: Double,
    val maxY: Double,
    val maxZ: Double,
) {
    init {
        require(minX <= maxX) { "minX ($minX) must be <= maxX ($maxX)" }
        require(minY <= maxY) { "minY ($minY) must be <= maxY ($maxY)" }
        require(minZ <= maxZ) { "minZ ($minZ) must be <= maxZ ($maxZ)" }
    }

    fun intersects(other: AABB): Boolean =
        maxX > other.minX && minX < other.maxX &&
            maxY > other.minY && minY < other.maxY &&
            maxZ > other.minZ && minZ < other.maxZ

    fun offset(dx: Double, dy: Double, dz: Double): AABB =
        AABB(
            minX = minX + dx,
            minY = minY + dy,
            minZ = minZ + dz,
            maxX = maxX + dx,
            maxY = maxY + dy,
            maxZ = maxZ + dz,
        )

    fun expand(dx: Double, dy: Double, dz: Double): AABB =
        AABB(
            minX = minX - dx,
            minY = minY - dy,
            minZ = minZ - dz,
            maxX = maxX + dx,
            maxY = maxY + dy,
            maxZ = maxZ + dz,
        )

    fun containsPoint(x: Double, y: Double, z: Double): Boolean =
        x in minX..maxX && y in minY..maxY && z in minZ..maxZ
}

/**
 * Authoritative position correction feedback sent by the server.
 * Used to detect collisions and ground contact without inspecting world blocks.
 */
data class ServerPositionFeedback(
    val x: Double,
    val y: Double,
    val z: Double,
    val onGround: Boolean? = null,
)

/**
 * Snapshot of the bot's own physical state for a single tick.
 */
data class PhysicsState(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val z: Double = 0.0,
    val vx: Double = 0.0,
    val vy: Double = 0.0,
    val vz: Double = 0.0,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val onGround: Boolean = true,
    val sneaking: Boolean = false,
    val sprinting: Boolean = false,
    val collidedHorizontally: Boolean = false,
    val collidedVertically: Boolean = false,
)

/**
 * Vanilla Minecraft physics simulator enforcing gravity, drag, movement speed caps,
 * jump velocity, basic AABB collision resolution, and vanilla reach limits.
 */
class PhysicsEngine {
    /**
     * Returns the maximum allowed horizontal speed (blocks/tick) for [mode].
     */
    fun maxSpeedFor(mode: MovementMode): Double = Movement.maxSpeedFor(mode)

    /**
     * Returns true if [distance] is within vanilla melee attack reach (3.0 blocks).
     */
    fun isWithinAttackReach(distance: Double): Boolean =
        distance.isFinite() && distance >= 0.0 && distance <= ATTACK_REACH

    /**
     * Returns true if [distance] is within vanilla block/item interact reach (4.5 blocks).
     */
    fun isWithinInteractReach(distance: Double): Boolean =
        distance.isFinite() && distance >= 0.0 && distance <= INTERACT_REACH

    /**
     * Applies one tick of vanilla gravity and vertical air drag to [velocityY].
     */
    fun applyGravity(velocityY: Double, onGround: Boolean): Double {
        if (onGround) return 0.0
        val next = (velocityY - GRAVITY) * VERTICAL_DRAG
        return next.coerceAtLeast(TERMINAL_VELOCITY)
    }

    /**
     * Builds the vanilla player AABB centered horizontally at `(x, z)` with feet at `y`.
     */
    fun playerBoundingBox(
        x: Double,
        y: Double,
        z: Double,
        sneaking: Boolean = false,
    ): AABB {
        val height = if (sneaking) PLAYER_HEIGHT_SNEAKING else PLAYER_HEIGHT_STANDING
        return AABB(
            minX = x - PLAYER_HALF_WIDTH,
            minY = y,
            minZ = z - PLAYER_HALF_WIDTH,
            maxX = x + PLAYER_HALF_WIDTH,
            maxY = y + height,
            maxZ = z + PLAYER_HALF_WIDTH,
        )
    }

    /**
     * Advances the physics simulation by one tick (1/20 s) while strictly enforcing
     * vanilla speed caps, jump impulse, gravity/drag, AABB collision resolution, and
     * server position feedback reconciliation.
     */
    fun step(
        state: PhysicsState,
        input: MovementInput = MovementInput(),
        obstacles: List<AABB> = emptyList(),
        serverFeedback: ServerPositionFeedback? = null,
    ): PhysicsState {
        val mode = Movement.resolveMode(sneak = input.sneak, sprint = input.sprint)
        val isSneaking = mode == MovementMode.SNEAKING
        val isSprinting = mode == MovementMode.SPRINTING

        val horizontal = Movement.computeHorizontalVelocity(input)
        val jumped = input.jump && state.onGround
        val moveVy = if (jumped) JUMP_VELOCITY else state.vy

        var box = playerBoundingBox(state.x, state.y, state.z, sneaking = isSneaking)

        // 1. Resolve vertical movement against AABB obstacles.
        var dy = moveVy
        for (obs in obstacles) {
            if (box.maxX > obs.minX && box.minX < obs.maxX &&
                box.maxZ > obs.minZ && box.minZ < obs.maxZ
            ) {
                if (dy < 0.0 && box.minY >= obs.maxY - EPSILON) {
                    dy = maxOf(dy, obs.maxY - box.minY)
                } else if (dy > 0.0 && box.maxY <= obs.minY + EPSILON) {
                    dy = minOf(dy, obs.minY - box.maxY)
                }
            }
        }
        box = box.offset(0.0, dy, 0.0)
        val collidedY = abs(dy - moveVy) > EPSILON

        // 2. Resolve X movement against AABB obstacles.
        var dx = horizontal.vx
        for (obs in obstacles) {
            if (box.maxY > obs.minY && box.minY < obs.maxY &&
                box.maxZ > obs.minZ && box.minZ < obs.maxZ
            ) {
                if (dx > 0.0 && box.maxX <= obs.minX + EPSILON) {
                    dx = minOf(dx, obs.minX - box.maxX)
                } else if (dx < 0.0 && box.minX >= obs.maxX - EPSILON) {
                    dx = maxOf(dx, obs.maxX - box.minX)
                }
            }
        }
        box = box.offset(dx, 0.0, 0.0)

        // 3. Resolve Z movement against AABB obstacles.
        var dz = horizontal.vz
        for (obs in obstacles) {
            if (box.maxX > obs.minX && box.minX < obs.maxX &&
                box.maxY > obs.minY && box.minY < obs.maxY
            ) {
                if (dz > 0.0 && box.maxZ <= obs.minZ + EPSILON) {
                    dz = minOf(dz, obs.minZ - box.maxZ)
                } else if (dz < 0.0 && box.minZ >= obs.maxZ - EPSILON) {
                    dz = maxOf(dz, obs.maxZ - box.minZ)
                }
            }
        }
        box = box.offset(0.0, 0.0, dz)

        var collidedX = abs(dx - horizontal.vx) > EPSILON
        var collidedZ = abs(dz - horizontal.vz) > EPSILON

        var newX = state.x + dx
        var newY = state.y + dy
        var newZ = state.z + dz

        // Determine ground contact from AABB support or blind flat-ground continuation.
        var onGround = when {
            collidedY && moveVy < 0.0 -> true
            obstacles.isNotEmpty() -> hasFloorSupport(box, obstacles) && !jumped
            else -> state.onGround && !jumped
        }

        var nextVx = if (collidedX) 0.0 else dx
        var nextVz = if (collidedZ) 0.0 else dz
        var nextVy = when {
            onGround -> 0.0
            collidedY && moveVy > 0.0 -> applyGravity(0.0, onGround = false)
            else -> applyGravity(moveVy, onGround = false)
        }
        var collidedVertically = collidedY

        // 4. Reconcile with authoritative server position feedback (blind collision detection).
        if (serverFeedback != null) {
            val expectedHorizontal = hypot(dx, dz)
            val actualHorizontal = hypot(serverFeedback.x - state.x, serverFeedback.z - state.z)
            if (expectedHorizontal > EPSILON && actualHorizontal < expectedHorizontal * 0.5) {
                collidedX = collidedX || abs((serverFeedback.x - state.x) - dx) > EPSILON
                collidedZ = collidedZ || abs((serverFeedback.z - state.z) - dz) > EPSILON
            }

            if (abs(serverFeedback.y - newY) > EPSILON) {
                collidedVertically = true
                if (moveVy < 0.0 && serverFeedback.y > newY) {
                    onGround = true
                    nextVy = 0.0
                }
            }
            if (serverFeedback.onGround != null) {
                onGround = serverFeedback.onGround
                if (onGround) {
                    nextVy = 0.0
                }
            }

            newX = serverFeedback.x
            newY = serverFeedback.y
            newZ = serverFeedback.z
            nextVx = if (collidedX) 0.0 else (serverFeedback.x - state.x)
            nextVz = if (collidedZ) 0.0 else (serverFeedback.z - state.z)
        }

        return PhysicsState(
            x = newX,
            y = newY,
            z = newZ,
            vx = nextVx,
            vy = nextVy,
            vz = nextVz,
            yaw = Movement.normalizeYaw(input.yaw),
            pitch = state.pitch,
            onGround = onGround,
            sneaking = isSneaking,
            sprinting = isSprinting,
            collidedHorizontally = collidedX || collidedZ,
            collidedVertically = collidedVertically,
        )
    }

    private fun hasFloorSupport(box: AABB, obstacles: List<AABB>): Boolean =
        obstacles.any { obs ->
            box.maxX > obs.minX && box.minX < obs.maxX &&
                box.maxZ > obs.minZ && box.minZ < obs.maxZ &&
                abs(box.minY - obs.maxY) <= EPSILON
        }

    companion object {
        const val GRAVITY: Double = 0.08
        const val VERTICAL_DRAG: Double = 0.98
        const val HORIZONTAL_DRAG: Double = 0.91

        const val WALK_SPEED: Double = 0.1
        const val SPRINT_SPEED: Double = 0.13
        const val SNEAK_SPEED: Double = 0.03

        const val JUMP_VELOCITY: Double = 0.42
        const val TERMINAL_VELOCITY: Double = -3.92

        const val ATTACK_REACH: Double = 3.0
        const val INTERACT_REACH: Double = 4.5

        const val PLAYER_HALF_WIDTH: Double = 0.3
        const val PLAYER_HEIGHT_STANDING: Double = 1.8
        const val PLAYER_HEIGHT_SNEAKING: Double = 1.5

        private const val EPSILON: Double = 1e-6
    }
}
