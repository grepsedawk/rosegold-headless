package mc.rosegold.headless.physics

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhysicsEngineTest {
    private val engine = PhysicsEngine()

    @Test
    fun `speed caps match vanilla walking sprinting and sneaking limits`() {
        assertEquals(0.1, engine.maxSpeedFor(MovementMode.WALKING), 1e-9)
        assertEquals(0.13, engine.maxSpeedFor(MovementMode.SPRINTING), 1e-9)
        assertEquals(0.03, engine.maxSpeedFor(MovementMode.SNEAKING), 1e-9)

        val walkVel = Movement.computeHorizontalVelocity(MovementInput(forward = 1.0))
        assertEquals(0.1, walkVel.speed, 1e-9)

        val sprintVel = Movement.computeHorizontalVelocity(MovementInput(forward = 1.0, sprint = true))
        assertEquals(0.13, sprintVel.speed, 1e-9)

        val sneakVel = Movement.computeHorizontalVelocity(MovementInput(forward = 1.0, sneak = true))
        assertEquals(0.03, sneakVel.speed, 1e-9)
    }

    @Test
    fun `diagonal input and simultaneous sneak sprint cannot bypass speed caps`() {
        val diagonalWalk = Movement.computeHorizontalVelocity(
            MovementInput(forward = 1.0, strafe = 1.0),
        )
        assertEquals(PhysicsEngine.WALK_SPEED, diagonalWalk.speed, 1e-9)

        val diagonalExtreme = Movement.computeHorizontalVelocity(
            MovementInput(forward = 100.0, strafe = -100.0, sprint = true),
        )
        assertEquals(PhysicsEngine.SPRINT_SPEED, diagonalExtreme.speed, 1e-9)

        val sneakOverridesSprint = Movement.computeHorizontalVelocity(
            MovementInput(forward = 1.0, sneak = true, sprint = true),
        )
        assertEquals(PhysicsEngine.SNEAK_SPEED, sneakOverridesSprint.speed, 1e-9)

        val nanVel = Movement.clampSpeed(Double.NaN, Double.POSITIVE_INFINITY, MovementMode.SPRINTING)
        assertEquals(0.0, nanVel.speed, 1e-9)
    }

    @Test
    fun `gravity and drag follow vanilla constants during free fall`() {
        assertEquals(0.08, PhysicsEngine.GRAVITY, 1e-9)
        assertEquals(0.98, PhysicsEngine.VERTICAL_DRAG, 1e-9)
        assertEquals(0.42, PhysicsEngine.JUMP_VELOCITY, 1e-9)

        val vyTick1 = engine.applyGravity(0.0, onGround = false)
        assertEquals((0.0 - 0.08) * 0.98, vyTick1, 1e-9)

        val vyTick2 = engine.applyGravity(vyTick1, onGround = false)
        assertEquals((vyTick1 - 0.08) * 0.98, vyTick2, 1e-9)

        assertEquals(0.0, engine.applyGravity(-0.5, onGround = true), 1e-9)
    }

    @Test
    fun `jump arc rises to vanilla height and lands back on floor AABB`() {
        val floor = AABB(minX = -10.0, minY = -1.0, minZ = -10.0, maxX = 10.0, maxY = 0.0, maxZ = 10.0)
        var state = PhysicsState(x = 0.0, y = 0.0, z = 0.0, onGround = true)

        state = engine.step(state, MovementInput(jump = true), obstacles = listOf(floor))
        assertEquals(0.42, state.y, 1e-9)
        assertFalse(state.onGround)

        var maxY = state.y
        repeat(20) {
            state = engine.step(state, MovementInput(), obstacles = listOf(floor))
            if (state.y > maxY) maxY = state.y
        }

        // Vanilla jump peak is ~1.25 blocks.
        assertTrue(maxY in 1.24..1.26, "Expected vanilla jump apex ~1.25, was $maxY")
        assertTrue(state.onGround, "Player should land back on floor")
        assertEquals(0.0, state.y, 1e-9)
    }

    @Test
    fun `reach constants enforce vanilla attack and interact limits`() {
        assertEquals(3.0, PhysicsEngine.ATTACK_REACH, 1e-9)
        assertEquals(4.5, PhysicsEngine.INTERACT_REACH, 1e-9)

        assertTrue(engine.isWithinAttackReach(0.0))
        assertTrue(engine.isWithinAttackReach(3.0))
        assertFalse(engine.isWithinAttackReach(3.01))
        assertFalse(engine.isWithinAttackReach(-0.1))
        assertFalse(engine.isWithinAttackReach(Double.NaN))

        assertTrue(engine.isWithinInteractReach(4.5))
        assertFalse(engine.isWithinInteractReach(4.51))
    }

    @Test
    fun `basic AABB wall collision stops horizontal movement`() {
        val floor = AABB(-10.0, -1.0, -10.0, 10.0, 0.0, 10.0)
        val wall = AABB(-2.0, 0.0, 0.35, 2.0, 2.0, 1.35)
        val initial = PhysicsState(x = 0.0, y = 0.0, z = 0.0, onGround = true)

        val next = engine.step(
            state = initial,
            input = MovementInput(forward = 1.0, yaw = 0f),
            obstacles = listOf(floor, wall),
        )

        assertTrue(next.collidedHorizontally)
        assertEquals(0.05, next.z, 1e-6)
        assertEquals(0.0, next.vz, 1e-9)
    }

    @Test
    fun `server position feedback detects blind horizontal collision`() {
        val initial = PhysicsState(x = 0.0, y = 0.0, z = 0.0, onGround = true)
        val feedback = ServerPositionFeedback(x = 0.0, y = 0.0, z = 0.0, onGround = true)

        val next = engine.step(
            state = initial,
            input = MovementInput(forward = 1.0, yaw = 0f),
            serverFeedback = feedback,
        )

        assertTrue(next.collidedHorizontally)
        assertEquals(0.0, hypot(next.x, next.z), 1e-9)
        assertTrue(next.onGround)
    }
}
