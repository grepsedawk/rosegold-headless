package mc.rosegold.headless

/**
 * Permitted CivMC observation event categories emitted by [Bot].
 * Intentionally excludes world, chunk, block-update, and entity-tracking events.
 */
enum class EventType {
    CONNECTED,
    DISCONNECTED,
    TICK,
    CHAT,
    HEALTH_CHANGED,
    HUNGER_CHANGED,
    LOCATION_CHANGED,
    INVENTORY_CHANGED,
    EFFECT_CHANGED,
    BOSS_BAR_CHANGED,
    TAB_LIST_CHANGED,
    MOUNT_CHANGED,
    DEATH,
    RESPAWN,
    KICKED,
}

/**
 * Sealed hierarchy of CivMC-permitted events emitted by [Bot].
 */
sealed class Event {
    abstract val type: EventType
    abstract val timestampMs: Long

    data class Connected(
        val host: String,
        val port: Int,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.CONNECTED
    }

    data class Disconnected(
        val reason: String,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.DISCONNECTED
    }

    data class Tick(
        val tickNumber: Long,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.TICK
    }

    data class Chat(
        val sender: String?,
        val message: String,
        val isSystem: Boolean = false,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.CHAT
    }

    data class HealthChanged(
        val previousHealth: Float,
        val newHealth: Float,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.HEALTH_CHANGED
    }

    data class HungerChanged(
        val previousHunger: Int,
        val newHunger: Int,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.HUNGER_CHANGED
    }

    data class LocationChanged(
        val previous: Location,
        val current: Location,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.LOCATION_CHANGED
    }

    data class InventoryChanged(
        val slot: Int,
        val previous: ItemStack,
        val current: ItemStack,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.INVENTORY_CHANGED
    }

    data class EffectChanged(
        val effects: List<PotionEffect>,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.EFFECT_CHANGED
    }

    data class BossBarChanged(
        val bossBar: BossBarState?,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.BOSS_BAR_CHANGED
    }

    data class TabListChanged(
        val entries: List<TabEntry>,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.TAB_LIST_CHANGED
    }

    data class MountChanged(
        val mount: MountInfo?,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.MOUNT_CHANGED
    }

    data class Death(
        val location: Location,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.DEATH
    }

    data class Respawn(
        val location: Location,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.RESPAWN
    }

    data class Kicked(
        val reason: String,
        override val timestampMs: Long = System.currentTimeMillis(),
    ) : Event() {
        override val type: EventType = EventType.KICKED
    }
}
