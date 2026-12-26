# Architecture: rosegold-headless

A headless Minecraft bot framework with built-in CivMC compliance, written in Kotlin.

## Overview

```
┌─────────────────────────────────────────────────────┐
│                   User Script (Kotlin DSL)           │
├─────────────────────────────────────────────────────┤
│              Compliance Facade (this project)        │
│  ┌──────────┐ ┌──────────┐ ┌──────────┐ ┌────────┐ │
│  │Permitted │ │ Movement │ │ Action   │ │ Audit  │ │
│  │Observa-  │ │ & Path-  │ │ Rate     │ │ Logger │ │
│  │tions API │ │ finding  │ │ Limiter  │ │        │ │
│  └──────────┘ └──────────┘ └──────────┘ └────────┘ │
├─────────────────────────────────────────────────────┤
│              Protocol Layer (internal, sealed)        │
│  ┌──────────┐ ┌──────────┐ ┌──────────┐            │
│  │ Packet   │ │ Physics  │ │ Auth     │            │
│  │ Codec    │ │ Engine   │ │ (MS)     │            │
│  └──────────┘ └──────────┘ └──────────┘            │
├─────────────────────────────────────────────────────┤
│                    TCP/Minecraft Protocol             │
└─────────────────────────────────────────────────────┘
```

## Module Breakdown

### 1. Protocol Layer (`protocol/`)
Internal, not exposed to scripts. Handles:
- Minecraft protocol encoding/decoding (1.21.x)
- TCP connection management
- Microsoft authentication (device code flow)
- Packet serialization/deserialization

### 2. Physics Engine (`physics/`)
Internal. Enforces vanilla behavior:
- Gravity, collision detection
- Movement speed limits (walking, sprinting, sneaking, swimming)
- Reach distance enforcement (3.0 blocks attack, 4.5 blocks interact)
- Jump physics, fall damage tracking
- Water/lava movement

### 3. Compliance Facade (`api/`)
The only public API. This is what scripts import.

#### 3.1 Bot class
```kotlin
class Bot(host: String = "play.civmc.net", port: Int = 25565) {
    // Lifecycle
    fun connect()
    fun disconnect(reason: String = "Bot disconnecting")
    val isConnected: Boolean

    // Permitted observations (CivMC L68)
    val inventory: ReadOnlyInventory
    val selectedSlot: Int
    val location: Location        // own x, y, z
    val health: Float
    val hunger: Int
    val effects: List<PotionEffect>
    val experienceLevel: Int
    val bossBar: BossBarState?
    val tabList: List<TabEntry>
    val riding: MountInfo?        // direct mount only (L73)

    // Movement (vanilla physics, L62)
    fun walkTo(x: Double, z: Double, timeoutTicks: Int = 200): Boolean
    fun jump()
    fun sneak(sneaking: Boolean)
    fun sprint(sprinting: Boolean)
    fun lookAt(yaw: Float, pitch: Float)

    // Actions (rate-limited to vanilla, L44-45)
    fun attack()                  // vanilla cooldown enforced
    fun useHand()
    fun startDigging(target: BlockPos, face: BlockFace)
    fun stopDigging()
    fun placeBlock(against: BlockPos, face: BlockFace)
    fun selectSlot(slot: Int)
    fun swapHands()

    // Chat (audited, L67)
    fun chat(message: String)
    fun command(command: String)   // sends as /command

    // Events
    fun on(event: EventType, handler: (Event) -> Unit)
    fun once(event: EventType, handler: (Event) -> Unit)
    fun waitForTicks(ticks: Int)

    // Audit
    val auditLog: AuditLog        // read-only access to action history
}
```

#### 3.2 What is NOT on the Bot class
- No `world`, `blocks`, `entities`, `chunks` — environmental data (L69)
- No `blockAt(pos)` — block queries (L69)
- No `nearbyEntities()` — entity queries (L69)
- No `setPosition()` / `teleport()` — no physics bypass (L62)
- No raw packet access — prevents circumvention
- No `gamemode` getter — not in permitted list (L68)

#### 3.3 Events (permitted only)
```kotlin
enum class EventType {
    TICK,
    CHAT_MESSAGE,         // server-sent only (L67)
    HEALTH_CHANGED,
    HUNGER_CHANGED,
    EXPERIENCE_CHANGED,
    DIED,
    PLAYER_JOINED,        // tab list events (L68)
    PLAYER_LEFT,
    BOSS_BAR_UPDATED,
    KICKED,
    INVENTORY_CHANGED,
    CONTAINER_OPENED,
    SLOT_CHANGED,
}
```

