package mc.rosegold.headless

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import mc.rosegold.headless.audit.AuditLogger

/**
 * Public read-only view of the bot's append-only CivMC compliance audit log.
 */
class AuditLog internal constructor(
    private val logger: AuditLogger,
) {
    /**
     * Public serializable representation of a single recorded action.
     */
    @Serializable
    data class Entry(
        val timestampMs: Long,
        val action: String,
        val details: Map<String, String> = emptyMap(),
        val civmcRule: String,
    )

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * Returns an immutable list of all audited bot actions in chronological order.
     */
    fun entries(): List<Entry> =
        logger.entries().map { record ->
            Entry(
                timestampMs = record.timestampMs,
                action = record.action,
                details = record.details,
                civmcRule = record.civmcRule,
            )
        }

    /**
     * Returns all audited entries matching the given [action] name.
     */
    fun entriesByAction(action: String): List<Entry> =
        entries().filter { it.action == action }

    /**
     * Total number of audited entries.
     */
    fun size(): Int = logger.count()

    /**
     * Exports all recorded entries as formatted JSON.
     */
    fun exportJson(): String =
        json.encodeToString(ListSerializer(Entry.serializer()), entries())
}
