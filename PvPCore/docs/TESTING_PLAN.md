# TESTING_PLAN.md — Verification Strategy and Acceptance Criteria

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

## 1. Test pyramid

| Layer | Tooling (verify version compatibility) | Scope |
|---|---|---|
| Unit | JUnit 5 + Mockito | ELO math across configs, team rating, anti-farming rules, queue window logic, tier boundaries, kit/config validation, state machine transitions |
| Integration | MockBukkit (if compatible with 1.21.11) + disposable Paper server | Event listeners, command permissions, SQLite repositories, Flyway migrations up/down, async DB queue |
| Functional | Live Codespace server with multiple clients | Every mode × combat style × queue type; countdown, disconnect/forfeit, result, arena reset |
| Security | Permission matrix tests, adversarial command input, forged outcome events | No privilege escalation, no client-driven wins, no SQL injection, idempotent result handling, anti-cheat flag voiding |
| Data integrity | Migration + backup/restore drills | Restore correctness, FK/uniqueness, shutdown flush, no data loss on restart |
| Performance | Benchmark protocol in `PERFORMANCE_PLAN.md` | MSPT/TPS, reset stall, DB latency at 30+ players |

## 2. Functional test matrix (examples)

| Scenario | Expected result |
|---|---|
| 1v1 ranked duel completes | Winner/loser stats updated once; ELO deltas match configured formula; tier recomputed; arena reset clean |
| 2v2 / 4v4 with party | Party stays together; team balance rules applied; team rating formula used |
| Private challenge | Unranked by default; only invited participants can join; isolated arena |
| Disconnect during countdown | Match cancelled; slot released; no stats/rating written |
| Disconnect during active match | Forfeit rule applied; opponent awarded win; arena reset |
| 1.8-style arena vs 1.9+ arena | Verified distinct attack cooldown / damage / knockback behavior via OCM profile |
| KitPvP spawn protection | Protected player takes no damage until timeout or offensive action; streak persists |
| Crystal PvP | Equipment preset enforced; crystal/entity caps honored; match stats recorded |
| Practice combo/aim training | Counters increment; no ELO awarded; instant reset |
| Repeated same-opponent ranked rematch | Anti-farming cooldown blocks rating farming |
| Flagged match (anti-cheat) | Rating voided pending review; flag recorded in `MATCHES.validation_flags` |

## 3. Acceptance criteria

1. `gradle test` and integration suite pass on Paper 1.21.11 / Java 21.
2. Zero main-thread SQL or blocking I/O (verified by code review + profiling).
3. No duplicate rating/stat application under repeated result callbacks or server restart.
4. All four modes complete a match and reset their arena without block/item/entity leakage.
5. 1.8-style and 1.9+ arenas demonstrably apply distinct combat rules.
6. Permission matrix fully enforced; online-mode only; no auth bypass.
7. Backup → restore drill passes with data integrity checks.
8. Benchmark report documents measured TPS/MSPT and arena reset latency with 30+ concurrent players; capacity claim matches measured evidence.

## 4. Test data and environments

- Unit/integration: deterministic seeded configs and in-memory or disposable SQLite DB; no production data.
- Functional: disposable Codespace server with non-production world copies.
- Performance: 4 CPU / 16 GB Codespace only; document plugin versions, JVM flags, player count, and scenario mix alongside every result.
