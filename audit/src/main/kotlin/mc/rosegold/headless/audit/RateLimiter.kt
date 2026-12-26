package mc.rosegold.headless.audit

/**
 * Actions subject to vanilla timing and anti-spam rate limits.
 */
enum class LimitedAction {
    ATTACK,
    BLOCK_BREAK,
    INTERACT,
    CHAT,
}

/**
 * Vanilla timing configuration for [RateLimiter].
 * Minimum bounds are enforced so rate limits cannot be disabled.
 */
data class RateLimitConfig(
    val attackCooldownTicks: Long = DEFAULT_ATTACK_COOLDOWN_TICKS,
    val blockBreakCooldownTicks: Long = DEFAULT_BLOCK_BREAK_COOLDOWN_TICKS,
    val interactionCooldownTicks: Long = DEFAULT_INTERACTION_COOLDOWN_TICKS,
    val chatMinIntervalTicks: Long = DEFAULT_CHAT_MIN_INTERVAL_TICKS,
    val maxChatMessagesPerWindow: Int = DEFAULT_MAX_CHAT_PER_WINDOW,
    val chatWindowTicks: Long = DEFAULT_CHAT_WINDOW_TICKS,
) {
    init {
        require(attackCooldownTicks >= MIN_ATTACK_COOLDOWN_TICKS) {
            "attackCooldownTicks must be at least $MIN_ATTACK_COOLDOWN_TICKS"
        }
        require(blockBreakCooldownTicks >= MIN_BLOCK_BREAK_COOLDOWN_TICKS) {
            "blockBreakCooldownTicks must be at least $MIN_BLOCK_BREAK_COOLDOWN_TICKS"
        }
        require(interactionCooldownTicks >= MIN_INTERACTION_COOLDOWN_TICKS) {
            "interactionCooldownTicks must be at least $MIN_INTERACTION_COOLDOWN_TICKS (max 1/tick)"
        }
        require(chatMinIntervalTicks >= MIN_CHAT_INTERVAL_TICKS) {
            "chatMinIntervalTicks must be at least $MIN_CHAT_INTERVAL_TICKS"
        }
        require(maxChatMessagesPerWindow >= 1) {
            "maxChatMessagesPerWindow must be at least 1"
        }
        require(chatWindowTicks >= chatMinIntervalTicks) {
            "chatWindowTicks must be at least chatMinIntervalTicks"
        }
    }

    companion object {
        const val MIN_ATTACK_COOLDOWN_TICKS: Long = 1L
        const val MIN_BLOCK_BREAK_COOLDOWN_TICKS: Long = 1L
        const val MIN_INTERACTION_COOLDOWN_TICKS: Long = 1L
        const val MIN_CHAT_INTERVAL_TICKS: Long = 1L

        const val DEFAULT_ATTACK_COOLDOWN_TICKS: Long = 10L
        const val DEFAULT_BLOCK_BREAK_COOLDOWN_TICKS: Long = 5L
        const val DEFAULT_INTERACTION_COOLDOWN_TICKS: Long = 1L
        const val DEFAULT_CHAT_MIN_INTERVAL_TICKS: Long = 20L
        const val DEFAULT_MAX_CHAT_PER_WINDOW: Int = 5
        const val DEFAULT_CHAT_WINDOW_TICKS: Long = 200L
    }
}

/**
 * Outcome of checking or acquiring a rate-limited action slot.
 */
data class RateLimitResult(
    val allowed: Boolean,
    val retryAfterTicks: Long = 0L,
    val reason: String? = null,
)

/**
 * Tick-based vanilla timing gate enforcing attack cooldowns, block break timing,
 * per-tick interaction caps (max 1/tick), and chat rate limiting.
 */
