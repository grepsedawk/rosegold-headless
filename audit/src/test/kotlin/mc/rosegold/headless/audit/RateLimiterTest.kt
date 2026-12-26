package mc.rosegold.headless.audit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RateLimiterTest {
    @Test
    fun `attack cooldown blocks rapid swings until cooldown ticks elapse`() {
        val limiter = RateLimiter(RateLimitConfig(attackCooldownTicks = 10L))

        assertTrue(limiter.tryAttack().allowed)

        val immediate = limiter.tryAttack()
        assertFalse(immediate.allowed)
        assertEquals(10L, immediate.retryAfterTicks)

        limiter.advanceTick(9L)
        val oneTickEarly = limiter.tryAttack()
        assertFalse(oneTickEarly.allowed)
        assertEquals(1L, oneTickEarly.retryAfterTicks)

        limiter.advanceTick(1L)
        assertTrue(limiter.canPerform(LimitedAction.ATTACK))
        assertTrue(limiter.tryAttack().allowed)
    }

    @Test
    fun `block break timing enforces cooldown between break starts`() {
        val limiter = RateLimiter(RateLimitConfig(blockBreakCooldownTicks = 5L))

        assertTrue(limiter.tryBreakBlock().allowed)
        assertFalse(limiter.tryBreakBlock().allowed)

        limiter.advanceTick(4L)
        assertEquals(1L, limiter.remainingCooldownTicks(LimitedAction.BLOCK_BREAK))
        assertFalse(limiter.tryBreakBlock().allowed)

        limiter.advanceTick(1L)
        assertTrue(limiter.tryBreakBlock().allowed)
    }

    @Test
    fun `interaction rate allows at most one interaction per tick`() {
        val limiter = RateLimiter()

        assertTrue(limiter.tryInteract().allowed)
        val sameTick = limiter.tryInteract()
        assertFalse(sameTick.allowed)
        assertEquals(1L, sameTick.retryAfterTicks)

        limiter.advanceTick(1L)
        assertTrue(limiter.tryInteract().allowed)
    }

    @Test
    fun `chat rate limiter enforces both min interval and sliding window cap`() {
        val limiter = RateLimiter(
            RateLimitConfig(
                chatMinIntervalTicks = 20L,
                maxChatMessagesPerWindow = 3,
                chatWindowTicks = 100L,
            ),
        )

        assertTrue(limiter.tryChat().allowed)
        assertFalse(limiter.tryChat().allowed)

        limiter.advanceTick(20L)
        assertTrue(limiter.tryChat().allowed)

        limiter.advanceTick(20L)
        assertTrue(limiter.tryChat().allowed)

        // Window now holds 3 messages at ticks 0, 20, 40.
        limiter.advanceTick(20L) // tick 60
        val burstBlocked = limiter.tryChat()
        assertFalse(burstBlocked.allowed)
        assertEquals(40L, burstBlocked.retryAfterTicks)

        // At tick 100, message from tick 0 expires from the 100-tick window.
        limiter.advanceTick(40L) // tick 100
        assertTrue(limiter.tryChat().allowed)
    }

    @Test
    fun `config rejects zero or negative cooldown bypasses`() {
        assertFailsWith<IllegalArgumentException> {
            RateLimitConfig(attackCooldownTicks = 0L)
        }
        assertFailsWith<IllegalArgumentException> {
            RateLimitConfig(interactionCooldownTicks = 0L)
        }
        assertFailsWith<IllegalArgumentException> {
            RateLimitConfig(blockBreakCooldownTicks = -1L)
        }
        assertFailsWith<IllegalArgumentException> {
            RateLimitConfig(maxChatMessagesPerWindow = 0)
        }
    }
}
