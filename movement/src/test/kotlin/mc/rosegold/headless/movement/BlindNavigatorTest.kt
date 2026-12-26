package mc.rosegold.headless.movement

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import mc.rosegold.headless.physics.Movement

class BlindNavigatorTest {
    @Test
    fun `walks straight to target using only own position and reports ARRIVED`() = runTest {
        val navigator = BlindNavigator(NavigationConfig(arrivalTolerance = 0.5))
        var pos = PositionSnapshot(x = 0.0, y = 64.0, z = 0.0)
        var stepCount = 0

        val result = navigator.navigateTo(
            targetX = 3.0,
            targetZ = 4.0,
            timeoutTicks = 200,
            currentPosition = { pos },
            onStep = { step ->
                val vel = Movement.computeHorizontalVelocity(step.input)
                pos = pos.copy(x = pos.x + vel.vx, z = pos.z + vel.vz)
                stepCount++
            },
        )

        assertEquals(NavigationResult.ARRIVED, result)
        assertTrue(hypot(3.0 - pos.x, 4.0 - pos.z) <= 0.5)
        assertTrue(stepCount in 45..50, "Expected ~45-50 walking ticks for 5 blocks, was $stepCount")
    }

    @Test
    fun `returns ARRIVED immediately when already within tolerance`() = runTest {
        val navigator = BlindNavigator(NavigationConfig(arrivalTolerance = 0.5))
        var steps = 0

        val result = navigator.navigateTo(
            targetX = 0.2,
            targetZ = 0.2,
            currentPosition = { PositionSnapshot(0.0, 64.0, 0.0) },
            onStep = { steps++ },
        )

        assertEquals(NavigationResult.ARRIVED, result)
        assertEquals(0, steps)
    }

    @Test
    fun `detects stuck state after jump attempts fail and returns STUCK`() = runTest {
        val navigator = BlindNavigator(
            NavigationConfig(
                arrivalTolerance = 0.5,
                stuckCheckTicks = 5,
                minProgressDistance = 0.05,
                maxJumpAttempts = 2,
            ),
        )
        val fixedPos = PositionSnapshot(x = 0.0, y = 64.0, z = 0.0)
        var jumpCount = 0

        val result = navigator.navigateTo(
            targetX = 10.0,
            targetZ = 0.0,
            timeoutTicks = 200,
            currentPosition = { fixedPos },
            onStep = { step ->
                if (step.jumpedToUnstick) {
                    jumpCount++
                }
            },
        )

        assertEquals(NavigationResult.STUCK, result)
        assertEquals(2, jumpCount, "Navigator should attempt maxJumpAttempts jumps before reporting STUCK")
    }

    @Test
    fun `jumps over feet-level obstacle when stuck and continues to ARRIVED`() = runTest {
        val navigator = BlindNavigator(
            NavigationConfig(
                arrivalTolerance = 0.5,
                stuckCheckTicks = 5,
                minProgressDistance = 0.05,
                maxJumpAttempts = 3,
            ),
        )
        var pos = PositionSnapshot(x = 0.0, y = 64.0, z = 0.0)
        var clearedLedge = false
        var jumped = false

        val result = navigator.navigateTo(
            targetX = 0.0,
            targetZ = 4.0,
            timeoutTicks = 200,
            currentPosition = { pos },
            onStep = { step ->
                if (step.jumpedToUnstick) {
                    jumped = true
                    clearedLedge = true
                    pos = pos.copy(y = pos.y + 1.0)
                }
                val vel = Movement.computeHorizontalVelocity(step.input)
                val proposedZ = pos.z + vel.vz
                // Simulated 1-block feet obstacle at z = 1.0 until jumped over.
                val actualZ = if (!clearedLedge && proposedZ > 1.0) 1.0 else proposedZ
                pos = pos.copy(z = actualZ)
            },
        )

        assertTrue(jumped, "Navigator should have jumped when blocked at feet level")
        assertEquals(NavigationResult.ARRIVED, result)
    }

    @Test
    fun `returns TIMEOUT when ticks expire before reaching target`() = runTest {
        val navigator = BlindNavigator()
        var pos = PositionSnapshot(0.0, 64.0, 0.0)

        val result = navigator.navigateTo(
            targetX = 0.0,
            targetZ = 100.0,
            timeoutTicks = 10,
            currentPosition = { pos },
            onStep = { step ->
                val vel = Movement.computeHorizontalVelocity(step.input)
                pos = pos.copy(z = pos.z + vel.vz)
            },
        )

        assertEquals(NavigationResult.TIMEOUT, result)
    }

    @Test
    fun `returns CANCELLED when cancellation predicate triggers`() = runTest {
        val navigator = BlindNavigator()
        var steps = 0

        val result = navigator.navigateTo(
            targetX = 0.0,
            targetZ = 50.0,
            timeoutTicks = 100,
            currentPosition = { PositionSnapshot(0.0, 64.0, steps * 0.1) },
            isCancelled = { steps >= 3 },
            onStep = { steps++ },
        )

        assertEquals(NavigationResult.CANCELLED, result)
        assertEquals(3, steps)
    }
}
