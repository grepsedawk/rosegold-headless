# CivMC Bot Rules → Enforceable Code Constraints

Source: CivMC official rules (snapshot 2026-03-20), cross-referenced with
RosegoldMC/civmc.cr bot-legality checklist (2026-10-14).

## Classification

Each rule is classified by enforceability:

| Level | Meaning |
|-------|---------|
| **API** | Blocked at the API level — the illegal thing cannot be expressed through the public API |
| **Audit** | Logged and auditable — the action is permitted but recorded for review |
| **Rate** | Rate-limited or gated — the framework throttles to stay within vanilla behavior |
| **Honor** | Cannot be enforced in code — requires human judgment or operator compliance |

---

## 1. Information Access Rules (Lines 60-73)

### 1.1 Environmental data prohibition (L69)
**Rule:** Bots may NOT read entity locations, block locations, or information about them.
**Enforcement: API** — The compliance facade exposes no world query, block lookup, entity list,
or chunk data. The underlying protocol client receives this data for physics simulation only;
it is not surfaced through the public API.

### 1.2 Permitted observations (L68)
**Rule:** Bots may read: inventory, selected hotbar slot, own location, health, hunger,
potion effects, EXP, boss bar, chat messages, kick reasons, player logins/logouts, tab list.
**Enforcement: API** — Only these observations are exposed as public API methods.

### 1.3 Server chat only (L67)
**Rule:** Bots may only read server-provided chat, not client-mod messages.
**Enforcement: API** — Only server-originating chat packets are surfaced.

### 1.4 Mount data (L73)
**Rule:** Bots may read type and location of the entity they are directly riding.
**Enforcement: API** — Only `riding` accessor exposed, returning type and position of direct mount.

### 1.5 No information discovery (L63)
**Rule:** Bots may not discover information that would be otherwise unknown.
**Enforcement: API + Audit** — No block/entity queries. Timing-based inference (e.g., dig
timing to identify blocks) is logged with warnings. The `estimateBreakTicks()` method
takes block name as input (operator must already know it).

---

## 2. Vanilla Behavior Rules (Lines 60-62)

### 2.1 Vanilla physics (L62)
**Rule:** Bots must follow vanilla physics, occlusion, movement.
**Enforcement: API** — The physics engine enforces vanilla movement speeds, gravity,
collision, and reach distances. No teleportation or noclip API exists.

### 2.2 No block glitching (L51)
**Rule:** No clipping into inaccessible areas.
**Enforcement: API** — Pathfinding respects collision. No phase/noclip mode.

### 2.3 Vanilla reach and timing (L44-45)
**Rule:** No reach hacks, fast break, or impossible behavior.
**Enforcement: Rate** — Attack reach capped at 3.0 blocks (vanilla). Mining speed
calculated from vanilla formulas. Interaction distance enforced.

---

## 3. Combat Rules (L77)

### 3.1 No combat assistance
**Rule:** Bots and scripts may not directly help a player during combat.
**Enforcement: Audit + Honor** — The framework logs all `attack()` calls and
combat-adjacent actions. A `combatMode` flag can be set to disable attack/use
APIs entirely (opt-in strict mode). Full enforcement requires human judgment
on what "directly help during combat" means.

---

## 4. Cheating Prevention (Lines 41-47)

### 4.1 No xray (L43)
**Enforcement: API** — No block data exposed.

### 4.2 No auto-clickers / kill aura (L44)
**Enforcement: Rate** — Attack actions enforce vanilla cooldown (attack speed attribute).
No auto-target API exists; attacks require explicit coordinates.

### 4.3 No fast break (L45)
**Enforcement: Rate** — Mining enforces server-side break timing. The framework
tracks break progress and will not send break-complete before the calculated time.

### 4.4 No exploit abuse (L46-47)
**Enforcement: Honor** — Cannot be detected programmatically. Logged for audit.

---

## 5. Account Rules (L55-56)

### 5.1 One account only
**Enforcement: Audit** — The framework logs the authenticated account. Running
multiple instances logs a warning but cannot prevent it (operator responsibility).

### 5.2 No account sharing
**Enforcement: Honor** — Token cache security is documented but not enforceable.

---

## 6. General Conduct (Lines 12-35)

### 6.1 No VPN/VPS/proxy (L33)
**Enforcement: Honor** — Network topology is an operator decision.

### 6.2 No malicious code (L35)
**Enforcement: Honor** — Code review responsibility.

### 6.3 Chat content rules (L22-24)
**Enforcement: Audit** — All outbound chat is logged. Optional chat filter
can be enabled to flag potential violations before sending.

### 6.4 No RMT (L34)
**Enforcement: Honor** — Cannot be detected in code.

---

## 7. Walk-To / Pathfinding Compliance

Pathfinding is legal as long as it:
- Uses only the bot's own position (permitted, L68)
- Follows vanilla physics and movement (required, L62)
- Does not read block/entity data to plan paths (forbidden, L69)

**Approach:** "Blind pathfinding" — navigate using only known coordinates and
collision feedback from the physics engine (bumping into things). The bot can:
- Walk toward a target coordinate
- Detect when stuck (not moving despite input)
- Jump when blocked at feet level
- Fall and land naturally

The bot CANNOT:
- Plan paths around obstacles it hasn't collided with
- Read the world to find optimal routes
- Use A* or similar algorithms that require a world map

This matches how rosegold.cr's `move_to` works: walk toward target, handle
physics collisions, detect stuck state.

---

## Summary: What the Framework Enforces

| Category | API-blocked | Audited | Rate-limited | Honor system |
|----------|-------------|---------|--------------|--------------|
| World/entity queries | ✓ | | | |
| Permitted observations | ✓ (allowlist) | | | |
| Vanilla physics | ✓ | | | |
| Reach/timing | | | ✓ | |
| Combat assistance | | ✓ | | ✓ |
| Chat content | | ✓ | | ✓ |
| Account rules | | ✓ | | ✓ |
| Exploit prevention | | | | ✓ |
| VPN/proxy | | | | ✓ |

The framework makes the legal path the default: a developer using only the public API
cannot accidentally read world data, exceed vanilla reach, or bypass physics. They would
have to deliberately circumvent the facade to cheat.
