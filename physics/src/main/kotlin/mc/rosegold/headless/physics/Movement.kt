package mc.rosegold.headless.physics

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Vanilla horizontal movement stance determining the maximum speed cap.
 */
enum class MovementMode {
    SNEAKING,
    WALKING,
    SPRINTING,
}

/**
 * Per-tick movement input supplied to [PhysicsEngine].
 *
 * [forward] and [strafe] are normalized to unit length when combined so
 * diagonal movement cannot exceed vanilla horizontal speed caps.
 */
data class MovementInput(
    val forward: Double = 0.0,
    val strafe: Double = 0.0,
    val yaw: Float = 0f,
    val jump: Boolean = false,
    val sneak: Boolean = false,
    val sprint: Boolean = false,
)

/**
 * Horizontal velocity vector in blocks/tick.
 */
data class HorizontalVelocity(
    val vx: Double,
    val vz: Double,
) {
    val speed: Double
        get() = hypot(vx, vz)

    companion object {
        val ZERO = HorizontalVelocity(0.0, 0.0)
    }
}

/**
 * Movement input processing and vanilla speed limiting.
 */
object Movement {
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    /**
     * Resolves the active [MovementMode]. In vanilla Minecraft, sneaking takes
     * precedence over sprinting.
     */
    fun resolveMode(sneak: Boolean, sprint: Boolean): MovementMode =
        when {
            sneak -> MovementMode.SNEAKING
            sprint -> MovementMode.SPRINTING
            else -> MovementMode.WALKING
        }

    /**
     * Returns the vanilla horizontal speed cap (blocks/tick) for [mode].
     */
    fun maxSpeedFor(mode: MovementMode): Double =
        when (mode) {
            MovementMode.SNEAKING -> PhysicsEngine.SNEAK_SPEED
            MovementMode.WALKING -> PhysicsEngine.WALK_SPEED
            MovementMode.SPRINTING -> PhysicsEngine.SPRINT_SPEED
        }

    /**
     * Clamps a horizontal velocity vector so its magnitude never exceeds [maxSpeed].
     * Non-finite inputs are rejected and replaced with [HorizontalVelocity.ZERO].
     */
    fun clampSpeed(vx: Double, vz: Double, maxSpeed: Double): HorizontalVelocity {
        if (!vx.isFinite() || !vz.isFinite() || !maxSpeed.isFinite() || maxSpeed <= 0.0) {
            return HorizontalVelocity.ZERO
        }
        val speed = hypot(vx, vz)
        if (speed == 0.0 || speed <= maxSpeed) {
            return HorizontalVelocity(vx, vz)
        }
        val scale = maxSpeed / speed
        return HorizontalVelocity(vx * scale, vz * scale)
    }

    /**
     * Clamps a horizontal velocity vector to the vanilla cap for [mode].
     */
    fun clampSpeed(vx: Double, vz: Double, mode: MovementMode): HorizontalVelocity =
        clampSpeed(vx, vz, maxSpeedFor(mode))

    /**
     * Converts player-local [input] and Minecraft [MovementInput.yaw] into world-space
     * horizontal velocity (blocks/tick), normalized and strictly capped to vanilla speed limits.
     *
     * Minecraft yaw convention:
     * - 0 deg faces +Z (South)
     * - 90 deg faces -X (West)
     * - 180 deg faces -Z (North)
     * - -90 deg faces +X (East)
     */
    fun computeHorizontalVelocity(input: MovementInput): HorizontalVelocity {
        val rawForward = if (input.forward.isFinite()) input.forward else 0.0
        val rawStrafe = if (input.strafe.isFinite()) input.strafe else 0.0
        val rawMagnitude = hypot(rawForward, rawStrafe)
        if (rawMagnitude == 0.0) {
            return HorizontalVelocity.ZERO
        }

        val scale = if (rawMagnitude > 1.0) 1.0 / rawMagnitude else 1.0
        val forward = rawForward * scale
        val strafe = rawStrafe * scale

        val mode = resolveMode(sneak = input.sneak, sprint = input.sprint)
        val maxSpeed = maxSpeedFor(mode)

        val yawRad = normalizeYaw(input.yaw).toDouble() * DEG_TO_RAD
        val sinYaw = sin(yawRad)
        val cosYaw = cos(yawRad)

        val vx = (-forward * sinYaw + strafe * cosYaw) * maxSpeed
        val vz = (forward * cosYaw + strafe * sinYaw) * maxSpeed

        return clampSpeed(vx, vz, maxSpeed)
    }

    /**
     * Computes Minecraft yaw in degrees pointing from `(fromX, fromZ)` toward `(toX, toZ)`.
     */
    fun yawToward(fromX: Double, fromZ: Double, toX: Double, toZ: Double): Float {
        val dx = toX - fromX
        val dz = toZ - fromZ
        if (dx == 0.0 && dz == 0.0) return 0f
        val yawRad = atan2(-dx, dz)
        return normalizeYaw((yawRad * RAD_TO_DEG).toFloat())
    }

    /**
     * Wraps yaw into the standard `[-180, 180)` range.
     */
    fun normalizeYaw(yaw: Float): Float {
        if (!yaw.isFinite()) return 0f
        var normalized = yaw % 360f
        if (normalized >= 180f) normalized -= 360f
        if (normalized < -180f) normalized += 360f
        return normalized
    }

    /**
     * Clamps pitch to vanilla vertical look bounds `[-90, 90]`.
     */
    fun clampPitch(pitch: Float): Float {
        if (!pitch.isFinite()) return 0f
        return pitch.coerceIn(-90f, 90f)
    }
}
