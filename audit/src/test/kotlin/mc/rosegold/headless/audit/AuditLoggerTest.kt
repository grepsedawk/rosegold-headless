package mc.rosegold.headless.audit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

class AuditLoggerTest {
    @Test
    fun `records actions with timestamp action type details and CivMC rule`() {
        var now = 1_700_000_000_000L
        val logger = AuditLogger(clock = { now })

        val connectRecord = logger.record(
            action = AuditAction.CONNECT,
            details = mapOf("host" to "play.civmc.net", "port" to "25565"),
        )
        now += 500L
        val attackRecord = logger.record(
            action = AuditAction.ATTACK,
            details = mapOf("maxReach" to "3.0"),
        )

        assertEquals(2, logger.count())
        assertEquals(1_700_000_000_000L, connectRecord.timestampMs)
        assertEquals("CONNECT", connectRecord.action)
        assertEquals(CivMcRule.SESSION_LIFECYCLE.code, connectRecord.civmcRule)
        assertEquals("play.civmc.net", connectRecord.details["host"])

        assertEquals(1_700_000_000_500L, attackRecord.timestampMs)
        assertEquals(CivMcRule.VANILLA_REACH.code, attackRecord.civmcRule)
    }

    @Test
    fun `supports filtering by action and CivMC rule`() {
        val logger = AuditLogger(clock = { 42L })

        logger.record(AuditAction.JUMP)
        logger.record(AuditAction.CHAT, mapOf("message" to "hello"))
        logger.record(AuditAction.JUMP)
        logger.record(AuditAction.RATE_LIMITED, mapOf("blockedAction" to "ATTACK"))

        assertEquals(2, logger.entriesByAction(AuditAction.JUMP).size)
        assertEquals(1, logger.entriesByAction(AuditAction.CHAT).size)
        assertEquals(2, logger.entriesByRule(CivMcRule.VANILLA_PHYSICS).size)
        assertEquals(1, logger.entriesByRule(CivMcRule.NO_CHAT_SPAM).size)
    }

    @Test
    fun `exports valid JSON that deserializes back into AuditRecords`() {
        val logger = AuditLogger(clock = { 123456L })
        logger.record(
            action = AuditAction.WALK_TO,
            details = mapOf("targetX" to "10.0", "targetZ" to "-5.0"),
        )
        logger.record(
            action = AuditAction.PLACE_BLOCK,
            details = mapOf("face" to "UP"),
        )

        val jsonText = logger.exportJson()
        assertTrue(jsonText.contains("WALK_TO"))
        assertTrue(jsonText.contains(CivMcRule.NO_WORLD_ACCESS.code))

        val decoded = Json.decodeFromString(ListSerializer(AuditRecord.serializer()), jsonText)
        assertEquals(logger.entries(), decoded)
    }
}