### 4. Movement / Walk-To (`movement/`)
Blind pathfinding implementation:

```kotlin
class BlindNavigator(private val bot: Bot) {
    // Walk toward target using only own position + collision feedback
    fun walkTo(target: Vec2d, timeoutTicks: Int): NavigationResult

    // Internal: handles stuck detection, jumping, falling
    private fun step(direction: Vec2d): StepResult
    private fun isStuck(): Boolean
    private fun tryJump(): Boolean
}

enum class NavigationResult {
    ARRIVED,          // within tolerance of target
    STUCK,            // couldn't make progress
    TIMEOUT,          // exceeded tick limit
    DISCONNECTED      // lost connection
}
```

Walk-to strategy:
1. Calculate direction vector from current position to target
2. Apply movement input in that direction
3. Each tick, check if position changed meaningfully
4. If stuck for N ticks, try jumping
5. If still stuck after jumping, report STUCK
6. Arrival when within configurable tolerance (default 0.5 blocks)

### 5. Audit Logger (`audit/`)
Records all bot actions for compliance review:

```kotlin
class AuditLog {
    // Logged automatically by the facade
    data class Entry(
        val timestamp: Instant,
        val action: String,
        val details: Map<String, Any>,
        val rule: String?          // which CivMC rule this relates to
    )

    fun entries(): List<Entry>
    fun entriesSince(time: Instant): List<Entry>
    fun exportJson(path: Path)
}
```

Logged actions:
- All chat sent (L22-24 compliance)
- All attacks (L77 combat monitoring)
- All movement commands
- Authentication events (L55 account tracking)
- Connection/disconnection
- Inventory interactions

### 6. Rate Limiter (`ratelimit/`)
Enforces vanilla timing:

| Action | Vanilla Limit | Enforcement |
|--------|---------------|-------------|
| Attack | Attack speed attribute cooldown | Queued, delayed to cooldown |
| Mining | Server-calculated break time | Hold duration enforced |
| Block place | 1 per tick | Tick-gated |
| Item use | 1 per tick | Tick-gated |
| Chat | 1 per tick (server enforces) | Client-side queue |
| Movement | Vanilla speed per tick | Physics engine caps |

## JsMacros Integration (Future)

A JsMacrosCE extension that wraps the same compliance rules:

```
┌────────────────────────────────────┐
│  JsMacros Script (JavaScript)      │
├────────────────────────────────────┤
│  CivMC Compliance Extension        │
│  (JsMacrosCE BaseLibrary)          │
│  - Wraps Player/World access       │
│  - Blocks forbidden API calls      │
│  - Logs actions for audit          │
├────────────────────────────────────┤
│  JsMacrosCE Runtime                │
│  (GraalVM + Minecraft Client)      │
└────────────────────────────────────┘
```

The JsMacros extension would:
1. Provide a `CivBot` library global that mirrors the headless Bot API
2. Intercept and block World/Entity API calls
3. Rate-limit actions to vanilla timing
4. Log all actions for audit

This is a separate deliverable from the headless bot and will ship as a
JsMacrosCE extension JAR on Modrinth.

## Build & Distribution

- **Language:** Kotlin (JVM 21)
- **Build:** Gradle with Kotlin DSL
- **License:** MIT
- **Distribution:** Modrinth (when ready), GitHub Releases
- **Repo:** grepsedawk/rosegold-headless

## Project Structure

```
rosegold-headless/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle/
│   └── libs.versions.toml
├── docs/
│   ├── civmc-rules-mapping.md
│   └── architecture.md
├── api/
│   └── src/main/kotlin/mc/rosegold/headless/
│       ├── Bot.kt                    # Main compliance facade
│       ├── Location.kt
│       ├── Inventory.kt
│       ├── Events.kt
│       └── AuditLog.kt
├── protocol/
│   └── src/main/kotlin/mc/rosegold/headless/protocol/
│       ├── Connection.kt
│       ├── PacketCodec.kt
│       └── Auth.kt
├── physics/
│   └── src/main/kotlin/mc/rosegold/headless/physics/
│       ├── PhysicsEngine.kt
│       ├── Collision.kt
│       └── Movement.kt
├── movement/
│   └── src/main/kotlin/mc/rosegold/headless/movement/
│       └── BlindNavigator.kt
└── audit/
    └── src/main/kotlin/mc/rosegold/headless/audit/
        ├── AuditLogger.kt
        └── RateLimiter.kt
```
