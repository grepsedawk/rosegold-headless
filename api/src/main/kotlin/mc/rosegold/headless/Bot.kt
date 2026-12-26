package mc.rosegold.headless

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield
import mc.rosegold.headless.audit.AuditAction
import mc.rosegold.headless.audit.AuditLogger
import mc.rosegold.headless.audit.CivMcRule
import mc.rosegold.headless.audit.RateLimiter
import mc.rosegold.headless.movement.BlindNavigator
import mc.rosegold.headless.movement.NavigationConfig
import mc.rosegold.headless.movement.PositionSnapshot
import mc.rosegold.headless.physics.Movement
import mc.rosegold.headless.physics.MovementInput
import mc.rosegold.headless.physics.PhysicsEngine
import mc.rosegold.headless.physics.PhysicsState
import mc.rosegold.headless.physics.ServerPositionFeedback
import mc.rosegold.headless.protocol.ProtocolGateway
import mc.rosegold.headless.movement.NavigationResult as InternalNavigationResult

/**
 * Public CivMC compliance facade for the headless Minecraft bot.
 *
 * Exposes ONLY permitted client-side HUD observations and rate-limited,
 * physics-constrained actions. World, block, chunk, entity, teleport, noclip,
 * and raw protocol packet APIs are intentionally absent by design.
 */
