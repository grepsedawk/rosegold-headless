package mc.rosegold.headless

import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Integer block coordinate triple.
 * Represents coordinates only — exposes no world block state or type information.
 */
data class BlockPos(
    val x: Int,
    val y: Int,
    val z: Int,
) {
    fun offset(face: BlockFace, distance: Int = 1): BlockPos =
        BlockPos(
            x = x + face.dx * distance,
            y = y + face.dy * distance,
            z = z + face.dz * distance,
        )

    fun toVec3d(): Vec3d = Vec3d(x.toDouble(), y.toDouble(), z.toDouble())
}

/**
 * Cardinal block face direction.
 */
enum class BlockFace(val dx: Int, val dy: Int, val dz: Int) {
    DOWN(0, -1, 0),
    UP(0, 1, 0),
    NORTH(0, 0, -1),
    SOUTH(0, 0, 1),
    WEST(-1, 0, 0),
    EAST(1, 0, 0),
}

/**
 * Immutable 2D horizontal vector `(x, z)`.
 */
data class Vec2d(
    val x: Double,
    val z: Double,
) {
    fun length(): Double = hypot(x, z)

    fun normalized(): Vec2d {
        val len = length()
        if (len == 0.0) return ZERO
        return Vec2d(x / len, z / len)
    }

    fun distanceTo(other: Vec2d): Double = hypot(other.x - x, other.z - z)

    operator fun plus(other: Vec2d): Vec2d = Vec2d(x + other.x, z + other.z)

    operator fun minus(other: Vec2d): Vec2d = Vec2d(x - other.x, z - other.z)

    operator fun times(scalar: Double): Vec2d = Vec2d(x * scalar, z * scalar)

    companion object {
        val ZERO = Vec2d(0.0, 0.0)
    }
}

/**
 * Immutable 3D vector `(x, y, z)`.
 */
data class Vec3d(
    val x: Double,
    val y: Double,
    val z: Double,
) {
    fun length(): Double = sqrt(x * x + y * y + z * z)

    fun horizontalLength(): Double = hypot(x, z)

    fun normalized(): Vec3d {
        val len = length()
        if (len == 0.0) return ZERO
        return Vec3d(x / len, y / len, z / len)
    }

    fun distanceTo(other: Vec3d): Double {
        val dx = other.x - x
        val dy = other.y - y
        val dz = other.z - z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    operator fun plus(other: Vec3d): Vec3d = Vec3d(x + other.x, y + other.y, z + other.z)

    operator fun minus(other: Vec3d): Vec3d = Vec3d(x - other.x, y - other.y, z - other.z)

    operator fun times(scalar: Double): Vec3d = Vec3d(x * scalar, y * scalar, z * scalar)

    companion object {
        val ZERO = Vec3d(0.0, 0.0, 0.0)
    }
}

/**
 * Active status effect visible on the player's own HUD.
 */
data class PotionEffect(
    val id: String,
    val amplifier: Int,
    val durationTicks: Int,
    val isAmbient: Boolean = false,
)

/**
 * Active boss bar state visible on the player's own HUD.
 */
data class BossBarState(
    val id: String,
    val title: String,
    val progress: Float,
    val color: String = "PINK",
    val style: String = "PROGRESS",
) {
    init {
        require(progress in 0f..1f) { "BossBar progress must be in 0.0..1.0, was $progress" }
    }
}

/**
 * Player list entry visible on the client tab list.
 */
data class TabEntry(
    val uuid: String,
    val name: String,
    val displayName: String? = null,
    val latencyMs: Int = 0,
    val gameMode: String = "SURVIVAL",
)

/**
 * HUD information for the mount currently ridden by the bot (no world entity IDs or positions).
 */
data class MountInfo(
    val mountType: String,
    val health: Float,
    val maxHealth: Float,
    val speed: Double = 0.0,
    val jumpStrength: Double = 0.0,
)

/**
 * Hand selection for item use and block placement.
 */
enum class Hand {
    MAIN_HAND,
    OFF_HAND,
}

/**
 * Result of a blind `walkTo` navigation attempt.
 */
enum class NavigationResult {
    ARRIVED,
    STUCK,
    TIMEOUT,
    CANCELLED,
    DISCONNECTED,
}

/**
 * Configuration for creating a [Bot] instance.
 * Contains no compliance bypass toggles.
 */
data class BotConfig(
    val host: String = "localhost",
    val port: Int = 25565,
    val username: String = "RosegoldBot",
    val tickDurationMs: Long = 50L,
) {
    init {
        require(host.isNotBlank()) { "host must not be blank" }
        require(port in 1..65535) { "port must be in 1..65535" }
        require(username.isNotBlank()) { "username must not be blank" }
        require(tickDurationMs >= 0L) { "tickDurationMs must be non-negative" }
    }
}
