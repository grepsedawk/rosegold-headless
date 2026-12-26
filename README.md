# rosegold-headless

A headless Minecraft bot framework with built-in CivMC compliance, written in Kotlin.

The framework makes CivMC-legal bot behavior the default and easy path.
Illegal actions (reading world data, exceeding vanilla reach, bypassing physics)
are impossible through the public API — you'd have to deliberately circumvent
the facade to break the rules.

## What it does

- **API-level rule enforcement** — world/entity queries don't exist on the public API
- **Vanilla physics** — movement, reach, and timing match vanilla Minecraft
- **Audit logging** — every bot action is recorded for compliance review
- **Rate limiting** — attack cooldowns, mining speed, and interaction timing enforced
- **Blind pathfinding** — walk-to navigation using only own position and collision feedback
- **Permitted observations only** — inventory, health, hunger, XP, chat, tab list (CivMC L68)

## Quick start

```kotlin
import mc.rosegold.headless.Bot
import mc.rosegold.headless.EventType

fun main() {
    val bot = Bot("play.civmc.net")
    bot.connect()

    println("Connected as ${bot.username}")
    println("Position: ${bot.location}")
    println("Health: ${bot.health}")

    // Walk to coordinates (blind pathfinding, vanilla physics)
    val result = bot.walkTo(100.0, 200.0)
    println("Navigation: $result")

    // Listen for chat
    bot.on(EventType.CHAT_MESSAGE) { event ->
        println("Chat: ${event.message}")
    }

    // Mine (vanilla timing enforced)
    bot.selectSlot(0) // select pickaxe
    bot.startDigging(BlockPos(10, 64, 20), BlockFace.TOP)
    bot.waitForTicks(40) // server calculates actual break time
    bot.stopDigging()

    // Export audit log
    bot.auditLog.exportJson("audit.json")

    bot.disconnect()
}
```

## What you CAN'T do (by design)

```kotlin
// These don't exist on the Bot class:
bot.world           // ❌ No world access (CivMC L69)
bot.blockAt(pos)    // ❌ No block queries (CivMC L69)
bot.entities        // ❌ No entity queries (CivMC L69)
bot.teleport(pos)   // ❌ No physics bypass (CivMC L62)
bot.rawPacket(data) // ❌ No protocol access
```

## Documentation

- [CivMC Rules Mapping](docs/civmc-rules-mapping.md) — every CivMC rule mapped to code enforcement
- [Architecture](docs/architecture.md) — system design and module breakdown

## CivMC rule compliance

| Rule | Enforcement |
|------|-------------|
| No world/entity data (L69) | API — not exposed |
| Vanilla physics (L62) | API — physics engine enforces |
| No reach hacks (L44) | Rate — vanilla distances enforced |
| No fast break (L45) | Rate — vanilla timing enforced |
| Permitted observations (L68) | API — allowlist only |
| No combat assistance (L77) | Audit — logged, optional strict mode |
| Chat rules (L22-24) | Audit — all chat logged |

## Project status

This is a prototype / proof of concept. The compliance facade API, audit system,
and architecture are defined. Protocol implementation (actual Minecraft packet
handling) is stubbed — full protocol support is the next milestone.

## Building

```
./gradlew build
```

Requires JDK 21+.

## License

MIT — see [LICENSE](LICENSE).

Built by [0ttr](https://0ttr.com) for the Civ community.
