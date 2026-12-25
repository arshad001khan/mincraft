# DEPLOYMENT_PLAN.md — Codespaces Dev and Sustainable 24/7 Hosting

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · **Self-managed VPS + Docker Compose**.

## 1. Phase A — GitHub Codespaces (development and testing only)

Verified limitations (GitHub docs and published pricing/limits as of 2026):

| Limitation | Detail | Design response |
|---|---|---|
| Inactivity shutdown | Default 30-minute idle timeout (configurable); max 12-hour session lifetime; stopped Codespaces deleted after 30 days by default | Stop Codespace when idle; set short idle timeout; never rely on it for 24/7 |
| Usage quotas | GitHub Free personal: **120 core-hours/month + 15 GB-month storage** (2-core = 60 h, 4-core = 30 h); Pro: 180 core-hours + 20 GB-month | Default to **2-core** for development; use **4-core** only for benchmark runs; do not attempt to bypass quotas |
| Temporary runtime | Ephemeral workspace filesystem, no uptime SLA | Commit all code/config; treat data as disposable; backups needed even in dev |
| Port forwarding / public access | Forwarded ports private by default (GitHub auth cookie, 3 h expiry); public visibility can be restricted by organization policy; forwarding is HTTP-oriented | **Uncertainty:** raw Minecraft TCP 25565 reachability via forwarded URL is unverified. For local playtesting use `gh codespace ssh -- -L 25565:localhost:25565`. Public playtesting requires a verified TCP tunnel within your account's terms; never bypass org policies |

**Compliance rule:** no quota/gateway bypasses, no unauthorized public exposure, no cracked-client access.

## 2. Phase B — Self-managed VPS + Docker Compose (24/7)

```mermaid
flowchart TB
  Players["Players (modern MC Java)"] -->|"25565 TCP + SRV"| FW["VPS Firewall<br/>25565 + key-only SSH"]
  FW --> DC["Docker Compose"]
  subgraph DC
    Paper["Paper 1.21.11 container<br/>Java 21 + PvPCore + verified plugins"]
    Vol[("Persistent volume<br/>world, plugins, SQLite DB")]
    Backup["Backup sidecar / cron<br/>encrypted off-host copy"]
    Monitor["Monitoring exporter / health check"]
  end
  Paper --> Vol
  Backup --> Vol
  Backup --> Remote[("Off-site object storage")]
  Monitor --> Alerts["Alerts (uptime, TPS, backups)"]
  CI["GitHub Actions<br/>build + test + artifact"] -->|"deploy on release"| DC
```

### Hosting requirements
- Ubuntu LTS VPS with **high single-core CPU performance** (Minecraft main thread is latency-sensitive), SSD/NVMe, at least 4 GB RAM for a single JVM + SQLite + OS (8–16 GB recommended to match the benchmark environment).
- Free-tier option (e.g., Oracle Cloud Always Free Ampere) only if current terms and regional capacity permit; otherwise low-cost paid VPS. Verify terms before committing.
- Docker Compose with restart policy, persistent named volume for `server/` and DB, resource limits, and non-root container user where feasible.

### Security and operations
- Firewall: only game port 25565/TCP and SSH; key-only SSH, no password auth, fail2ban; `online-mode=true`; no proxy auth bypass.
- Secrets via environment/inject (never in Git); pin image tags, Paper build, plugin versions + SHA-256 checksums.
- Automated daily + pre-migration backups to encrypted off-host storage; documented restore drill; verify restore before go-live.
- Monitoring: TPS/MSPT, memory, disk, player count, queue depth, DB size, backup success; alerting on failure.
- CI/CD: GitHub Actions runs `gradle test` + `gradle build` → publishes artifact → deployment task pulls and restarts with health check; rollbacks use the previous pinned artifact and DB backup.
- Domain + DNS SRV record; published server rules and staff contact.

### Scale path (later, with approval)
If one JVM cannot meet measured demand: introduce Velocity proxy with backend Paper instances split by mode or combat profile, and migrate SQLite → MariaDB/PostgreSQL via the Flyway-compatible schema described in `DATABASE_SCHEMA.md`.
