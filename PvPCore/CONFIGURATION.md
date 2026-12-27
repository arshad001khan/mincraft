# PvPCore Configuration & Stage 4 Notes

Target: Paper 1.21.11 / Java 21. All configuration files are generated on first start in `plugins/PvPCore/` and validated at startup; invalid arenas and kits are rejected with explicit errors rather than silently loaded.

## 1. `config.yml`

| Key | Default | Meaning |
|---|---|---|
| `config-version` | `2` | Schema marker for config migrations |
| `messages.prefix` | `<gold>[PvPCore]</gold> ` | MiniMessage chat prefix |
| `database.file` | `pvpcore.db` | SQLite file inside plugin folder (WAL mode) |
| `database.pool-size` | `3` | HikariCP max connections (1–10) |
| `database.async-queue-size` | `4096` | Bounded DB worker queue (64–100000) |
| `match.countdown-seconds` | `5` | Pre-fight countdown (1–60) |
| `match.default-time-limit-seconds` | `300` | Match timeout (30–3600) |
| `match.arena-reset-blocks-per-tick` | `250` | Per-tick block restore budget (10–5000) |
| `match.max-projectiles-per-arena` | `96` | Projectile cap per active arena (8–1000) |
| `match.ffa.minimum-spawns` | `2` | Minimum valid spawn positions required for an FFA arena (2–16) |
| `match.ffa.allow-spawn-reuse` | `false` | Only when `true` may two active FFA players share a spawn after all positions are reserved; released positions are always reusable |
| `rating.starting-rating` | `1000` | Initial ELO |
| `rating.k-factor` | `32` | Standard K-factor |
| `rating.provisional-matches` | `10` | Matches with boosted calibration K |
| `rating.provisional-k-factor` | `64` | Calibration K-factor |
| `rating.team-rating-mode` | `MEAN` | `MEAN` or `SUM` team rating |
| `rating.min-ranked-duration-seconds` | `15` | Minimum duration to award ELO |
| `rating.rematch-cooldown-seconds` | `120` | Repeat-opponent rating cooldown |
| `rating.tier-thresholds` | Bronze 0, Silver 800, Gold 1000, Platinum 1200, Diamond 1400, Master 1600 | Strictly ascending tier cutoffs |
| `integration.old-combat-mechanics.enabled` | `true` | Enable OCM soft-depend detection |
| `integration.old-combat-mechanics.required` | `true` | **Match must not start** if required combat profile cannot be applied; no silent substitution |
| `integration.old-combat-mechanics.modesets.MODERN_1_9` | `new` | OCM modeset name for 1.9+ arenas (must match OCM config) |
| `integration.old-combat-mechanics.modesets.LEGACY_1_8` | `old` | OCM modeset name for 1.8-style arenas |
| `integration.grim-ac.enabled` | `true` | presence warning only; no bypasses, no global disable |
| `integration.grim-ac.auto-void-ratings` | `false` | Disabled pending live OCM↔GrimAC compatibility testing |
| `integration.luck-perms.enabled` | `true` | Permission source of truth |
| `integration.placeholder-api.enabled` | `false` | Optional placeholder expansion |
| `integration.legacy-crystal-enabled` | `false` | **Must remain false** until Legacy Crystal PvP is independently verified |

Startup fails with a clear error if a required validation rule is violated (including attempting to enable `legacy-crystal-enabled`).

## 2. `arenas.yml`

Each entry under `arenas.<id>` supports:

| Key | Type | Notes |
|---|---|---|
| `name` | string | Display name |
| `mode` | enum | `DUELS`, `KITPVP`, `CRYSTAL`, `PRACTICE` |
| `combat-profile` | enum | `LEGACY_1_8` or `MODERN_1_9` (separate allocation pools) |
| `world-name` | string | World that must be loaded before allocation |
| `supported-formats` | list | `1v1` (min 2 spawns), `2v2` (4), `4v4` (8), `ffa` (2), `training` (1) |
| `min-x/y/z`, `max-x/y/z` | int | Bounds (`min < max`, Y within 0..320, volume ≤ 1,000,000) |
| `spawns.<key>` | map | `world`, `x`, `y`, `z`, `yaw`, `pitch`; must be in bounds and match `world-name` |
| `reset-policy` | enum | `DIFF_LOG` (bounded per-tick restore) or `NONE` |
| `enabled` | bool | Disabled arenas are never allocated |

