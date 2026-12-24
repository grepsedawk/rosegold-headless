package mc.rosegold.headless.audit

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * CivMC compliance rules enforced and audited across the framework.
 */
enum class CivMcRule(val code: String, val description: String) {
    SESSION_LIFECYCLE(
        code = "CIVMC-SESSION",
        description = "Authorized single-account session lifecycle without protocol bypass.",
    ),
    NO_WORLD_ACCESS(
        code = "CIVMC-NO-WORLD",
        description = "Navigation and actions operate without reading world, chunk, block, or entity data.",
    ),
    VANILLA_PHYSICS(
        code = "CIVMC-PHYSICS",
        description = "Movement obeys vanilla gravity, jump velocity, and horizontal speed caps.",
    ),
    VANILLA_REACH(
        code = "CIVMC-REACH",
        description = "Combat and interactions obey vanilla attack (3.0) and interact (4.5) reach limits.",
    ),
    VANILLA_TIMING(
        code = "CIVMC-TIMING",
        description = "Actions obey vanilla tick cooldowns and interaction rate limits.",
    ),
    VANILLA_INVENTORY(
        code = "CIVMC-INVENTORY",
        description = "Inventory operations are restricted to vanilla hotbar selection and offhand swap.",
    ),
    NO_CHAT_SPAM(
        code = "CIVMC-CHAT",
        description = "Chat and commands are rate-limited to prevent spam.",
    ),
    AUDIT_TRANSPARENCY(
        code = "CIVMC-AUDIT",
        description = "Every bot action and rate-limit denial is immutably recorded.",
    ),
}

/**
 * Action categories recorded by [AuditLogger].
 */
enum class AuditAction(val defaultRule: CivMcRule) {
    CONNECT(CivMcRule.SESSION_LIFECYCLE),
    DISCONNECT(CivMcRule.SESSION_LIFECYCLE),
    WALK_TO(CivMcRule.NO_WORLD_ACCESS),
    JUMP(CivMcRule.VANILLA_PHYSICS),
    SNEAK(CivMcRule.VANILLA_PHYSICS),
    SPRINT(CivMcRule.VANILLA_PHYSICS),
    LOOK_AT(CivMcRule.VANILLA_PHYSICS),
    ATTACK(CivMcRule.VANILLA_REACH),
    USE_HAND(CivMcRule.VANILLA_REACH),
    START_DIGGING(CivMcRule.VANILLA_REACH),
    STOP_DIGGING(CivMcRule.VANILLA_TIMING),
    PLACE_BLOCK(CivMcRule.VANILLA_REACH),
    SELECT_SLOT(CivMcRule.VANILLA_INVENTORY),
    SWAP_HANDS(CivMcRule.VANILLA_INVENTORY),
    CHAT(CivMcRule.NO_CHAT_SPAM),
    COMMAND(CivMcRule.NO_CHAT_SPAM),
    RATE_LIMITED(CivMcRule.VANILLA_TIMING),
}

/**
 * Immutable audit record for a single bot action or compliance event.
 */
@Serializable
data class AuditRecord(
    val timestampMs: Long,
    val action: String,
    val details: Map<String, String> = emptyMap(),
    val civmcRule: String,
)

/**
 * Append-only, thread-safe audit logger recording all bot actions with
 * timestamp, action type, details, and the associated CivMC compliance rule.
 */
class AuditLogger(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val records = CopyOnWriteArrayList<AuditRecord>()

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    /**
     * Appends an action entry to the audit log.
     */
    fun record(
        action: AuditAction,
        details: Map<String, String> = emptyMap(),
        rule: CivMcRule = action.defaultRule,
    ): AuditRecord {
        val entry = AuditRecord(
            timestampMs = clock(),
            action = action.name,
            details = details.toMap(),
            civmcRule = rule.code,
        )
        records.add(entry)
        return entry
    }

    /**
     * Returns an immutable snapshot of all recorded audit entries in chronological order.
     */
    fun entries(): List<AuditRecord> = records.toList()

    /**
     * Returns all entries matching [action].
     */
    fun entriesByAction(action: AuditAction): List<AuditRecord> =
        records.filter { it.action == action.name }

    /**
     * Returns all entries associated with [rule].
     */
    fun entriesByRule(rule: CivMcRule): List<AuditRecord> =
        records.filter { it.civmcRule == rule.code }

    /**
     * Total number of recorded audit entries.
     */
    fun count(): Int = records.size

    /**
     * Serializes the entire audit log to formatted JSON.
     */
    fun exportJson(): String =
        json.encodeToString(ListSerializer(AuditRecord.serializer()), entries())
}
