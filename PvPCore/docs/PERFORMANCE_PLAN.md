# PERFORMANCE_PLAN.md — 4 CPU / 16 GB Budget and Benchmarking

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

**Target:** 30+ concurrent players and multiple simultaneous matches, **subject to benchmarking**. No capacity guarantee is made before measured results on the actual 4 CPU / 16 GB Codespace.

## 1. Environment budget

| Resource | Target environment | Local inspected machine |
|---|---|---|
| CPU | 4 cores (Codespace) | 4 logical cores |
| RAM | 16 GB (Codespace) | ~7.92 GiB (not a valid benchmark proxy) |
| Suggested initial JVM heap | `-Xms1G -Xmx2G`, G1GC; grow to 3G only if profiling justifies | — |

Leave headroom for OS page cache, loaded arena chunks, anti-cheat world replication, and tooling. 2-core Codespaces are for development only; 4-core reserved for load tests.

## 2. Main-thread discipline

- Zero SQL, network, or blocking file I/O on the main thread.
- All match state transitions and Bukkit world/entity/inventory mutations on the main thread.
- Bounded async DB queue with backpressure; batch end-of-match writes (match, participants, stats, rankings in one transaction).
- Split long arena resets across ticks with a per-tick work budget.

## 3. Entity management

- Disable natural mob spawning in arena/lobby zones.
- Cap per-arena projectiles, end crystals, TNT, armor stands, and dropped items; remove leftovers at match end.
- Verify exact Paper 1.21.11 per-world tick / entity / simulation-distance config keys before tuning (do not assume key names).
- Profile GrimAC's per-player world replication cost during the 30+ player benchmark.

## 4. Optimized arena resets

- **Primary approach:** during a match, record a block-change diff (pre-change `Material`/`BlockState` keyed by relative coordinates) for the arena zone. On reset, teleport participants out, clear entities/inventories, then restore changed blocks in chunked batches under a per-tick cap. Avoids full world reload and chunk regeneration stalls.
- **Deferred alternative:** cloned worlds via a version-compatible world manager (e.g. Advanced SlimeWorldManager, listing native/tested 1.21) — evaluate only after compatibility and memory benchmarks.
- Correctness tests must confirm no block, item, or entity leaks between consecutive matches in the same arena slot.

## 5. Asynchronous database operations

- HikariCP with 1–3 SQLite connections, WAL mode, configured busy timeout.
- Write queue with bounded capacity; drop-safe fallback for non-critical analytics, never for match results.
- Graceful flush on plugin disable / server shutdown.
- Scheduled leaderboard cache refresh off the main thread; publish immutable snapshot to main thread for rendering.

## 6. Memory management

- Keep a fixed set of arena chunks loaded; unload unused zones.
- Avoid retaining inventories, scoreboards, or per-match collections after `RESET`.
- Periodic heap/tick profiling with a version-verified profiler; investigate retained objects if heap trends upward across matches.

## 7. Performance monitoring

Track: TPS, MSPT p95/p99, per-module tick duration, active matches, queue depth, DB queue depth and commit latency, GC pause times, loaded chunks, entity count, and arena reset duration.

## 8. Benchmark protocol (Stage 7)

1. Run on the actual 4 CPU / 16 GB Linux Codespace with pinned Paper + plugins.
2. Warm up; run representative scenario mixes: 1v1 duels, 4v4 duels, KitPvP FFA, Crystal PvP, Practice.
3. Ramp to 30+ concurrent players (real clients or a controlled test harness that does not cheat on production); hold steady state ≥ 30 minutes.
4. Record TPS (target ≥ 19.5), MSPT p95/p99, match-start latency, arena-reset stall, DB queue depth, heap/GC behavior.
5. If targets are missed: reduce simultaneous arena slots or entity caps, tune Paper settings, or split modes across backend instances behind Velocity (major decision requiring approval).
6. Publish the measured report; never claim unsupported capacity.
