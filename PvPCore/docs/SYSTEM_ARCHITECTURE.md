# SYSTEM_ARCHITECTURE.md — PvPCore Platform

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

## 1. High-level architecture

```mermaid
flowchart TB
  Clients["Modern MC Java clients"] -->|"25565 TCP, online-mode=true"| Paper["Paper 1.21.11 (single JVM, Java 21)"]
  subgraph Paper
    direction TB
    PvPCore["PvPCore (custom plugin)"]
    subgraph Modules
      CM[ConfigurationManager]
      DBM[DatabaseManager]
      PM[PlayerManager]
      AM[ArenaManager]
      KM[KitManager]
      PartyM[PartyManager]
      MatchM[MatchManager]
      MM[MatchmakingManager]
      RankM[RankingManager]
      StatM[StatisticsManager]
      LBM[LeaderboardManager]
    end
    PvPCore --> Modules
    Integrations["Integration Adapter Layer (soft-depend, version-guarded)"]
  end
  Paper --> Integrations
  Integrations --> OCM["OldCombatMechanics<br/>(1.8-style profile)"]
  Integrations --> Grim["GrimAC<br/>(anti-cheat)"]
  Integrations --> LP["LuckPerms<br/>(permissions)"]
  Integrations --> PAPI["PlaceholderAPI<br/>(optional placeholders)"]
  DBM -->|"async, HikariCP"| SQLite[("SQLite WAL<br/>dev / single server")]
  SQLite -.->|"Flyway migration + cutover"| RDBMS[("MariaDB or PostgreSQL<br/>future scale")]
```

## 2. Module responsibilities and thread affinity

| Module | Responsibility | Thread |
|---|---|---|
| `PvPCorePlugin` | Bootstrap, lifecycle, service registry, graceful shutdown flush | Main |
| `ConfigurationManager` | Typed config, validation, hot reload; kits/arenas/ELO constants data-driven | Main (load/reload) |
| `DatabaseManager` | HikariCP pool, Flyway migrations, bounded async write queue, repositories | Async pool + main dispatch |
| `PlayerManager` | Online UUID→profile cache, join load, quit async save, inventory/state snapshot | Main |
| `ArenaManager` | Arena registry, slot allocation, spawn assignment, block-diff logger, chunked reset | Main |
| `KitManager` | Kit definitions, item serialization, loadout validation, per-mode allowlist | Main |
| `PartyManager` | Party create/invite/join/leave, leader transfer, party queue eligibility | Main |
| `MatchmakingManager` | Queue pools per (mode, size, combat profile, ranked), rating-window widening, team balancing, private challenge tokens, countdown | Main (scheduler) |
| `MatchManager` | Match state machine, participant/team tracking, damage isolation, result validation, forfeit/timeout, idempotent end | Main |
| `RankingManager` | Configurable ELO, provisional K-factor, team rating, anti-farming checks, tier mapping | Pure function (async OK), applied main |
| `StatisticsManager` | Kills/deaths/win-loss/streaks per mode, match stat aggregation | Main collect → async persist |
| `LeaderboardManager` | In-memory top-N caches per queue, scheduled refresh, display hooks | Async refresh → main render |
| `IntegrationAdapter` | Soft-depend wrappers; no hard compile dependency on third-party internals | Per integration |
| `Command/UI Layer` | Permissions-checked commands, cooldowns, tab completion; GUI menus in phase 2 | Main |
| `Observability` | TPS/MSPT, match count, queue depth, DB queue latency, GC metrics | Async sampling |

**Threading rule:** all Bukkit world/entity/inventory mutations on the main thread; all SQL on the async DB executor; no blocking I/O in event listeners or repeatable tasks.

## 3. Match state machine

```mermaid
stateDiagram-v2
  [*] --> QUEUED: queue join / private challenge
  QUEUED --> COUNTDOWN: slot + participants found
  COUNTDOWN --> ACTIVE: countdown elapsed & ready
  COUNTDOWN --> CANCELLED: disconnect / cancel / server restart
  ACTIVE --> RESULT_PENDING: win condition / forfeit / timeout
  RESULT_PENDING --> ENDED: validation + async persistence
  ENDED --> RESET: teleport out + diff restore + entity clear
  RESET --> [*]: slot released
  CANCELLED --> [*]: slot released
```

`RESULT_PENDING` is the sole point where rating/stat deltas are computed and is idempotent on `match_id`.

## 4. Combat profile separation

Every arena declares `combatProfile: LEGACY_1_8 | MODERN_1_9` and belongs to a separate arena pool. On match join, `IntegrationAdapter` applies the matching profile via the verified OldCombatMechanics API (per-world and/or per-player — **must be verified against the pinned 1.21.11 release before implementation; no API method is assumed**).

- **Primary design:** one Paper instance, OCM applies profiles to the match's arena/participants.
- **Fallback (requires approval if triggered):** two backend Paper instances (one 1.8-profile, one 1.9+-profile) behind a Velocity proxy, with PvPCore persisting to the shared database.

## 5. Arena isolation (initial)

Single world with spatially separated arena zones plus a protected lobby zone:
- Match-scoped team IDs and damage filtering (only same-match opponents can damage each other).
- Cross-zone block edit, item drop, pickup, and trade denial.
- Per-match inventory snapshot and restore on exit.
- Block-change diff log capturing pre-change state so a match only restores its own arena.
- Entity/projectile caps and cleanup at match end.

Dedicated worlds per arena instance (e.g., cloned worlds) are deferred until version compatibility and memory benchmarks justify the dependency.

## 6. Data flow for a ranked match result

```mermaid
sequenceDiagram
  participant S as MatchManager (main)
  participant A as ArenaManager (main)
  participant V as RankingManager (pure)
  participant D as DatabaseManager (async)
  S->>S: Validate participants, duration, flags, idempotency
  S->>V: Compute rating deltas (configurable ELO)
  V-->>S: per-participant deltas + tiers
  S->>A: Schedule chunked arena reset
  S->>D: Enqueue match + participants + stats + rankings (single batch)
  D-->>D: Commit transaction / WAL checkpoint
  D-->>S: Completion callback (update leaderboard cache)
```

## 7. Explicit technical uncertainties

1. Exact OCM 1.21.11 activation API and interaction with Paper's attack-range/knockback behavior — verify from release artifact/docs before Stage 2.
2. GrimAC false positives with 1.8-style reach/knockback — tune with live testing in Stage 2/7.
3. Codespaces raw TCP 25565 connectivity — verify in Stage 0; SSH local forward is the known-safe local option.
4. Main-thread tick cost of N simultaneous arenas — unmeasured; benchmark in Stage 7.
