# DATABASE_SCHEMA.md — Storage Design and Migration Path

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · **SQLite WAL + Flyway** · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

## 1. Engine comparison

| Criteria | SQLite (chosen) | MariaDB | PostgreSQL |
|---|---|---|---|
| Setup | Embedded file, zero daemon | Daemon/container | Daemon/container |
| Concurrency | WAL: many readers, **one writer**; sufficient for one Paper server with async batched writes | Multi-writer | Multi-writer |
| RAM on 4 CPU / 16 GB | Very low | ~300–600 MB | ~400–800 MB |
| JSON | TEXT (serialized) | JSON functions | Native `jsonb` |
| Backup | Online backup API / `VACUUM INTO`, file snapshot | `mysqldump` / snapshots | `pg_dump` / PITR |
| Multi-proxy scale | Poor | Good | Excellent |
| Fit for Codespaces dev | Excellent | Extra service + quota cost | Extra service + quota cost |

**Recommendation:** SQLite in WAL mode with `PRAGMA foreign_keys=ON`, configured `busy_timeout`, and a small HikariCP pool (1–3 connections). All SQL uses standard types and portable syntax so the Flyway baseline can run unchanged on MariaDB or PostgreSQL later.

## 2. Migration path (SQLite → MariaDB / PostgreSQL)

1. Keep Flyway as the single source of schema truth; avoid SQLite-only SQL in application queries.
2. When scaling to multiple backends or higher write concurrency: freeze writes during a maintenance window → export SQLite snapshot → transform types (`CHAR(36)` UUID strings stay TEXT/VARCHAR, timestamps remain epoch BIGINT, JSON TEXT stays TEXT or `jsonb`) → apply same Flyway migrations on target → run integrity/count checks → cut over via config change.
3. Alternatively dual-write during a staged rollout with shadow reads and reconciliation before cutover.
4. Keep SQLite backup as the rollback point until verification completes.

## 3. Entity relationship diagram

```mermaid
erDiagram
  PLAYERS ||--o{ PLAYER_STATISTICS : has
  PLAYERS ||--o{ RANKINGS : has
  PLAYERS ||--o{ MATCH_PARTICIPANTS : plays
  PLAYERS ||--o{ PUNISHMENTS : receives
  MATCHES ||--|{ MATCH_PARTICIPANTS : contains
  KITS ||--o{ MATCH_PARTICIPANTS : equipped
  ARENAS ||--o{ MATCHES : hosts

  PLAYERS {
    char36 uuid PK
    varchar16 username
    bigint first_seen
    bigint last_seen
  }
  PLAYER_STATISTICS {
    char36 uuid PK_FK
    varchar32 mode
    int kills
    int deaths
    int wins
    int losses
    int kill_streak
    int best_kill_streak
    int win_streak
    int best_win_streak
    int total_matches
    bigint updated_at
  }
  RANKINGS {
    char36 uuid PK_FK
    varchar32 queue_type
    int rating
    int peak_rating
    int provisional_matches
    varchar16 tier
    bigint last_rated_at
  }
  MATCHES {
    char36 id PK
    varchar32 mode
    varchar32 queue_type
    varchar16 combat_style
    varchar64 arena_id FK
    bigint started_at
    bigint ended_at
    int duration_ticks
    varchar16 status
    varchar16 winner_side
    varchar32 result_reason
    text validation_flags
  }
  MATCH_PARTICIPANTS {
    char36 id PK
    char36 match_id FK
    char36 uuid FK
    int team_id
    varchar64 kit_id FK
    int kills
    int deaths
    int damage_dealt
    int damage_taken
    int rating_before
    int rating_delta
    int rating_after
    boolean disconnected
  }
  KITS {
    varchar64 id PK
    varchar64 name
    varchar32 mode
    varchar16 combat_style
    boolean enabled
    text items_json
    text armor_json
  }
  ARENAS {
    varchar64 id PK
    varchar64 name
    varchar32 mode
    varchar16 combat_style
    varchar64 world_name
    text bounds_json
    text spawns_json
    boolean enabled
    varchar32 reset_policy
  }
  PUNISHMENTS {
    char36 id PK
    char36 uuid FK
    varchar32 type
    text reason
    varchar64 issued_by
    bigint issued_at
    bigint expires_at
    boolean active
    text evidence_ref
  }
```

## 4. Table notes and indexes

- **UUIDs as player identifiers** everywhere (`CHAR(36)`); store `username` only for display/cache and update on join.
- Composite primary keys: `PLAYER_STATISTICS(uuid, mode)`, `RANKINGS(uuid, queue_type)`.
- `MATCH_PARTICIPANTS.rating_before/delta/after` gives a full audit trail for rating disputes.
- `MATCHES.validation_flags` records anti-cheat flags and validation outcomes; `result_reason` distinguishes elimination, forfeit, timeout, and void.
- Indexes: `matches(started_at)`, `matches(mode, status)`, `match_participants(match_id)`, `match_participants(uuid, match_id)`, `rankings(queue_type, rating DESC)`, `punishments(uuid, active)`.
- Flyway manages schema versioning (`flyway_schema_history`); no manual DDL on production.
- Optional later tables (not in initial scope): `parties`, `admin_audit_log`, `match_events`.

## 5. Durability and backup

- SQLite WAL + periodic checkpoint; bounded async write queue flushed gracefully on plugin disable / server stop.
- Daily online backup + pre-migration backup; 7-day rolling + monthly archive; encrypted off-host copy.
- Versioned migrations tested against a copy of production-shaped data before applying.

## 6. Configurable rating constants (application config, not DB)

Starting rating, K-factor base, provisional match count and boosted K, tier thresholds (Bronze/Silver/Gold/Platinum/Diamond/Master), team rating method (mean of member ratings, configurable), win/draw scoring, decay, and anti-farming limits.
