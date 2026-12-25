# DEVELOPMENT_ROADMAP.md — Stages, Dependencies, Estimates

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

Estimates are rough planning figures, not commitments; actual duration depends on available hours and compatibility resolution.

## Stage dependency chain

```mermaid
flowchart LR
  S0[Stage 0<br/>Env & verification] --> S1[Stage 1<br/>Core + DB + Players]
  S1 --> S2[Stage 2<br/>Arenas + Kits + Integrations]
  S2 --> S3[Stage 3<br/>Match engine + Duels]
  S3 --> S4[Stage 4<br/>ELO + Stats + Leaderboards]
  S4 --> S5[Stage 5<br/>KitPvP]
  S4 --> S6[Stage 6<br/>Crystal + Practice]
  S5 --> S7[Stage 7<br/>Security + Perf benchmark]
  S6 --> S7
  S7 --> S8[Stage 8<br/>24-7 VPS deployment]
```

## Stage details

| Stage | Scope | Estimate* | Exit criteria |
|---|---|---|---|
| **0 — Environment & verification** | GitHub repo, Codespaces devcontainer, Temurin JDK 21, Gradle, Paper 1.21.11 build, verify + pin OCM/GrimAC/LuckPerms versions & checksums, confirm Codespaces TCP connectivity | 2–3 days | `gradle build` + `gradle test` green; server boots clean; version manifest recorded |
| **1 — Core foundation** | `PvPCorePlugin`, `ConfigurationManager`, `DatabaseManager` + Flyway baseline, `PlayerManager`, permission-checked base commands | 1–2 weeks | UUID join/quit persists; config validation/reload works; zero main-thread SQL |
| **2 — Arenas, kits, integrations** | `ArenaManager` + diff-log chunked reset, `KitManager`, `IntegrationAdapter` for OCM combat profiles, LuckPerms, GrimAC | 2 weeks | 1.8 vs 1.9+ profiles measurably differ; arena reset completes within tick budget |
| **3 — Match engine & Duels** | `MatchManager`, `MatchmakingManager`, `PartyManager`, 1v1/2v2/4v4, private challenges, countdown, results, simultaneous arenas | 2–3 weeks | Full lifecycle and authoritative validation; clean multi-arena isolation |
| **4 — Competitive system** | `RankingManager` (configurable ELO, provisional K, team rating, anti-farming), `StatisticsManager`, `LeaderboardManager`, match history | 1–2 weeks | ELO simulation tests pass; tiers, leaderboards, history accurate |
| **5 — KitPvP** | FFA, optional team mode, kits + cooldowns, spawn protection, kill/death stats, kill streaks | 1–2 weeks | Stats and streaks persist; protection rules verified |
| **6 — Crystal PvP & Practice** | Crystal ranked/unranked + equipment presets + stats; Practice ranked/unranked, combo & aim training arenas | 2–3 weeks | All four modes playable with isolated configurations |
| **7 — Hardening & benchmark** | Full security checklist, backup/restore drill, OCM ↔ GrimAC tuning, 30+ player benchmark report | 1–2 weeks | Security checklist passes; measured capacity report published |
| **8 — 24/7 deployment** | Self-managed VPS + Docker Compose, firewall, TLS/SSH hardening, CI/CD, monitoring, runbook | 1 week | Sustainable 24/7 operation within host terms; verified backups |

\* Total ≈ **12–17 weeks** of focused work.

## Stage gates and decision points

- **After Stage 0:** if OCM 1.21.11 API cannot reliably switch combat profiles per arena/player, decide whether to adopt the two-instance Velocity fallback (major architectural change — requires approval).
- **After Stage 2:** confirm GrimAC false-positive rate with OCM 1.8-style arenas before enabling automated rating voiding.
- **After Stage 7:** decide whether measured performance supports a single JVM for 30+ players or requires proxy/multi-instance split and RDBMS migration.

## Non-functional exit criteria (overall)

- No main-thread blocking I/O; no client-authoritative outcomes; no duplicate rating payouts.
- All plugin versions pinned with SHA-256; secrets out of Git; online-mode only.
- Documented backup restore drill passed; benchmark report with measured MSPT/TPS.
