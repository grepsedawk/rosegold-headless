package mc.rosegold.headless.movement

import kotlin.math.hypot
import mc.rosegold.headless.physics.Movement
import mc.rosegold.headless.physics.MovementInput

/**
 * Outcome returned by [BlindNavigator.navigateTo].
 */
enum class NavigationResult {
    ARRIVED,
    STUCK,
    TIMEOUT,
    CANCELLED,
}

/**
 * Tuning parameters for blind (position-only) navigation.
 */
data class NavigationConfig(
    val arrivalTolerance: Double = 0.5,
    val stuckCheckTicks: Int = 10,
    val minProgressDistance: Double = 0.05,
    val maxJumpAttempts: Int = 3,
    val sneak: Boolean = false,
    val sprint: Boolean = false,
) {
    init {
        require(arrivalTolerance > 0.0) { "arrivalTolerance must be positive" }
        require(stuckCheckTicks >= 1) { "stuckCheckTicks must be at least 1" }
        require(minProgressDistance > 0.0) { "minProgressDistance must be positive" }
        require(maxJumpAttempts >= 0) { "maxJumpAttempts must be non-negative" }
    }
}

/**
 * Minimal own-position observation used by [BlindNavigator].
 * Contains NO world, block, chunk, or entity data.
 */
data class PositionSnapshot(
    val x: Double,
    val y: Double,
    val z: Double,
    val onGround: Boolean = true,
)

/**
 * Single tick navigation command produced by [BlindNavigator].
 */
data class NavigationStep(
    val input: MovementInput,
    val targetYaw: Float,
    val jumpedToUnstick: Boolean = false,
)

/**
 * CivMC-compliant blind navigator that walks toward `(targetX, targetZ)` using ONLY
 * the bot's own position feedback. Detects lack of progress over N ticks, attempts to
 * jump over feet-level obstacles, and stops when arrived, stuck, timed out, or cancelled.
 */
class BlindNavigator(
    val config: NavigationConfig = NavigationConfig(),
) {
    /**
     * Computes a unit horizontal direction vector `(dx, dz)` from `(fromX, fromZ)` toward
     * `(targetX, targetZ)`, or `(0.0, 0.0)` when already at the target.
     */
    fun directionVector(
        fromX: Double,
        fromZ: Double,
        targetX: Double,
        targetZ: Double,
    ): Pair<Double, Double> {
        val dx = targetX - fromX
        val dz = targetZ - fromZ
        val distance = hypot(dx, dz)
        if (distance == 0.0) return 0.0 to 0.0
        return (dx / distance) to (dz / distance)
    }

    /**
     * Navigates tick-by-tick toward `(targetX, targetZ)` without any world knowledge.
     */
    suspend fun navigateTo(
        targetX: Double,
        targetZ: Double,
        timeoutTicks: Int = 600,
        currentPosition: () -> PositionSnapshot,
        isCancelled: () -> Boolean = { false },
        onStep: suspend (NavigationStep) -> Unit,
    ): NavigationResult {
        require(targetX.isFinite() && targetZ.isFinite()) {
            "Target coordinates must be finite"
        }

        val initialPos = currentPosition()
        if (horizontalDistance(initialPos.x, initialPos.z, targetX, targetZ) <= config.arrivalTolerance) {
            return NavigationResult.ARRIVED
        }
        if (timeoutTicks <= 0) {
            return NavigationResult.TIMEOUT
        }

        var ticksElapsed = 0
        var ticksWithoutProgress = 0
        var jumpAttempts = 0
        var anchor = initialPos

        while (ticksElapsed < timeoutTicks) {
            if (isCancelled()) {
                return NavigationResult.CANCELLED
            }

            val pos = currentPosition()
            if (horizontalDistance(pos.x, pos.z, targetX, targetZ) <= config.arrivalTolerance) {
                return NavigationResult.ARRIVED
            }

            val progress = horizontalDistance(anchor.x, anchor.z, pos.x, pos.z)
            if (progress >= config.minProgressDistance) {
                anchor = pos
                ticksWithoutProgress = 0
                jumpAttempts = 0
            } else if (ticksElapsed > 0) {
                ticksWithoutProgress++
            }

            var shouldJump = false
            if (ticksWithoutProgress >= config.stuckCheckTicks) {
                if (jumpAttempts < config.maxJumpAttempts) {
                    shouldJump = true
                    jumpAttempts++
                    ticksWithoutProgress = 0
                    anchor = pos
                } else {
                    return NavigationResult.STUCK
                }
            }

            val yaw = Movement.yawToward(pos.x, pos.z, targetX, targetZ)
            val input = MovementInput(
                forward = 1.0,
                strafe = 0.0,
                yaw = yaw,
                jump = shouldJump,
                sneak = config.sneak,
                sprint = config.sprint && !config.sneak,
            )

            onStep(
                NavigationStep(
                    input = input,
                    targetYaw = yaw,
                    jumpedToUnstick = shouldJump,
                ),
            )
            ticksElapsed++
        }

        val finalPos = currentPosition()
        return if (horizontalDistance(finalPos.x, finalPos.z, targetX, targetZ) <= config.arrivalTolerance) {
            NavigationResult.ARRIVED
        } else {
            NavigationResult.TIMEOUT
        }
    }

    private fun horizontalDistance(x1: Double, z1: Double, x2: Double, z2: Double): Double =
        hypot(x2 - x1, z2 - z1)
}
