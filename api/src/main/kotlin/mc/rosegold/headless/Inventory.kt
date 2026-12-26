package mc.rosegold.headless

/**
 * Immutable read-only view of an item stack in the bot's own inventory.
 */
data class ItemStack(
    val itemId: String,
    val count: Int,
    val displayName: String? = null,
    val durability: Int? = null,
    val maxDurability: Int? = null,
) {
    init {
        require(itemId.isNotBlank()) { "itemId must not be blank" }
        require(count >= 0) { "count must be non-negative" }
    }

    val isEmpty: Boolean
        get() = count <= 0 || itemId == AIR_ITEM_ID

    companion object {
        const val AIR_ITEM_ID: String = "minecraft:air"
        val EMPTY = ItemStack(itemId = AIR_ITEM_ID, count = 0)
    }
}

/**
 * Read-only view of the bot's own 41-slot player inventory:
 * - Slots `0..8`: hotbar
 * - Slots `9..35`: main inventory
 * - Slots `36..39`: armor
 * - Slot `40`: offhand
 */
class ReadOnlyInventory(
    initialSlots: List<ItemStack> = List(DEFAULT_SIZE) { ItemStack.EMPTY },
) {
    private val backingSlots: List<ItemStack> =
        if (initialSlots.size >= DEFAULT_SIZE) {
            initialSlots.toList()
        } else {
            initialSlots + List(DEFAULT_SIZE - initialSlots.size) { ItemStack.EMPTY }
        }

    val size: Int
        get() = backingSlots.size

    val slots: List<ItemStack>
        get() = backingSlots.toList()

    val hotbar: List<ItemStack>
        get() = backingSlots.subList(0, HOTBAR_SIZE).toList()

    val mainInventory: List<ItemStack>
        get() = backingSlots.subList(HOTBAR_SIZE, ARMOR_START).toList()

    val armor: List<ItemStack>
        get() = backingSlots.subList(ARMOR_START, OFF_HAND_SLOT).toList()

    val offHand: ItemStack
        get() = backingSlots[OFF_HAND_SLOT]

    operator fun get(slot: Int): ItemStack {
        require(slot in backingSlots.indices) { "Inventory slot out of bounds: $slot" }
        return backingSlots[slot]
    }

    fun countOf(itemId: String): Int =
        backingSlots.filter { !it.isEmpty && it.itemId == itemId }.sumOf { it.count }

    fun findFirst(itemId: String): Int? =
        backingSlots.indexOfFirst { !it.isEmpty && it.itemId == itemId }.takeIf { it >= 0 }

    fun findHotbarSlot(itemId: String): Int? =
        (0 until HOTBAR_SIZE).firstOrNull { !backingSlots[it].isEmpty && backingSlots[it].itemId == itemId }

    fun contains(itemId: String, minCount: Int = 1): Boolean = countOf(itemId) >= minCount

    fun isEmpty(): Boolean = backingSlots.all { it.isEmpty }

    internal fun withSwappedSlots(slotA: Int, slotB: Int): ReadOnlyInventory {
        val mutable = backingSlots.toMutableList()
        val temp = mutable[slotA]
        mutable[slotA] = mutable[slotB]
        mutable[slotB] = temp
        return ReadOnlyInventory(mutable)
    }

    internal fun withSlot(slot: Int, stack: ItemStack): ReadOnlyInventory {
        val mutable = backingSlots.toMutableList()
        mutable[slot] = stack
        return ReadOnlyInventory(mutable)
    }

    companion object {
        const val HOTBAR_SIZE: Int = 9
        const val ARMOR_START: Int = 36
        const val OFF_HAND_SLOT: Int = 40
        const val DEFAULT_SIZE: Int = 41

        fun empty(): ReadOnlyInventory = ReadOnlyInventory()
    }
}
