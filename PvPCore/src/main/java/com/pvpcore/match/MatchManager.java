package com.pvpcore.match;

import com.pvpcore.arena.ArenaManager;
import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.database.Repository;
import com.pvpcore.integration.IntegrationAdapter;
import com.pvpcore.kit.KitManager;
import com.pvpcore.leaderboard.LeaderboardManager;
import com.pvpcore.model.*;
import com.pvpcore.ranking.RankingManager;
import com.pvpcore.stats.StatisticsManager;
import com.pvpcore.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Authoritative match lifecycle, result validation, and complete player-state restoration. */
public final class MatchManager {
    private final JavaPlugin plugin;
    private final ConfigurationManager.Settings settings;
    private final ArenaManager arenas;
    private final KitManager kits;
    private final IntegrationAdapter integration;
    private final RankingManager ranking;
    private final StatisticsManager statistics;
    private final LeaderboardManager leaderboards;
    private final Repository repository;

    private final Map<UUID, MatchRecord> matchesById = new ConcurrentHashMap<>();
    private final Map<UUID, MatchRecord> matchesByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, ArenaManager.ArenaInstance> arenaByMatch = new ConcurrentHashMap<>();
    private final Map<UUID, ArenaManager.ArenaInstance> arenaByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerStateSnapshot> stateSnapshots = new ConcurrentHashMap<>();
    private final Map<UUID, Long> spawnProtectionUntil = new ConcurrentHashMap<>();
    private final Map<CombatProfile, MatchRecord> ffaMatches = new ConcurrentHashMap<>();
    private final Map<CombatProfile, ArenaManager.ArenaInstance> ffaArenas = new ConcurrentHashMap<>();
    private final Map<UUID, CombatProfile> ffaByPlayer = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger ffaTeamCounter =
            new java.util.concurrent.atomic.AtomicInteger(100);

