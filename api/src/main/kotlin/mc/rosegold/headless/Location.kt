package mc.rosegold.headless

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Own position and look orientation of the bot (`x`, `y`, `z`, `yaw`, `pitch`).
 */
data class Location(
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
) {
    init {
        require(x.isFinite() && y.isFinite() && z.isFinite()) {
            "Location coordinates must be finite: ($x, $y, $z)"
        }
        require(yaw.isFinite() && pitch.isFinite()) {
            "Location orientation must be finite: yaw=$yaw, pitch=$pitch"
        }
    }

    fun horizontalDistanceTo(targetX: Double, targetZ: Double): Double =
        hypot(targetX - x, targetZ - z)

    fun distanceTo(other: Location): Double {
        val dx = other.x - x
        val dy = other.y - y
        val dz = other.z - z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    fun toVec2d(): Vec2d = Vec2d(x, z)

    fun toVec3d(): Vec3d = Vec3d(x, y, z)

    fun toBlockPos(): BlockPos =
        BlockPos(
            x = floor(x).toInt(),
            y = floor(y).toInt(),
            z = floor(z).toInt(),
        )

    companion object {
        val ORIGIN = Location(0.0, 0.0, 0.0, 0f, 0f)
    }
}
