# PROJECT_OVERVIEW.md — Competitive Minecraft Java PvP Server

**Status:** Planning blueprint (no implementation).
**Locked decisions (approved):**
- Server: **Paper 1.21.11 / Java 21**
- Database: **SQLite WAL + Flyway** (single server baseline)
- 1.8-style combat: **OldCombatMechanics adapter** (API verification gate; Velocity two-instance fallback)
- 24/7 hosting: **Self-managed VPS + Docker Compose**

## 1. Environment inspection (read-only, performed 2026-12-25)

| Item | Finding |
|---|---|
| Workspace `F:\mine craft server` | Empty (0 files / 0 dirs), not a Git repo, no `.git`, no `devcontainer.json` |
| Local machine | Windows 10 (`NT 10.0.19045`), 4 logical CPUs, ~7.92 GiB RAM (8,504,410,112 bytes), ~82 GiB free on `F:` |
| Available on PATH | Node 26.15.1, Python shim, `choco.exe`, `dotnet`, `cloudflared`, WSL (no distros listed), GitHub Desktop |
| Missing | `java`, `javac`, `mvn`, `gradle`, `git` (`E:\Git` PATH entry exists but `git.exe` is absent), `gh`, `docker`, `~/.m2`, `~/.gitconfig`, `C:\Program Files\Java`, Adoptium |
| Gap vs. brief | Brief specifies a 4 CPU / 16 GB **Linux GitHub Codespace**; that environment does not exist yet. |

All capacity planning targets the described 4 CPU / 16 GB Codespace. The local 8 GB Windows machine cannot serve as a capacity proxy.

## 2. Concept and personality

Competitive Minecraft Java PvP server with four modes: **Duels**, **KitPvP**, **Crystal PvP**, **Practice**. Personality: competitive, skill-first, deterministic rules, transparent rankings, authoritative server-side results.

- **Client support:** Modern Minecraft Java versions only.
- **Authentication:** `online-mode=true` mandatory. No cracked/offline-mode access, no authentication bypasses.
- **Combat systems:** Classic 1.8-style and Modern 1.9+, with **separate arena configurations and mechanics** per style.
- **Initial topology:** Single Paper JVM + one custom modular plugin `PvPCore` + minimal verified supporting plugins.

## 3. Mode × combat matrix

| Mode | 1.8-style | 1.9+ | Queues |
|---|---|---|---|
| Duels (1v1 / 2v2 / 4v4) | Yes (separate arenas) | Yes (separate arenas) | Ranked, Unranked, Private |
| KitPvP | Yes | Yes | FFA, Team (persistent arena) |
| Crystal PvP | Opt-in ruleset* | Yes (default) | Ranked, Unranked |
| Practice | Yes | Yes | Ranked, Unranked, Combo/Aim training |

\* Crystal PvP depends on 1.9+ mechanics (end crystals, anchors, shields); default to 1.9+, with 1.8-style opt-in only if explicitly requested during Stage 6.

## 4. Goals and non-goals

**Goals:** modular maintainable core; configurable ELO + six tiers; per-arena combat profiles; authoritative match validation; async persistence; benchmark-driven capacity statements.

**Non-goals (Phase 1):** proxy/network, Bedrock/Geyser, legacy 1.8 server jar, modded clients, web frontend, unmeasured 30+ capacity claims.

## 5. Key risks and limitations

1. **OCM API uncertainty:** exact per-world / per-player profile switching methods must be verified against the chosen 1.21.11 OCM release before code is written; fallback is two backend instances behind Velocity.
2. **Codespaces TCP uncertainty:** forwarded ports are HTTP-oriented; raw Minecraft TCP 25565 reachability is unverified. Use `gh codespace ssh -- -L 25565:localhost:25565` for local playtesting; public playtesting needs a verified TCP tunnel within account terms.
3. **Anti-cheat interaction:** GrimAC ↔ OCM knockback/reach tuning requires live false-positive testing.
4. **Capacity:** 30+ concurrent players is a *target to benchmark*, not a guarantee.
5. **SQLite write contention:** mitigated with WAL + bounded async queue + batched end-of-match writes.
6. **Codespaces is not 24/7:** inactivity shutdown, core-hour quota, 12-hour max session, ephemeral runtime.

## 6. Document index

| # | Document | Scope |
|---|---|---|
| 1 | `PROJECT_OVERVIEW.md` | Concept, environment, scope, risks |
| 2 | `SYSTEM_ARCHITECTURE.md` | Diagrams, modules, threading, match state machine |
| 3 | `GAME_MODES.md` | Rules and flows for all four modes |
| 4 | `TECH_STACK.md` | Dependencies, plugin evaluation, compatibility gates |
| 5 | `DATABASE_SCHEMA.md` | Engine comparison, ER diagram, tables, migration |
| 6 | `SECURITY_PLAN.md` | Permissions, anti-cheat, validation, backups |
| 7 | `PERFORMANCE_PLAN.md` | Budgets, arena resets, benchmarking |
| 8 | `DEVELOPMENT_ROADMAP.md` | Stages, estimates, exit criteria |
| 9 | `TESTING_PLAN.md` | Test pyramid and acceptance criteria |
| 10 | `DEPLOYMENT_PLAN.md` | Codespaces limits, 24/7 VPS, CI/CD |