FFA spawn allocation uses **all** configured valid spawn positions (no two-team partitioning), reserves a position per active participant, keeps the reservation through death/respawn, and releases it on leave, disconnect, or shutdown. Full arenas are rejected unless `allow-spawn-reuse` is explicitly enabled.

Default generated arenas (14): 1v1 1.8 ×2, 1v1 1.9+ ×2, 2v2 1.8/1.9+, 4v4 1.8/1.9+, KitPvP 1.8/1.9+, Crystal 1.9+, Practice 1.8/1.9+, Combo training. **No legacy Crystal arena is generated.** All default bounds are 40×25×40 blocks spaced 60 blocks apart starting at `x=100, y=60..85, z=-20..20` in world `world`; spawns sit at `minX+5` (red) and `maxX-5` (blue), `y=64`.

## 3. `kits.yml`

Each entry under `kits.<id>` supports:

| Key | Type | Notes |
|---|---|---|
| `name` | string | Display name |
| `supported-modes` | list | `DUELS`, `KITPVP`, `CRYSTAL`, `PRACTICE` |
| `combat-profile` | enum | `LEGACY_1_8` or `MODERN_1_9` |
| `permission` | string | Required permission node (or `pvpcore.admin`) |
| `cooldown-seconds` | int | 0–86400 |
| `enabled` | bool | Disabled kits are rejected by `canUse` |
| `items.<key>` / `armor.<key>` / `offhand.<key>` | map | `material` (valid Bukkit `Material`), `amount` (1–64), `slot` (0–40), optional `enchantments` map (level 1–255) |
| `potion-effects` | list | `EFFECT:amplifier:durationSeconds` (amplifier 0–10, duration 1–3600) |

Default kit equipment (all editable in `kits.yml`; conservative conventional PvP loadouts, not custom-enchanted items):

| Kit | Modes | Combat | Permission | Default equipment |
|---|---|---|---|---|
| `classic` | DUELS, KITPVP | 1.8 | `pvpcore.kit.classic` (true) | Diamond sword, full diamond armor, 2 golden apples, 2 ender pearls, 8 cooked beef, Speed I 180s |
| `sword` | DUELS, PRACTICE | 1.8 | `pvpcore.kit.sword` (true) | Diamond sword, full diamond armor, 2 golden apples, 8 cooked beef, Speed I 180s |
| `axe` | DUELS, KITPVP | 1.9+ | `pvpcore.kit.axe` (true) | Netherite axe, full netherite armor, 2 golden apples, 8 cooked beef, shield offhand |
| `crystal` | CRYSTAL | 1.9+ | `pvpcore.kit.crystal` (op) | Netherite sword, full netherite armor, 2 golden apples, 4 ender pearls, 8 cooked beef, 16 end crystals, 16 obsidian, totem offhand |
| `uhc` | DUELS, KITPVP | 1.9+ | `pvpcore.kit.uhc` (op) | Diamond sword, full diamond armor, 1 golden apple, 8 cooked beef |
| `nodebuff` | DUELS, PRACTICE | 1.8 | `pvpcore.kit.nodebuff` (op) | Diamond sword, full diamond armor, 8 cooked beef, Speed II 180s (no golden apples) |
| `combo` | PRACTICE | 1.8 | `pvpcore.kit.combo` (true) | Diamond sword, full diamond armor, 16 cooked beef |
| `boxing` | DUELS, PRACTICE | 1.8 | `pvpcore.kit.boxing` (true) | No weapon, full diamond armor, Strength I 180s |
| `sumo` | DUELS, PRACTICE | 1.8 | `pvpcore.kit.sumo` (true) | No weapon/armor, 2 ender pearls, 4 cooked beef |