class Bot(
    private val config: BotConfig = BotConfig(),
) {
    private val gateway = ProtocolGateway(
        host = config.host,
        port = config.port,
        username = config.username,
    )
    private val physicsEngine = PhysicsEngine()
    private val auditLogger = AuditLogger()
    private val rateLimiter = RateLimiter()

    private val listeners = ConcurrentHashMap<EventType, CopyOnWriteArrayList<ListenerEntry>>()

    private data class ListenerEntry(
        val handler: (Event) -> Unit,
        val once: Boolean,
    )

    @Volatile
    private var physicsState = PhysicsState()

    @Volatile
    private var currentInventory: ReadOnlyInventory = ReadOnlyInventory.empty()

    @Volatile
    private var currentSelectedSlot: Int = 0

    @Volatile
    private var currentHealth: Float = DEFAULT_MAX_HEALTH

    @Volatile
    private var currentHunger: Int = DEFAULT_MAX_HUNGER

    @Volatile
    private var currentExperienceLevel: Int = 0

    @Volatile
    private var currentEffects: List<PotionEffect> = emptyList()

    @Volatile
    private var currentBossBar: BossBarState? = null

    @Volatile
    private var currentTabList: List<TabEntry> = emptyList()

    @Volatile
    private var currentMount: MountInfo? = null

    @Volatile
    private var isDigging: Boolean = false

    @Volatile
    private var tickCounter: Long = 0L

    /**
     * Read-only audit log recording every bot action and compliance event.
     */
    val auditLog: AuditLog = AuditLog(auditLogger)

    /**
     * True while connected to the target server.
     */
    val isConnected: Boolean
        get() = gateway.isConnected

    /**
     * Read-only snapshot of the bot's own inventory.
     */
    val inventory: ReadOnlyInventory
        get() = currentInventory

    /**
     * Currently selected hotbar slot (`0..8`).
     */
    val selectedSlot: Int
        get() = currentSelectedSlot

    /**
     * Bot's own position and orientation (`x`, `y`, `z`, `yaw`, `pitch`).
     */
    val location: Location
        get() = Location(
            x = physicsState.x,
            y = physicsState.y,
            z = physicsState.z,
            yaw = physicsState.yaw,
            pitch = physicsState.pitch,
        )

    /**
     * Bot's own health (`0.0..20.0`).
     */
    val health: Float
        get() = currentHealth

    /**
     * Bot's own food level (`0..20`).
     */
    val hunger: Int
        get() = currentHunger

    /**
     * Bot's own experience level.
     */
    val experienceLevel: Int
        get() = currentExperienceLevel

    /**
     * Active status effects on the bot's own HUD.
     */
    val effects: List<PotionEffect>
        get() = currentEffects.toList()

    /**
     * Current boss bar visible on the bot's own HUD, if any.
     */
    val bossBar: BossBarState?
        get() = currentBossBar

    /**
     * Current client tab-list entries.
     */
    val tabList: List<TabEntry>
        get() = currentTabList.toList()

    /**
     * HUD details of the mount currently ridden by the bot, if any.
     */
    val riding: MountInfo?
        get() = currentMount

    /**
     * Connects to the configured server via the stubbed protocol gateway.
     */
    suspend fun connect(): Boolean {
        val connected = gateway.connect()
        auditLogger.record(
            action = AuditAction.CONNECT,
            details = mapOf(
                "host" to config.host,
                "port" to config.port.toString(),
                "username" to config.username,
                "success" to connected.toString(),
            ),
        )
        if (connected) {
            emit(Event.Connected(host = config.host, port = config.port))
        }
        return connected
    }

    /**
     * Disconnects cleanly from the server.
     */
    suspend fun disconnect(reason: String = "Client disconnect") {
        val wasConnected = isConnected
        isDigging = false
        gateway.disconnect(reason)
        auditLogger.record(
            action = AuditAction.DISCONNECT,
            details = mapOf("reason" to reason),
        )
        if (wasConnected) {
            emit(Event.Disconnected(reason = reason))
        }
    }

    /**
     * Navigates blindly toward `(x, z)` using ONLY own position feedback and vanilla physics.
     */
    suspend fun walkTo(
        x: Double,
        z: Double,
        timeoutTicks: Int = DEFAULT_WALK_TIMEOUT_TICKS,
    ): NavigationResult {
        auditLogger.record(
            action = AuditAction.WALK_TO,
            details = mapOf(
                "targetX" to x.toString(),
                "targetZ" to z.toString(),
                "timeoutTicks" to timeoutTicks.toString(),
            ),
        )
        if (!isConnected) {
            return NavigationResult.DISCONNECTED
        }

        val navigator = BlindNavigator(
            config = NavigationConfig(
                sneak = physicsState.sneaking,
                sprint = physicsState.sprinting && !physicsState.sneaking,
            ),
        )
        val internalResult = navigator.navigateTo(
            targetX = x,
            targetZ = z,
            timeoutTicks = timeoutTicks,
            currentPosition = {
                PositionSnapshot(
                    x = physicsState.x,
                    y = physicsState.y,
                    z = physicsState.z,
                    onGround = physicsState.onGround,
                )
            },
            isCancelled = { !isConnected },
            onStep = { step ->
                if (step.jumpedToUnstick) {
                    auditLogger.record(
                        action = AuditAction.JUMP,
                        details = mapOf("reason" to "unstick"),
                    )
                }
                advanceSingleTick(step.input)
                waitTickInterval()
            },
        )

        return if (!isConnected) {
            NavigationResult.DISCONNECTED
        } else {
            when (internalResult) {
                InternalNavigationResult.ARRIVED -> NavigationResult.ARRIVED
                InternalNavigationResult.STUCK -> NavigationResult.STUCK
                InternalNavigationResult.TIMEOUT -> NavigationResult.TIMEOUT
                InternalNavigationResult.CANCELLED -> NavigationResult.CANCELLED
            }
        }
    }

    /**
     * Performs a vanilla jump impulse (0.42 blocks/tick) if currently on the ground.
     */
    fun jump(): Boolean {
        if (!isConnected) return false
        val canJump = physicsState.onGround
        auditLogger.record(
            action = AuditAction.JUMP,
            details = mapOf("onGround" to canJump.toString()),
        )
        if (!canJump) return false

        advanceSingleTick(
            MovementInput(
                yaw = physicsState.yaw,
                jump = true,
                sneak = physicsState.sneaking,
                sprint = physicsState.sprinting,
            ),
        )
        return true
    }

    /**
     * Enables or disables sneaking. Sneaking enforces the 0.03 blocks/tick cap and disables sprinting.
     */
    fun sneak(enabled: Boolean = true) {
        physicsState = physicsState.copy(
            sneaking = enabled,
            sprinting = if (enabled) false else physicsState.sprinting,
        )
        gateway.sendAction("SNEAK", enabled.toString())
        auditLogger.record(
            action = AuditAction.SNEAK,
            details = mapOf("enabled" to enabled.toString()),
        )
    }

    /**
     * Enables or disables sprinting. Sprinting is ignored while sneaking (vanilla rule).
     */
    fun sprint(enabled: Boolean = true) {
        val effective = enabled && !physicsState.sneaking
        physicsState = physicsState.copy(sprinting = effective)
        gateway.sendAction("SPRINT", effective.toString())
        auditLogger.record(
            action = AuditAction.SPRINT,
            details = mapOf(
                "requested" to enabled.toString(),
                "effective" to effective.toString(),
            ),
        )
    }

    /**
     * Updates the bot's own look orientation, normalized to vanilla yaw/pitch bounds.
     */
    fun lookAt(yaw: Float, pitch: Float) {
        val normalizedYaw = Movement.normalizeYaw(yaw)
        val clampedPitch = Movement.clampPitch(pitch)
        val previous = location
        physicsState = physicsState.copy(yaw = normalizedYaw, pitch = clampedPitch)
        if (isConnected) {
            gateway.sendPosition(
                x = physicsState.x,
                y = physicsState.y,
                z = physicsState.z,
                yaw = physicsState.yaw,
                pitch = physicsState.pitch,
                onGround = physicsState.onGround,
            )
        }
        auditLogger.record(
            action = AuditAction.LOOK_AT,
            details = mapOf(
                "yaw" to normalizedYaw.toString(),
                "pitch" to clampedPitch.toString(),
            ),
        )
        emit(Event.LocationChanged(previous = previous, current = location))
    }

    /**
     * Performs a vanilla melee swing along the current look vector, gated by attack cooldown.
     */
    fun attack(): Boolean {
        if (!isConnected) return false
        val limit = rateLimiter.tryAttack()
        if (!limit.allowed) {
            auditLogger.record(
                action = AuditAction.RATE_LIMITED,
                details = mapOf(
                    "blockedAction" to AuditAction.ATTACK.name,
                    "retryAfterTicks" to limit.retryAfterTicks.toString(),
                ),
                rule = CivMcRule.VANILLA_TIMING,
            )
            return false
        }

        gateway.sendAction("ATTACK", "reach=${PhysicsEngine.ATTACK_REACH}")
        auditLogger.record(
            action = AuditAction.ATTACK,
            details = mapOf(
                "slot" to currentSelectedSlot.toString(),
                "maxReach" to PhysicsEngine.ATTACK_REACH.toString(),
            ),
        )
        return true
    }

    /**
     * Uses the item in [hand], gated by the vanilla 1/tick interaction rate limit.
     */
    fun useHand(hand: Hand = Hand.MAIN_HAND): Boolean {
        if (!isConnected) return false
        val limit = rateLimiter.tryInteract()
        if (!limit.allowed) {
            auditLogger.record(
                action = AuditAction.RATE_LIMITED,
                details = mapOf(
                    "blockedAction" to AuditAction.USE_HAND.name,
                    "retryAfterTicks" to limit.retryAfterTicks.toString(),
                ),
                rule = CivMcRule.VANILLA_TIMING,
            )
            return false
        }

        gateway.sendAction("USE_HAND", hand.name)
        auditLogger.record(
            action = AuditAction.USE_HAND,
            details = mapOf(
                "hand" to hand.name,
                "maxReach" to PhysicsEngine.INTERACT_REACH.toString(),
            ),
        )
        return true
    }

    /**
     * Begins digging along the current look direction on [face], gated by vanilla block break timing.
     */
    fun startDigging(face: BlockFace = BlockFace.NORTH): Boolean {
        if (!isConnected) return false
        val limit = rateLimiter.tryBreakBlock()
        if (!limit.allowed) {
            auditLogger.record(
                action = AuditAction.RATE_LIMITED,
                details = mapOf(
                    "blockedAction" to AuditAction.START_DIGGING.name,
                    "retryAfterTicks" to limit.retryAfterTicks.toString(),
                ),
                rule = CivMcRule.VANILLA_TIMING,
            )
            return false
        }

        isDigging = true
        gateway.sendAction("START_DIGGING", face.name)
        auditLogger.record(
            action = AuditAction.START_DIGGING,
            details = mapOf(
                "face" to face.name,
                "maxReach" to PhysicsEngine.INTERACT_REACH.toString(),
            ),
        )
        return true
    }

    /**
     * Stops an in-progress digging action.
     */
    fun stopDigging(): Boolean {
        if (!isConnected) return false
        val wasDigging = isDigging
        isDigging = false
        gateway.sendAction("STOP_DIGGING", wasDigging.toString())
        auditLogger.record(
            action = AuditAction.STOP_DIGGING,
            details = mapOf("wasDigging" to wasDigging.toString()),
        )
        return wasDigging
    }

    /**
     * Places a block from [hand] against [face] along the current look ray, gated by 1/tick interaction timing.
     */
    fun placeBlock(face: BlockFace = BlockFace.UP, hand: Hand = Hand.MAIN_HAND): Boolean {
        if (!isConnected) return false
        val limit = rateLimiter.tryInteract()
        if (!limit.allowed) {
            auditLogger.record(
                action = AuditAction.RATE_LIMITED,
                details = mapOf(
                    "blockedAction" to AuditAction.PLACE_BLOCK.name,
                    "retryAfterTicks" to limit.retryAfterTicks.toString(),
                ),
                rule = CivMcRule.VANILLA_TIMING,
            )
            return false
        }

        gateway.sendAction("PLACE_BLOCK", "${face.name}:${hand.name}")
        auditLogger.record(
            action = AuditAction.PLACE_BLOCK,
            details = mapOf(
                "face" to face.name,
                "hand" to hand.name,
                "maxReach" to PhysicsEngine.INTERACT_REACH.toString(),
            ),
        )
        return true
    }

    /**
     * Selects a hotbar slot (`0..8`).
     */
    fun selectSlot(slot: Int) {
        require(slot in 0 until ReadOnlyInventory.HOTBAR_SIZE) {
            "Hotbar slot must be in 0..${ReadOnlyInventory.HOTBAR_SIZE - 1}, was $slot"
        }
        currentSelectedSlot = slot
        if (isConnected) {
            gateway.sendAction("SELECT_SLOT", slot.toString())
        }
        auditLogger.record(
            action = AuditAction.SELECT_SLOT,
            details = mapOf("slot" to slot.toString()),
        )
    }

    /**
     * Swaps the currently selected hotbar slot with the offhand slot, gated by 1/tick interaction timing.
     */
    fun swapHands(): Boolean {
        if (!isConnected) return false
        val limit = rateLimiter.tryInteract()
        if (!limit.allowed) {
            auditLogger.record(
                action = AuditAction.RATE_LIMITED,
                details = mapOf(
                    "blockedAction" to AuditAction.SWAP_HANDS.name,
                    "retryAfterTicks" to limit.retryAfterTicks.toString(),
                ),
                rule = CivMcRule.VANILLA_TIMING,
            )
            return false
        }

        val previousMain = currentInventory[currentSelectedSlot]
        val previousOff = currentInventory.offHand
        currentInventory = currentInventory.withSwappedSlots(
            currentSelectedSlot,
            ReadOnlyInventory.OFF_HAND_SLOT,
        )
        gateway.sendAction("SWAP_HANDS", currentSelectedSlot.toString())
        auditLogger.record(
            action = AuditAction.SWAP_HANDS,
            details = mapOf("slot" to currentSelectedSlot.toString()),
        )
        emit(
            Event.InventoryChanged(
                slot = currentSelectedSlot,
                previous = previousMain,
                current = currentInventory[currentSelectedSlot],
            ),
        )
        emit(
            Event.InventoryChanged(
                slot = ReadOnlyInventory.OFF_HAND_SLOT,
                previous = previousOff,
                current = currentInventory.offHand,
            ),
        )
        return true
    }

    /**
     * Sends a chat message, enforcing vanilla length and anti-spam rate limits.
     */
    fun chat(message: String): Boolean {
        require(message.isNotBlank()) { "Chat message must not be blank" }
        require(message.length <= MAX_CHAT_LENGTH) {
            "Chat message exceeds vanilla limit of $MAX_CHAT_LENGTH characters"
        }
        if (!isConnected) return false

        val limit = rateLimiter.tryChat()
        if (!limit.allowed) {
            auditLogger.record(
                action = AuditAction.RATE_LIMITED,
                details = mapOf(
                    "blockedAction" to AuditAction.CHAT.name,
                    "retryAfterTicks" to limit.retryAfterTicks.toString(),
                ),
                rule = CivMcRule.NO_CHAT_SPAM,
            )
            return false
        }

        gateway.sendChat(message)
        auditLogger.record(
            action = AuditAction.CHAT,
            details = mapOf("message" to message),
        )
        return true
    }

    /**
     * Executes a slash command, enforcing vanilla length and anti-spam rate limits.
     */
    fun command(cmd: String): Boolean {
        val normalized = cmd.trim().removePrefix("/")
        require(normalized.isNotBlank()) { "Command must not be blank" }
        require(normalized.length <= MAX_CHAT_LENGTH) {
            "Command exceeds vanilla limit of $MAX_CHAT_LENGTH characters"
        }
        if (!isConnected) return false

        val limit = rateLimiter.tryChat()
        if (!limit.allowed) {
            auditLogger.record(
                action = AuditAction.RATE_LIMITED,
                details = mapOf(
                    "blockedAction" to AuditAction.COMMAND.name,
                    "retryAfterTicks" to limit.retryAfterTicks.toString(),
                ),
                rule = CivMcRule.NO_CHAT_SPAM,
            )
            return false
        }

        gateway.sendCommand(normalized)
        auditLogger.record(
            action = AuditAction.COMMAND,
            details = mapOf("command" to normalized),
        )
        return true
    }

    /**
     * Registers a persistent listener for [event]. Returns an unsubscribe callback.
     */
    fun on(event: EventType, handler: (Event) -> Unit): () -> Unit {
        val entry = ListenerEntry(handler = handler, once = false)
        val bucket = listeners.computeIfAbsent(event) { CopyOnWriteArrayList() }
        bucket.add(entry)
        return { bucket.remove(entry) }
    }

    /**
     * Registers a one-shot listener for [event]. Returns an unsubscribe callback.
     */
    fun once(event: EventType, handler: (Event) -> Unit): () -> Unit {
        val entry = ListenerEntry(handler = handler, once = true)
        val bucket = listeners.computeIfAbsent(event) { CopyOnWriteArrayList() }
        bucket.add(entry)
        return { bucket.remove(entry) }
    }

    /**
     * Suspends for [ticks] game ticks, advancing physics, rate-limiter timing,
     * and emitting [Event.Tick] on each tick.
     */
    suspend fun waitForTicks(ticks: Int) {
        require(ticks >= 0) { "ticks must be non-negative" }
        repeat(ticks) {
            advanceSingleTick(
                MovementInput(
                    yaw = physicsState.yaw,
                    sneak = physicsState.sneaking,
                    sprint = physicsState.sprinting,
                ),
            )
            waitTickInterval()
        }
    }

    private fun advanceSingleTick(input: MovementInput) {
        val (incomingChats, serverSync) = gateway.pollPermittedUpdates()
        val feedback = serverSync?.let {
            ServerPositionFeedback(x = it.x, y = it.y, z = it.z)
        }

        val previousLocation = location
        physicsState = physicsEngine.step(
            state = physicsState,
            input = input,
            serverFeedback = feedback,
        )
        val currentLocation = location

        if (isConnected) {
            gateway.sendPosition(
                x = physicsState.x,
                y = physicsState.y,
                z = physicsState.z,
                yaw = physicsState.yaw,
                pitch = physicsState.pitch,
                onGround = physicsState.onGround,
            )
        }

        rateLimiter.advanceTick(1L)
        tickCounter++

        if (currentLocation != previousLocation) {
            emit(Event.LocationChanged(previous = previousLocation, current = currentLocation))
        }
        for (chatMsg in incomingChats) {
            emit(
                Event.Chat(
                    sender = chatMsg.sender,
                    message = chatMsg.message,
                    isSystem = chatMsg.isSystem,
                ),
            )
        }
        emit(Event.Tick(tickNumber = tickCounter))
    }

    private suspend fun waitTickInterval() {
        if (config.tickDurationMs > 0L) {
            delay(config.tickDurationMs)
        } else {
            yield()
        }
    }

    private fun emit(event: Event) {
        val bucket = listeners[event.type] ?: return
        for (entry in bucket) {
            if (entry.once) {
                bucket.remove(entry)
            }
            entry.handler(event)
        }
    }

    companion object {
        const val DEFAULT_MAX_HEALTH: Float = 20f
        const val DEFAULT_MAX_HUNGER: Int = 20
        const val DEFAULT_WALK_TIMEOUT_TICKS: Int = 600
        const val MAX_CHAT_LENGTH: Int = 256
    }
}
