# SECURITY_PLAN.md — Threat Model and Controls

**Status:** Planning blueprint (no implementation).
**Locked decisions:** Paper 1.21.11 / Java 21 · SQLite WAL + Flyway · OldCombatMechanics adapter · Self-managed VPS + Docker Compose.

## 1. Identity and authentication

- `online-mode=true` mandatory; Mojang session authentication only.
- **Never** implement authentication bypasses, offline-mode fallback, or cracked-client access.
- UUIDs are the sole identity key for stats, ratings, parties, and punishments.

## 2. Permission management and roles

| Role | Allowed | Explicitly denied |
|---|---|---|
| `player` | Queue, kit select, party, private challenge, view stats/leaderboard | Any `pvpcore.admin.*` or `pvpcore.mod.*` |
| `moderator` | Inspect match, mute/kick, review anti-cheat alerts, view audit log | Grant ranks, edit DB/config, void ratings beyond configured limit, op |
| `admin` | Full `pvpcore.admin.*`, config reload, rating void, punishment management | — |
| Console | Destructive operations (DB migration, backups, shutdown) | — |

- LuckPerms is the permission source of truth; least-privilege groups; no wildcard for moderators.
- Permission checks enforced in **both** command handlers and underlying service/event layers (defense in depth).
- GUI/click actions re-validated server-side; never trust client-sent slot or item data.

## 3. Anti-cheat integration

- GrimAC (pinned compatible build for 1.21.11) as the primary anti-cheat; no bypass permissions for any player or staff account.
- Alerts routed to staff channel; per-match flags stored on `MATCHES.validation_flags`.
- Ranked rating is voided on confirmed high-confidence flags or pending manual review; configurable threshold.
- OCM ↔ GrimAC knockback/reach interaction must be live-tested before enabling automated voiding to avoid false positives.

## 4. Match result validation

- Server-authoritative only: kills, damage, winner, and stats derived from server events; client never submits an outcome.
- Validation checks before applying rating/stats:
  - `match_id` uniqueness / idempotency (no double payout).
  - All participants were eligible, online/authorized in the match, and belonged to expected teams.
  - Minimum match duration and plausible damage/kill bounds.
  - Win condition matches the configured rule (elimination, forfeit, timeout).
  - Anti-cheat flags and punishment state reviewed.
- Forfeit/disconnect rules deterministic and logged with `result_reason`.

## 5. Database protection

- Parameterized/prepared statements only; no string-concatenated SQL.
- SQLite file permissions restricted to the server process user; DB directory excluded from web/public shares.
- Credentials and backup encryption keys supplied via environment/secret store, never committed to Git.
- Admin actions (rating void, punishment, config reload) recorded in an audit log with actor, target, timestamp, reason.
- Input bounds on all command arguments and stored strings.

## 6. Backup strategy

- Automated daily SQLite online backup + mandatory pre-migration backup.
- Retention: 7-day rolling + monthly archive; encrypted, stored off-host.
- Documented restore procedure and periodic restore drill (verified in Stage 7).
- World/arena templates and `plugins/PvPCore/config` versioned in Git (without secrets).

## 7. Command security

- Strict argument parsing, numeric bounds, enum allowlists, per-command cooldowns, permission-filtered tab completion.
- Disable or restrict dangerous vanilla commands (e.g. `/op`, `/stop`, `/give` for players); no reliance on OP for gameplay.
- Rate limits on queue join, party invites, and private challenge creation.
- Staff commands log actor + target + reason; destructive commands require confirmation or console.

## 8. Plugin security

- Minimal plugin set: PvPCore, OldCombatMechanics, GrimAC, LuckPerms, optional PlaceholderAPI.
- Verify publisher/source and exact 1.21.11 compatibility before adoption; pin versions and SHA-256 checksums.
- Avoid unmaintained plugins, untrusted downloads, and unaudited NMS/reflection.
- Update policy: test in disposable Codespace with OCM ↔ GrimAC regression checks before production.

## 9. Arena isolation

- Match-scoped damage/team rules; spectators cannot interact with participants or blocks.
- Cross-arena block edits, item drops, pickups, and trades denied.
- Per-match inventory snapshot/restore; block-change diff log restores only that arena's changes.
- Entity/projectile caps to prevent grief-by-entity and crystal/TNT lag attacks.
