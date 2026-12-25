# GAME_MODES.md — Competitive Mode Specification

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

All modes share the authoritative match state machine in `SYSTEM_ARCHITECTURE.md`. No client packet can report a kill, win, or rating outcome.

## 1. Shared arena configuration contract

| Field | Meaning |
|---|---|
| `id`, `name`, `world_name` | Unique identifier and location |
| `mode` | `DUELS`, `KITPVP`, `CRYSTAL`, `PRACTICE` |
| `combatProfile` | `LEGACY_1_8` or `MODERN_1_9` (separate arena pools) |
| `min_players`, `max_players` | Capacity |
| `bounds_json`, `spawns_json` | Zone bounds and team spawn coordinates |
| `kit_id` / `kit_allowlist` | Equipment rules |
| `time_limit`, `win_condition` | Match termination |
| `reset_policy` | Diff-log restore parameters |

## 2. Duels

- **Sizes:** 1v1, 2v2, 4v4. Separate queues per size × combat profile × ranked/unranked.
- **Automatic matchmaking:** MMR window widens over time (configurable, e.g. ±100 → ±200 → ±400); longest-waiting player anchors the search; parties stay intact; team balancing for 2v2/4v4 within queue constraints.
- **Private challenges:** generated challenge code / command; unranked by default (ranked private matches require explicit opt-in by both sides and still pass anti-farming checks).
- **Multiple simultaneous arenas:** ArenaManager allocates free slots; each match owns an isolated zone.
- **Configurable kits:** per-queue kit pools with deterministic loadouts.
- **Countdown:** 5–10 s, movement frozen, kits applied, combat profile confirmed, cancellation on disconnect.
- **Results & arena reset:** win on team elimination, forfeit, or timeout; result display with rating delta and stats; async persistence; chunked arena reset.

## 3. KitPvP

- **Free-for-all** default, **optional team mode** (configurable team count/size).
- **Multiple kits** with selection cooldown and per-kit stats where applicable.
- **Statistics:** kills, deaths, K/D, kill streaks, best kill streak, win/loss for team mode, all persisted per UUID.
- **Spawn protection:** configurable duration and clear-on-damage/attack rules.
- **Configurable arena:** bounds, respawn points, entity caps, reset policy (periodic or on shutdown).

## 4. Crystal PvP

- **Dedicated arenas** with explicit crystal/anchor/TNT/projectile rules and caps.
- **Ranked and unranked** queues with their own ELO queue key.
- **Configurable equipment** presets per queue.
- **Match statistics:** crystals placed/detonated, damage dealt/taken, duration, result; validated server-side.
- **Combat profile:** 1.9+ by default; 1.8-style opt-in ruleset deferred until Stage 6 decision.

## 5. Practice

- **Ranked and unranked** practice queues using the same match engine with an isolated rating pool.
- **Combo training:** configurable training target/dummy with hit counter, combo timer, and damage rules.
- **Aim training:** moving/static target challenges with accuracy and timing metrics.
- **Training arenas:** instant reset, no ELO awarded, separate leaderboards if desired.

## 6. Rating queues (configurable)

`DUELS_1V1`, `DUELS_2V2`, `DUELS_4V4`, `CRYSTAL_RANKED`, `PRACTICE_RANKED`. Each has independent ELO state; tiers: Bronze, Silver, Gold, Platinum, Diamond, Master (thresholds and starting rating in config). Global leaderboard uses a documented cross-queue weighting rule or a primary-queue ranking — to be finalized in Stage 4.

## 7. Anti-rating-farming rules (configurable)

- Provisional calibration period (boosted K-factor for first N matches).
- Minimum match duration to award ranked rating.
- Queue MMR range enforcement; widening window still bounded.
- No immediate ranked rematch with the same opponent/party within a configurable cooldown.
- Party/UUID repeat-opponent tracking; no IP-based bans or fingerprinting without explicit approval.
- Anti-cheat flag voids rating pending review.
- Manual admin void/refund command with audit log.