    public MatchManager(JavaPlugin plugin, ConfigurationManager.Settings settings,
                        ArenaManager arenas, KitManager kits, IntegrationAdapter integration,
                        RankingManager ranking, StatisticsManager statistics,
                        LeaderboardManager leaderboards, Repository repository) {
        this.plugin = plugin;
        this.settings = settings;
        this.arenas = arenas;
        this.kits = kits;
        this.integration = integration;
        this.ranking = ranking;
        this.statistics = statistics;
        this.leaderboards = leaderboards;
        this.repository = repository;

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tickActiveMatches, 20L, 20L);
    }

    public record ParticipantRequest(UUID uuid, int teamId, String kitId) {
    }

    /** Validate queue format and participant layout before allocating any arena. */
    public Optional<String> validateRequests(List<ParticipantRequest> requests, QueueType queueType) {
        if (requests == null || requests.isEmpty()) {
            return Optional.of("No participants supplied");
        }
        int expected = queueType.expectedParticipants();
        if (expected > 0 && requests.size() != expected) {
            return Optional.of(queueType + " requires exactly " + expected
                    + " participants but received " + requests.size());
        }
        Set<UUID> unique = new HashSet<>();
        for (ParticipantRequest request : requests) {
            if (request == null || request.uuid() == null) {
                return Optional.of("Null participant request");
            }
            if (!unique.add(request.uuid())) {
                return Optional.of("Duplicate participant " + request.uuid());
            }
            if (queueType.format() == ArenaFormat.FFA) {
                if (request.teamId() < 100) {
                    return Optional.of("FFA participant requires unique team id >= 100");
                }
            } else if (request.teamId() != 0 && request.teamId() != 1) {
                return Optional.of("Invalid team id " + request.teamId() + " for " + queueType);
            }
        }
        if (queueType.isTeamMode()) {
            int teamSize = queueType.teamSize() / 2;
            long team0 = requests.stream().filter(r -> r.teamId() == 0).count();
            long team1 = requests.stream().filter(r -> r.teamId() == 1).count();
            if (team0 != teamSize || team1 != teamSize) {
                return Optional.of(queueType + " requires " + teamSize
                        + " players per team (got " + team0 + " vs " + team1 + ")");
            }
        }
        return Optional.empty();
    }

    public Optional<MatchRecord> startMatch(List<ParticipantRequest> requests,
                                            QueueType queueType, CombatProfile profile,
                                            boolean ranked) {
        Optional<String> validationError = validateRequests(requests, queueType);
        if (validationError.isPresent()) {
            plugin.getLogger().warning("Refusing to start " + queueType + ": " + validationError.get());
            return Optional.empty();
        }
        ArenaFormat format = queueType.format();
        int requiredSpawns = requests.size();
        var arenaOpt = arenas.allocate(format, queueType.mode(), profile, requiredSpawns);
        if (arenaOpt.isEmpty()) {
            plugin.getLogger().warning("No free arena supporting " + format
                    + " (" + requiredSpawns + " spawns) for " + queueType + "/" + profile);
            return Optional.empty();
        }
        ArenaManager.ArenaInstance arena = arenaOpt.get();
        if (!arena.definition().supports(format)
                || arena.definition().spawns().size() < requiredSpawns) {
            plugin.getLogger().warning("Arena " + arena.definition().id()
                    + " does not support " + format + " with " + requiredSpawns + " spawns");
            arenas.release(arena);
            return Optional.empty();
        }
        if (integration.isCombatProfileRequired() && !integration.supportsProfile(profile)) {
            plugin.getLogger().warning("Refusing to start " + queueType + ": required combat profile "
                    + profile + " cannot be applied (OCM service/modeset unavailable)");
            arenas.release(arena);
            return Optional.empty();
        }
        MatchRecord match = new MatchRecord(queueType, profile, arena.definition(), ranked);
        match.state(MatchState.COUNTDOWN);
        arena.matchId(match.id());
        arenaByMatch.put(match.id(), arena);

        Map<Integer, Integer> teamSpawnIndex = new HashMap<>();
        Set<Location> usedSpawns = new HashSet<>();
        for (ParticipantRequest request : requests) {
            Player player = Bukkit.getPlayer(request.uuid());
            if (player == null || !player.isOnline()) {
                return abortMatch(match, arena, "participant offline: " + request.uuid());
            }
            KitDefinition kit = request.kitId() == null
                    ? kits.defaultKit(queueType.mode(), profile).orElse(null)
                    : kits.kit(request.kitId()).orElse(null);
            if (kit == null) {
                plugin.getLogger().warning("No kit for " + queueType + "/" + profile);
                return abortMatch(match, arena, "no kit available");
            }
            int spawnIdx = teamSpawnIndex.getOrDefault(request.teamId(), 0);
            teamSpawnIndex.put(request.teamId(), spawnIdx + 1);
            Location spawn;
            try {
                spawn = arena.spawn(request.teamId(), spawnIdx);
            } catch (IllegalArgumentException e) {
                return abortMatch(match, arena, e.getMessage());
            }
            if (!usedSpawns.add(spawn)) {
                return abortMatch(match, arena, "duplicate spawn assignment for team "
                        + request.teamId() + " index " + spawnIdx);
            }

            ParticipantStats stats = new ParticipantStats(player.getUniqueId(),
                    request.teamId(), kit.id());
            match.participants().add(stats);
            arena.participantIds().add(player.getUniqueId());
            matchesByPlayer.put(player.getUniqueId(), match);
            arenaByPlayer.put(player.getUniqueId(), arena);
            kits.clearSnapshot(player.getUniqueId());
            stateSnapshots.put(player.getUniqueId(), new PlayerStateSnapshot(player));

            if (!integration.applyCombatProfile(player, profile)
                    && integration.isCombatProfileRequired()) {
                plugin.getLogger().warning("Aborting match " + match.id()
                        + ": could not apply combat profile " + profile + " to " + player.getName());
                return abortMatch(match, arena, "combat profile application failed");
            }
            kits.apply(player, kit);
            player.setHealth(20.0);
            player.setFoodLevel(20);
            player.setSaturation(20.0F);
            player.setGameMode(org.bukkit.GameMode.SURVIVAL);
            player.teleport(spawn);
            if (queueType.mode() == GameMode.KITPVP) {
                spawnProtectionUntil.put(player.getUniqueId(),
                        System.currentTimeMillis() + 3_000L);
            }
            Messages.send(player, settings.prefix(),
                    "<gray>Match starting in <yellow>" + settings.countdownSeconds()
                            + "s</yellow> | " + arena.definition().name()
                            + " | <aqua>" + profile + "</aqua>");
        }
        matchesById.put(match.id(), match);
        runCountdown(match);
        return Optional.of(match);
    }

    /** Roll back every modified participant, all mappings, and the arena slot. */
    private Optional<MatchRecord> abortMatch(MatchRecord match,
                                             ArenaManager.ArenaInstance arena, String reason) {
        plugin.getLogger().warning("Match " + match.id() + " aborted: " + reason);
        for (ParticipantStats p : match.participants()) {
            restorePlayer(p.uuid());
        }
        match.state(MatchState.CANCELLED);
        matchesById.remove(match.id());
        arenaByMatch.remove(match.id());
        arenas.release(arena);
        return Optional.empty();
    }

    private void runCountdown(MatchRecord match) {
        int countdown = settings.countdownSeconds();
        new BukkitRunnable() {
            int remaining = countdown;

            @Override
            public void run() {
                if (match.state() != MatchState.COUNTDOWN) {
                    cancel();
                    return;
                }
                if (remaining <= 0) {
                    cancel();
                    match.state(MatchState.ACTIVE);
                    match.startedAt(System.currentTimeMillis());
                    for (ParticipantStats p : match.participants()) {
                        Player player = Bukkit.getPlayer(p.uuid());
                        if (player != null) {
                            Messages.send(player, settings.prefix(), "<green>FIGHT!</green>");
                        }
                    }
                    return;
                }
                for (ParticipantStats p : match.participants()) {
                    Player player = Bukkit.getPlayer(p.uuid());
                    if (player != null) {
                        Messages.send(player, settings.prefix(),
                                "<yellow>Countdown: " + remaining + "s</yellow>");
                    }
                }
                remaining--;
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    private void tickActiveMatches() {
        long now = System.currentTimeMillis();
        long limitMillis = settings.defaultTimeLimitSeconds() * 1000L;
        for (MatchRecord match : List.copyOf(matchesById.values())) {
            if (match.state() != MatchState.ACTIVE) continue;
            if (now - match.startedAt() >= limitMillis) {
                endMatch(match, -1, "TIMEOUT");
                continue;
            }
            if (match.queueType().isTeamMode() || match.queueType().teamSize() == 2) {
                int aliveTeams = 0;
                int lastAlive = -1;
                for (int teamId : Set.of(0, 1)) {
                    if (match.hasAliveTeam(teamId)) {
                        aliveTeams++;
                        lastAlive = teamId;
                    }
                }
                if (aliveTeams == 1) {
                    endMatch(match, lastAlive, "ELIMINATION");
                } else if (aliveTeams == 0) {
                    endMatch(match, -1, "DRAW");
                }
            }
        }
    }

    public void endMatch(MatchRecord match, int winnerSide, String reason) {
        if (match.state() == MatchState.ENDED || match.state() == MatchState.RESET
                || match.state() == MatchState.CANCELLED || match.state() == MatchState.RESULT_PENDING) {
            return;
        }
        match.state(MatchState.RESULT_PENDING);
        long now = System.currentTimeMillis();
        match.winnerSide(winnerSide);
        match.resultReason(reason);
        match.endedAt(now);
        match.durationTicks(match.startedAt() == 0 ? 0
                : (int) Math.min(Integer.MAX_VALUE, (now - match.startedAt()) / 50));

        List<String> flags = ranking.applyResult(match);
        if (!flags.isEmpty()) {
            match.validationFlags(String.join(",", flags));
        }
        statistics.applyMatch(match);
        repository.saveMatch(match);
        if (match.queueType().ranked()) {
            leaderboards.refreshAsync();
        }

        for (ParticipantStats p : match.participants()) {
            Player player = Bukkit.getPlayer(p.uuid());
            if (player != null) {
                String outcome = winnerSide == p.teamId() ? "<green>Victory"
                        : winnerSide == -1 ? "<yellow>Draw" : "<red>Defeat";
                Messages.send(player, settings.prefix(), outcome + "</yellow> (" + reason + ")");
                if (match.ranked()) {
                    Messages.send(player, settings.prefix(),
                            "<gray>Rating: " + p.ratingBefore() + " -> <yellow>"
                                    + p.ratingAfter() + "</yellow> ("
                                    + (p.ratingDelta() >= 0 ? "+" : "") + p.ratingDelta() + ")");
                }
            }
            restorePlayer(p.uuid());
        }
        match.state(MatchState.ENDED);
        matchesById.remove(match.id());
        ArenaManager.ArenaInstance instance = arenaByMatch.remove(match.id());
        if (instance != null) {
            plugin.getServer().getScheduler().runTask(plugin, () -> arenas.release(instance));
        }
    }

    /** Restore the complete original player state once, on the main thread. */
    public boolean restorePlayer(UUID uuid) {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(plugin, () -> restorePlayer(uuid));
            return false;
        }
        boolean hadMatch = matchesByPlayer.remove(uuid) != null;
        ArenaManager.ArenaInstance arena = arenaByPlayer.remove(uuid);
        if (arena != null) arena.releaseFfaSpawn(uuid);
        spawnProtectionUntil.remove(uuid);
        ffaByPlayer.remove(uuid);
        kits.clearSnapshot(uuid);
        PlayerStateSnapshot snapshot = stateSnapshots.remove(uuid);
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            integration.restoreCombatProfile(player);
        } else {
            integration.forgetPlayer(uuid);
        }
        return snapshot != null && player != null && snapshot.restore(player) || hadMatch;
    }

    /** Join or create the persistent KitPvP FFA arena for a combat profile. */
    public boolean joinFfa(Player player, CombatProfile profile) {
        UUID uuid = player.getUniqueId();
        if (matchesByPlayer.containsKey(uuid) || ffaByPlayer.containsKey(uuid)) {
            Messages.send(player, settings.prefix(), "<red>Leave your current match first.</red>");
            return false;
        }
        MatchRecord match = ffaMatches.computeIfAbsent(profile, p -> {
            var arenaOpt = arenas.allocate(ArenaFormat.FFA, GameMode.KITPVP, p,
                    settings.ffaMinimumSpawns());
            if (arenaOpt.isEmpty()) return null;
            ArenaManager.ArenaInstance arena = arenaOpt.get();
            ffaArenas.put(p, arena);
            MatchRecord record = new MatchRecord(QueueType.KITPVP_FFA, p, arena.definition(), false);
            record.state(MatchState.ACTIVE);
            record.startedAt(System.currentTimeMillis());
            return record;
        });
        if (match == null) {
            Messages.send(player, settings.prefix(), "<red>No free KitPvP arena for this combat style.</red>");
            return false;
        }
        if (integration.isCombatProfileRequired() && !integration.supportsProfile(profile)) {
            Messages.send(player, settings.prefix(), "<red>Required combat profile unavailable.</red>");
            if (match.participants().isEmpty()) {
                ffaMatches.remove(profile);
                ArenaManager.ArenaInstance empty = ffaArenas.remove(profile);
                if (empty != null) arenas.release(empty);
            }
            return false;
        }
        ArenaManager.ArenaInstance arena = ffaArenas.get(profile);
        KitDefinition kit = kits.defaultKit(GameMode.KITPVP, profile).orElse(null);
        if (arena == null || kit == null) return false;
        Optional<Location> ffaSpawn = arena.reserveFfaSpawn(uuid);
        if (ffaSpawn.isEmpty()) {
            Messages.send(player, settings.prefix(), "<red>KitPvP FFA arena is full.</red>");
            if (match.participants().isEmpty()) {
                ffaMatches.remove(profile);
                ffaArenas.remove(profile);
                arenas.release(arena);
            }
            return false;
        }
        int teamId = ffaTeamCounter.incrementAndGet();
        ParticipantStats stats = new ParticipantStats(uuid, teamId, kit.id());
        match.participants().add(stats);
        arena.participantIds().add(uuid);
        matchesByPlayer.put(uuid, match);
        arenaByPlayer.put(uuid, arena);
        ffaByPlayer.put(uuid, profile);
        kits.clearSnapshot(uuid);
        stateSnapshots.put(uuid, new PlayerStateSnapshot(player));
        if (!integration.applyCombatProfile(player, profile)
                && integration.isCombatProfileRequired()) {
            Messages.send(player, settings.prefix(), "<red>Required combat profile unavailable.</red>");
            leaveFfa(player);
            return false;
        }
        kits.apply(player, kit);
        player.setHealth(20.0);
        player.setFoodLevel(20);
        player.teleport(ffaSpawn.get());
        spawnProtectionUntil.put(uuid, System.currentTimeMillis() + 3_000L);
        Messages.send(player, settings.prefix(),
                "<green>KitPvP FFA (" + profile + ") — /pvpcore leave to exit.</green>");
        return true;
    }

    public void leaveFfa(Player player) {
        UUID uuid = player.getUniqueId();
        CombatProfile profile = ffaByPlayer.remove(uuid);
        if (profile == null) return;
        MatchRecord match = ffaMatches.get(profile);
        if (match != null) {
            match.participants().removeIf(p -> p.uuid().equals(uuid));
            if (match.participants().isEmpty()) {
                match.endedAt(System.currentTimeMillis());
                match.resultReason("FFA_CLOSED");
                match.state(MatchState.ENDED);
                ffaMatches.remove(profile);
                matchesById.remove(match.id());
                ArenaManager.ArenaInstance arena = ffaArenas.remove(profile);
                if (arena != null) {
                    plugin.getServer().getScheduler().runTask(plugin, () -> arenas.release(arena));
                }
            }
        }
        restorePlayer(uuid);
    }

    public boolean isFfa(UUID uuid) {
        return ffaByPlayer.containsKey(uuid);
    }

    public boolean isInPvPActivity(UUID uuid) {
        return matchesByPlayer.containsKey(uuid);
    }

    public Optional<MatchRecord> matchOf(UUID uuid) {
        return Optional.ofNullable(matchesByPlayer.get(uuid));
    }

    public Optional<ArenaManager.ArenaInstance> arenaForPlayer(UUID uuid) {
        return Optional.ofNullable(arenaByPlayer.get(uuid));
    }

    public java.util.Collection<ArenaManager.ArenaInstance> activeArenas() {
        return java.util.Set.copyOf(arenaByPlayer.values());
    }

    public boolean isSpawnProtected(Player player) {
        Long until = spawnProtectionUntil.get(player.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }

    /**
     * Explicit damage verdict. FFA is evaluated separately: every FFA participant
     * is their own team, so only different participants may damage each other.
     */
    public DamageDecision evaluateDamage(Player victim, Player attacker) {
        MatchRecord victimMatch = matchesByPlayer.get(victim.getUniqueId());
        MatchRecord attackerMatch = attacker == null
                ? null : matchesByPlayer.get(attacker.getUniqueId());
        if (victimMatch == null) {
            return attackerMatch == null ? DamageDecision.NOT_IN_PVP
                    : DamageDecision.CANCEL_OUTSIDE_MATCH;
        }
        if (victimMatch.state() != MatchState.ACTIVE
                || attackerMatch != victimMatch
                || attackerMatch.state() != MatchState.ACTIVE) {
            return DamageDecision.CANCEL_OUTSIDE_MATCH;
        }
        if (isSpawnProtected(victim)) {
            return DamageDecision.CANCEL_SPAWN_PROTECTION;
        }
        ParticipantStats victimStats = victimMatch.participant(victim.getUniqueId());
        ParticipantStats attackerStats = victimMatch.participant(attacker.getUniqueId());
        if (victimStats == null || attackerStats == null
                || victimStats.teamId() == attackerStats.teamId()) {
            return DamageDecision.CANCEL_FRIENDLY_FIRE;
        }
        if (victimMatch.queueType() == QueueType.KITPVP_FFA
                && !ffaByPlayer.containsKey(victim.getUniqueId())) {
            return DamageDecision.CANCEL_OUTSIDE_MATCH;
        }
        return DamageDecision.ALLOW;
    }

    /** Evaluate and, only when ALLOW, record authoritative damage statistics. */
    public DamageDecision handleDamage(Player victim, Player attacker, double amount) {
        DamageDecision decision = evaluateDamage(victim, attacker);
        if (decision != DamageDecision.ALLOW) return decision;
        MatchRecord match = matchesByPlayer.get(victim.getUniqueId());
        ParticipantStats victimStats = match.participant(victim.getUniqueId());
        ParticipantStats attackerStats = match.participant(attacker.getUniqueId());
        attackerStats.addDamageDealt(amount);
        victimStats.addDamageTaken(amount);
        return decision;
    }

    /** Handle a PvPCore match death; returns true when the victim belongs to a match. */
    public boolean handleDeath(Player victim, Player killer) {
        MatchRecord match = matchesByPlayer.get(victim.getUniqueId());
        if (match == null || match.state() != MatchState.ACTIVE) return false;
        ParticipantStats victimStats = match.participant(victim.getUniqueId());
        if (victimStats == null) return false;
        victimStats.deaths(victimStats.deaths() + 1);
        ParticipantStats killerStats = killer == null ? null : match.participant(killer.getUniqueId());
        if (killerStats != null && !killerStats.uuid().equals(victimStats.uuid())) {
            killerStats.kills(killerStats.kills() + 1);
        }
        if (match.queueType() == QueueType.KITPVP_FFA) {
            statistics.recordDeath(victim.getUniqueId(), GameMode.KITPVP);
            if (killerStats != null) {
                statistics.recordKill(killerStats.uuid(), GameMode.KITPVP);
            }
            respawnFfaParticipant(victim, victimStats);
        } else if (match.queueType().mode() == GameMode.KITPVP
                && match.queueType() != QueueType.KITPVP_TEAM) {
            respawnFfaParticipant(victim, victimStats);
        } else if (!match.hasAliveTeam(victimStats.teamId())) {
            int otherTeam = 1 - victimStats.teamId();
            if (match.hasAliveTeam(otherTeam)) {
                endMatch(match, otherTeam, "ELIMINATION");
            } else {
                endMatch(match, -1, "DRAW");
            }
        }
        return true;
    }

    private void respawnFfaParticipant(Player victim, ParticipantStats victimStats) {
        KitDefinition kit = kits.kit(victimStats.kitId()).orElse(null);
        ArenaManager.ArenaInstance arena = arenaByPlayer.get(victim.getUniqueId());
        UUID uuid = victim.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!victim.isOnline() || !matchesByPlayer.containsKey(uuid)) return;
            if (kit != null) kits.apply(victim, kit);
            victim.setHealth(20.0);
            victim.setFoodLevel(20);
            if (arena != null) {
                arena.ffaSpawnFor(uuid).or(() -> arena.reserveFfaSpawn(uuid))
                        .ifPresent(victim::teleport);
            }
            spawnProtectionUntil.put(uuid, System.currentTimeMillis() + 3_000L);
        }, 40L);
    }

    public void handleQuit(Player player) {
        if (ffaByPlayer.containsKey(player.getUniqueId())) {
            leaveFfa(player);
            return;
        }
        MatchRecord match = matchesByPlayer.get(player.getUniqueId());
        if (match != null) {
            ParticipantStats p = match.participant(player.getUniqueId());
            if (p != null) p.disconnected(true);
            if (match.state() == MatchState.ACTIVE || match.state() == MatchState.COUNTDOWN) {
                int otherTeam = p == null ? -1 : 1 - p.teamId();
                endMatch(match, otherTeam, "FORFEIT");
            }
        }
        restorePlayer(player.getUniqueId());
    }

    public void forfeit(Player player) {
        if (ffaByPlayer.containsKey(player.getUniqueId())) {
            leaveFfa(player);
            return;
        }
        MatchRecord match = matchesByPlayer.get(player.getUniqueId());
        if (match != null) {
            ParticipantStats p = match.participant(player.getUniqueId());
            int otherTeam = p == null ? -1 : 1 - p.teamId();
            endMatch(match, otherTeam, "FORFEIT");
        }
    }

    /** Safe shutdown: restore online participants on the main thread and clear snapshots. */
    public void shutdown() {
        for (UUID uuid : List.copyOf(stateSnapshots.keySet())) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                restorePlayer(uuid);
            } else {
                stateSnapshots.remove(uuid);
                integration.forgetPlayer(uuid);
                kits.clearSnapshot(uuid);
            }
        }
        matchesById.clear();
        matchesByPlayer.clear();
        arenaByMatch.clear();
        arenaByPlayer.clear();
        spawnProtectionUntil.clear();
        ffaMatches.clear();
        ffaArenas.clear();
        ffaByPlayer.clear();
    }

    public int activeMatchCount() {
        return matchesById.size();
    }
}