class RateLimiter(
    val config: RateLimitConfig = RateLimitConfig(),
) {
    private var tick: Long = 0L
    private var lastAttackTick: Long? = null
    private var lastBlockBreakTick: Long? = null
    private var lastInteractionTick: Long? = null
    private val chatHistoryTicks = ArrayDeque<Long>()

    /**
     * Current logical game tick (20 ticks/sec in vanilla Minecraft).
     */
    val currentTick: Long
        @Synchronized get() = tick

    /**
     * Advances the internal tick clock by [ticks] (must be non-negative).
     */
    @Synchronized
    fun advanceTick(ticks: Long = 1L) {
        require(ticks >= 0L) { "Cannot rewind RateLimiter clock by $ticks ticks" }
        tick += ticks
        pruneChatHistory()
    }

    /**
     * Returns true if [action] may be performed on the current tick without violating timing rules.
     */
    @Synchronized
    fun canPerform(action: LimitedAction): Boolean = remainingCooldownTicks(action) == 0L

    /**
     * Returns the number of ticks remaining until [action] is permitted (0 if ready now).
     */
    @Synchronized
    fun remainingCooldownTicks(action: LimitedAction): Long {
        return when (action) {
            LimitedAction.ATTACK -> cooldownRemaining(lastAttackTick, config.attackCooldownTicks)
            LimitedAction.BLOCK_BREAK -> cooldownRemaining(lastBlockBreakTick, config.blockBreakCooldownTicks)
            LimitedAction.INTERACT -> cooldownRemaining(lastInteractionTick, config.interactionCooldownTicks)
            LimitedAction.CHAT -> chatCooldownRemaining()
        }
    }

    /**
     * Attempts to consume a timing slot for [action] on the current tick.
     */
    @Synchronized
    fun tryAcquire(action: LimitedAction): RateLimitResult {
        val waitTicks = remainingCooldownTicks(action)
        if (waitTicks > 0L) {
            return RateLimitResult(
                allowed = false,
                retryAfterTicks = waitTicks,
                reason = "${action.name} rate-limited; retry after $waitTicks ticks",
            )
        }

        when (action) {
            LimitedAction.ATTACK -> lastAttackTick = tick
            LimitedAction.BLOCK_BREAK -> lastBlockBreakTick = tick
            LimitedAction.INTERACT -> lastInteractionTick = tick
            LimitedAction.CHAT -> {
                pruneChatHistory()
                chatHistoryTicks.addLast(tick)
            }
        }
        return RateLimitResult(allowed = true)
    }

    fun tryAttack(): RateLimitResult = tryAcquire(LimitedAction.ATTACK)

    fun tryBreakBlock(): RateLimitResult = tryAcquire(LimitedAction.BLOCK_BREAK)

    fun tryInteract(): RateLimitResult = tryAcquire(LimitedAction.INTERACT)

    fun tryChat(): RateLimitResult = tryAcquire(LimitedAction.CHAT)

    private fun cooldownRemaining(lastTick: Long?, cooldownTicks: Long): Long {
        if (lastTick == null) return 0L
        val elapsed = tick - lastTick
        return (cooldownTicks - elapsed).coerceAtLeast(0L)
    }

    private fun chatCooldownRemaining(): Long {
        pruneChatHistory()
        val lastChat = chatHistoryTicks.lastOrNull() ?: return 0L
        val intervalWait = (config.chatMinIntervalTicks - (tick - lastChat)).coerceAtLeast(0L)
        val windowWait = if (chatHistoryTicks.size >= config.maxChatMessagesPerWindow) {
            val oldest = chatHistoryTicks.first()
            (config.chatWindowTicks - (tick - oldest)).coerceAtLeast(0L)
        } else {
            0L
        }
        return maxOf(intervalWait, windowWait)
    }

    private fun pruneChatHistory() {
        val cutoff = tick - config.chatWindowTicks
        while (chatHistoryTicks.isNotEmpty() && chatHistoryTicks.first() <= cutoff) {
            chatHistoryTicks.removeFirst()
        }
    }
}
