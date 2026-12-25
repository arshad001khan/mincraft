# TECH_STACK.md — Dependencies and Plugin Evaluation

**Status:** Planning blueprint (no implementation, no downloads, no installs).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

## 1. Core stack

| Layer | Choice | Rationale / verification |
|---|---|---|
| Server | **Paper 1.21.11**, Java 21 | Verified: Paper 1.21 requires Java 21; OCM integration tests include 1.21.11; OCM lists 1.8-style attack range for Paper 1.21.11+; GrimAC Hangar pinned `R1.8–1.21.11` |
| Language | Java 21 | Records, sealed interfaces; Bukkit main-thread rules respected |
| Build | Gradle with Java toolchain 21, Shadow/paperweight for plugin jar | `io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT` (verify exact artifact/current build from `repo.papermc.io` at Stage 0) |
| Persistence | HikariCP + `org.xerial:sqlite-jdbc` + Flyway | WAL mode, busy timeout, versioned migrations |
| Configuration | Paper YAML config API + JSON blobs for kits/bounds | Typed parsing, validation on load, version field |
| Testing | JUnit 5, Mockito, MockBukkit (verify 1.21.11 compatibility), live Paper test server | See `TESTING_PLAN.md` |
| Profiling | Version-verified profiler plugin (e.g. Spark) + Paper TPS/MSPT metrics | Verify compatibility before adopting |

## 2. Plugin evaluation (verified facts only; no assumed APIs)

| Candidate | Verified facts from official sources | Decision |
|---|---|---|
| **OldCombatMechanics** (kernitus, Bukkit/Hangar/GitHub) | Free/open-source; per-world and per-player combat configuration; attack cooldown/frequency, pre-1.9 tool damage, knockback, sword blocking/sweep, projectile behavior; integration tests on 1.9.4, 1.12, 1.19.2, 1.21.11, 26.1.2; Spigot/Paper API with NMS/reflection only when necessary; PlaceholderAPI integration documented | **Adopt** for `LEGACY_1_8` profiles; pin version + SHA-256; verify activation API before Stage 2 |
| **GrimAC** (GrimAnticheat/Grim) | Free open-source; asynchronous/multithreaded checks, movement simulation, per-player world replication, latency compensation; Hangar pinned `R1.8–1.21.11` (2.0 README states 1.8–26.3); Java 17+; ViaVersion must be on backend if used | **Adopt** after OCM interaction and false-positive testing |
| **LuckPerms** | Standard permission management plugin | **Adopt** for admin/moderator/player roles |
| **PlaceholderAPI** | Placeholder ecosystem; OCM documents targeted integration | **Optional** for stats/leaderboard display |
| **Advanced SlimeWorldManager** | SpigotMC listing: native/tested major MC version 1.21; cloned worlds/templates | **Defer** — version lock and added complexity; custom diff-based reset first |
| **All-in-one PvP suites** (Duels/KitPvP/Crystal packages) | Category trade-off: quick to deploy, but own match/rating state and resist custom ELO, anti-farming, unified stats | **Do not adopt**; conflicts with PvPCore ownership |
| **EssentialsX / WorldGuard / WorldEdit** | General utilities | **Avoid initially** — command surface and feature overlap; reconsider only for a concrete requirement |
| **ViaVersion** | Cross-version protocol translation | **Not needed** (modern clients only); if ever added, must live on the backend for GrimAC |

**Compatibility gate (strict):** before any dependency is added, confirm exact 1.21.11 support from Hangar/SpigotMC/GitHub release notes, record artifact version + checksum in the repository, and smoke-test on the target Paper build. No plugin feature or API is assumed without verification.

## 3. Development environment specification (to be created only after approval to implement)

- GitHub repository + `.devcontainer/devcontainer.json` (Ubuntu, Temurin JDK 21, Gradle, Git, `gh`).
- **2-core Codespace** for development (Free plan 120 core-hours/month = 60 h on 2 cores); **4-core** only for benchmarks (30 h/month); stop idle Codespaces, prefer 10–30 min idle timeout.
- Gradle tasks (to be defined in Stage 0): `test`, `build`, and a documented local Paper run task.
- Secrets (DB credentials, backup keys, tokens) via environment variables / Codespaces secrets, never committed.

## 4. Version lock and upgrade policy

Pin Paper build number, Java version, and every plugin version in a manifest with SHA-256 hashes. Upgrades are tested in a disposable Codespace with OCM ↔ GrimAC regression checks before touching the 24/7 VPS. No automatic major-version plugin updates on production.
