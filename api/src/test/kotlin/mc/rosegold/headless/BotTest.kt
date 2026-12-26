package mc.rosegold.headless

import kotlin.reflect.KVisibility
import kotlin.reflect.full.memberFunctions
import kotlin.reflect.full.memberProperties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class BotTest {
    @Test
    fun `reflection verifies forbidden APIs do not exist on Bot`() {
        val publicProperties = Bot::class.memberProperties
            .filter { it.visibility == KVisibility.PUBLIC }
        val publicFunctions = Bot::class.memberFunctions
            .filter { it.visibility == KVisibility.PUBLIC }

        val publicNames = (publicProperties.map { it.name } + publicFunctions.map { it.name })
            .map { it.lowercase() }
        val publicReturnTypes = (publicProperties.map { it.returnType.toString() } +
            publicFunctions.map { it.returnType.toString() })
            .map { it.lowercase() }

        val forbiddenSubstrings = listOf(
            "world",
            "chunk",
            "entity",
            "entities",
            "getblock",
            "blockat",
            "blocks",
            "teleport",
            "setposition",
            "noclip",
            "fly",
            "packet",
            "socket",
            "connection",
            "gateway",
            "auth",
            "xray",
            "radar",
            "nearby",
        )

        for (forbidden in forbiddenSubstrings) {
            val matchingNames = publicNames.filter { it.contains(forbidden) }
            assertTrue(
                matchingNames.isEmpty(),
                "Bot must not expose forbidden API containing '$forbidden', found: $matchingNames",
            )
            val matchingTypes = publicReturnTypes.filter { it.contains(forbidden) }
            assertTrue(
                matchingTypes.isEmpty(),
                "Bot must not return forbidden type containing '$forbidden', found: $matchingTypes",
            )
        }
    }

    @Test
    fun `reflection verifies required CivMC permitted members exist on Bot`() {
        val publicPropNames = Bot::class.memberProperties
            .filter { it.visibility == KVisibility.PUBLIC }
            .map { it.name }
            .toSet()
        val publicFuncNames = Bot::class.memberFunctions
            .filter { it.visibility == KVisibility.PUBLIC }
            .map { it.name }
            .toSet()

        val expectedProperties = setOf(
            "isConnected",
            "inventory",
            "selectedSlot",
            "location",
            "health",
            "hunger",
            "experienceLevel",
            "effects",
            "bossBar",
            "tabList",
            "riding",
            "auditLog",
        )
        for (prop in expectedProperties) {
            assertTrue(prop in publicPropNames, "Missing required public property '$prop' on Bot")
        }

        val expectedFunctions = setOf(
            "connect",
            "disconnect",
            "walkTo",
            "jump",
            "sneak",
            "sprint",
            "lookAt",
            "attack",
            "useHand",
            "startDigging",
            "stopDigging",
            "placeBlock",
            "selectSlot",
            "swapHands",
            "chat",
            "command",
            "on",
            "once",
            "waitForTicks",
        )
        for (func in expectedFunctions) {
            assertTrue(func in publicFuncNames, "Missing required public function '$func' on Bot")
        }
    }

    @Test
    fun `bot lifecycle navigation rate limits events and audit log work end to end`() = runTest {
        val bot = Bot(BotConfig(host = "play.civmc.net", port = 25565, username = "Rosegold", tickDurationMs = 0L))
        val events = mutableListOf<EventType>()
        var onceCount = 0

        bot.on(EventType.CONNECTED) { events.add(it.type) }
        bot.once(EventType.TICK) { onceCount++ }

        assertFalse(bot.isConnected)
        assertTrue(bot.connect())
        assertTrue(bot.isConnected)
        assertEquals(listOf(EventType.CONNECTED), events)

        // Blind navigation walks toward target using vanilla physics.
        val navResult = bot.walkTo(0.0, 2.0, timeoutTicks = 100)
        assertEquals(NavigationResult.ARRIVED, navResult)
        assertTrue(bot.location.horizontalDistanceTo(0.0, 2.0) <= 0.5)
        assertEquals(1, onceCount, "once() handler should fire exactly once")

        // Rate-limited attack & interaction enforcement.
        assertTrue(bot.attack())
        assertFalse(bot.attack(), "Second attack on same tick must be rate-limited")

        assertTrue(bot.useHand())
        assertFalse(bot.placeBlock(), "Second interaction on same tick must be rate-limited")

        bot.waitForTicks(1)
        assertTrue(bot.placeBlock(), "Interaction allowed on next tick")

        // Chat rate limit enforcement.
        assertTrue(bot.chat("hello world"))
        assertFalse(bot.command("/help"), "Command within chat interval must be rate-limited")

        bot.waitForTicks(20)
        assertTrue(bot.command("/help"))

        // Slot selection, digging, look, stance, and disconnect.
        bot.selectSlot(3)
        assertEquals(3, bot.selectedSlot)
        bot.lookAt(450f, 120f)
        assertEquals(90f, bot.location.yaw)
        assertEquals(90f, bot.location.pitch)
        bot.sneak(true)
        bot.sprint(true)
        assertTrue(bot.startDigging())
        assertTrue(bot.stopDigging())
        bot.disconnect()
        assertFalse(bot.isConnected)

        // Audit log recorded actions and rate-limit denials and exports JSON.
        val entries = bot.auditLog.entries()
        assertTrue(entries.any { it.action == "CONNECT" })
        assertTrue(entries.any { it.action == "WALK_TO" })
        assertTrue(entries.any { it.action == "ATTACK" })
        assertTrue(entries.any { it.action == "RATE_LIMITED" })
        assertTrue(entries.any { it.action == "DISCONNECT" })
        val exportedJson = bot.auditLog.exportJson()
        assertTrue(exportedJson.contains("CIVMC-"))
    }
}