## 4. Commands & granular permissions

| Command | Permission | Default |
|---|---|---|
| `/pvp arena list`, `/pvp arena info <name>` | `pvpcore.arena.view` | true |
| `/pvp arena validate [name]` | `pvpcore.arena.admin.validate` | op |
| `/pvp arena reload` | `pvpcore.arena.admin.reload` | op |
| `/pvp kit list`, `/pvp kit info <name>` | `pvpcore.kit.view` | true |
| `/pvp kit reload` | `pvpcore.kit.admin.reload` | op |

No destructive arena reset or deletion command is exposed. Existing `/pvpcore` commands are unchanged.

## 5. Combat integration (OldCombatMechanics 2.9.0)

- Verified from released jar (`SHA-256 054be37c26942d1484e63e91f25bd1ac1c94430435dd5a2aa80e05372dc479bd`) via `javap`: OCM registers `kernitus.plugin.OldCombatMechanics.api.OldCombatMechanicsAPI` in Bukkit's ServicesManager with `getModesetNames()`, `getModesetForPlayer(Player)`, `setModesetForPlayer(Player, String)`, `clearAllModuleOverridesForPlayer(Player)`.
- `IntegrationAdapter` uses reflection against those exact signatures only, verifies the applied modeset via `getModesetForPlayer`, restores the previous modeset on exit, and cleans stale state on quit.
- If `required: true` and OCM is missing, disabled, missing the API service, or missing the configured modeset, **match start is aborted** — no silent substitution.
- **Uncertainty:** per-arena/per-player OCM switching on Paper 1.21.11 is verified only against the API signatures and mocked tests, not on a live multi-client server. If live testing shows switching is unreliable, the documented safe alternative is two backend Paper instances behind Velocity (requires approval).
- Server-side 1.8-style combat does **not** imply 1.8 client support; only modern clients are supported.

## 6. GrimAC compatibility assessment (no install / no live test)

Verified public facts (GrimAC docs/wiki, GrimAnticheat/Grim):
- GrimAC 2.0 README states Minecraft 1.8–26.3; Hangar pinned versions `R1.8–1.21.11`; Java 17+; asynchronous/multithreaded movement simulation with per-player world replication and latency compensation.
- Public API: `ac.grim.grimac:GrimAPI:1.3.2.1` from `https://repo.grim.ac/snapshots` (`compileOnly`, do not shade). `GrimAPIProvider.get().getEventBus().get(FlagEvent.class)` receives flag events (frequently on Netty threads); `FlagEvent` is cancellable and handlers return the next cancelled state.
- **Compatibility with OCM 2.9.0 on Paper 1.21.11 is NOT claimed as tested.** Legitimate false-positive risks: 1.8-style reach/attack-range (`attack-range` module), altered knockback/attack frequency, and hit-immunity differences; GrimAC's latency compensation may also interact with teleports between arena zones.
- Policy: no bypass permissions, no global disables, no automatic rating voiding (`auto-void-ratings: false`) until live false-positive testing is performed. No GrimAC jar was downloaded or installed in this stage.

## 7. Verification status

- `./gradlew clean build --no-daemon`: **BUILD SUCCESSFUL**, 32/32 tests passing (0 failures, 0 errors).
- `@Tag("unit")` tests are pure Java (no Bukkit runtime): `ArenaValidatorTest`, `KitValidatorTest`, plus ELO/DB/Party tests.
- `@Tag("mock")` tests use Mockito static/instance mocks and a test-only mirror of the verified OCM API: `ArenaAllocationTest`, `KitManagerTest`, `IntegrationAdapterTest`. Mocks **do not** substitute for actual Paper server verification.
- Paper 1.21.11 compatibility, live OCM profile switching, and GrimAC tuning remain to be verified on a disposable server with real clients.
