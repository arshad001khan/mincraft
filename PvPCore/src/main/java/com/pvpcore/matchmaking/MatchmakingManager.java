package com.pvpcore.matchmaking;

import com.pvpcore.config.ConfigurationManager;
import com.pvpcore.match.MatchManager;
import com.pvpcore.model.*;
import com.pvpcore.party.PartyManager;
import com.pvpcore.ranking.RankingManager;
import com.pvpcore.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Automatic queue matchmaking with MMR window expansion and private challenges. */
public final class MatchmakingManager {
    private static final int BASE_RATING_WINDOW = 100;
    private static final int WINDOW_PER_SECOND = 25;
    private static final int MAX_RATING_WINDOW = 600;
    private static final long CHALLENGE_TTL_MILLIS = 60_000L;

    private final JavaPlugin plugin;
    private final ConfigurationManager.Settings settings;
    private final MatchManager matches;
    private final PartyManager parties;
    private final RankingManager ranking;

    private final Map<QueueKey, List<QueueEntry>> queues = new ConcurrentHashMap<>();
    private final Map<UUID, QueueKey> queuedByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, Challenge> challengesByTarget = new ConcurrentHashMap<>();
    private final Map<UUID, Challenge> challengesBySender = new ConcurrentHashMap<>();

    public MatchmakingManager(JavaPlugin plugin, ConfigurationManager.Settings settings,
                              MatchManager matches, PartyManager parties, RankingManager ranking) {
        this.plugin = plugin;
        this.settings = settings;
        this.matches = matches;
        this.parties = parties;
        this.ranking = ranking;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public record QueueKey(QueueType type, CombatProfile profile) {
    }

    private record QueueEntry(UUID uuid, long joinedAt, int rating) {
    }

    public record Challenge(UUID sender, UUID target, QueueType type,
                            CombatProfile profile, long createdAt) {
    }

    public boolean joinQueue(Player player, QueueType type, CombatProfile profile) {
        if (matches.matchOf(player.getUniqueId()).isPresent()) {
            Messages.send(player, settings.prefix(), "<red>Leave your current match first.</red>");
            return false;
        }
        if (queuedByPlayer.containsKey(player.getUniqueId())) {
            Messages.send(player, settings.prefix(), "<red>You are already in a queue.</red>");
            return false;
        }
        var party = parties.partyOf(player.getUniqueId());
        if (type.teamSize() > 2 && party.isPresent() && party.get().size() > type.teamSize() / 2) {
            Messages.send(player, settings.prefix(), "<red>Party is too large for " + type + ".</red>");
            return false;
        }
        Collection<UUID> members = party.isPresent()
                ? party.get().members() : List.of(player.getUniqueId());
        QueueKey key = new QueueKey(type, profile);
        for (UUID member : members) {
            if (Bukkit.getPlayer(member) == null) continue;
            int rating = type.ranked()
                    ? ranking.snapshot(member, type).rating()
                    : settings.startingRating();
            queues.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new QueueEntry(member, System.currentTimeMillis(), rating));
            queuedByPlayer.put(member, key);
        }
        Messages.send(player, settings.prefix(),
                "<green>Joined queue <yellow>" + type + "</yellow> (" + profile + ")</green>");
        return true;
    }

    public void leaveQueue(UUID uuid) {
        QueueKey key = queuedByPlayer.remove(uuid);
        if (key == null) return;
        queues.computeIfPresent(key, (ignored, list) -> {
            list.removeIf(e -> e.uuid().equals(uuid));
            return list;
        });
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            Messages.send(player, settings.prefix(), "<gray>Left queue.</gray>");
        }
    }

    public boolean challenge(Player sender, Player target, QueueType type, CombatProfile profile) {
        if (type.isTeamMode()) {
            Messages.send(sender, settings.prefix(), "<red>Private challenges support 1v1 only.</red>");
            return false;
        }
        if (matches.matchOf(sender.getUniqueId()).isPresent()
                || matches.matchOf(target.getUniqueId()).isPresent()) {
            Messages.send(sender, settings.prefix(), "<red>A player is already in a match.</red>");
            return false;
        }
        Challenge c = new Challenge(sender.getUniqueId(), target.getUniqueId(),
                type, profile, System.currentTimeMillis());
        challengesByTarget.put(target.getUniqueId(), c);
        challengesBySender.put(sender.getUniqueId(), c);
        Messages.send(sender, settings.prefix(),
                "<green>Challenge sent to <yellow>" + target.getName() + "</yellow>.");
        Messages.send(target, settings.prefix(),
                "<yellow>" + sender.getName() + "</yellow> challenged you to "
                + type + " (" + profile + "). Use /duel accept or /duel deny.");
        return true;
    }

    public boolean acceptChallenge(Player target) {
        Challenge c = challengesByTarget.remove(target.getUniqueId());
        if (c == null || System.currentTimeMillis() - c.createdAt() > CHALLENGE_TTL_MILLIS) {
            Messages.send(target, settings.prefix(), "<red>No pending challenge.</red>");
            return false;
        }
        challengesBySender.remove(c.sender(), c);
        Player sender = Bukkit.getPlayer(c.sender());
        if (sender == null) {
            Messages.send(target, settings.prefix(), "<red>Challenger is offline.</red>");
            return false;
        }
        leaveQueue(c.sender());
        leaveQueue(c.target());
        var result = matches.startMatch(List.of(
                new MatchManager.ParticipantRequest(c.sender(), 0, null),
                new MatchManager.ParticipantRequest(c.target(), 1, null)),
                c.type(), c.profile(), false);
        if (result.isEmpty()) {
            Messages.send(target, settings.prefix(), "<red>No free arena for this mode/combat style.</red>");
            return false;
        }
        return true;
    }

    public void denyChallenge(Player target) {
        Challenge c = challengesByTarget.remove(target.getUniqueId());
        if (c != null) {
            challengesBySender.remove(c.sender(), c);
            Player sender = Bukkit.getPlayer(c.sender());
            if (sender != null) {
                Messages.send(sender, settings.prefix(),
                        "<red>" + target.getName() + " declined your challenge.</red>");
            }
            Messages.send(target, settings.prefix(), "<gray>Challenge declined.</gray>");
        }
    }

    private void tick() {
        long now = System.currentTimeMillis();
        challengesByTarget.entrySet().removeIf(e -> now - e.getValue().createdAt() > CHALLENGE_TTL_MILLIS);

        for (var entry : List.copyOf(queues.entrySet())) {
            QueueKey key = entry.getKey();
            List<QueueEntry> waiting = entry.getValue();
            if (waiting.isEmpty()) {
                queues.remove(key, waiting);
                continue;
            }
            waiting.removeIf(e -> {
                if (e.joinedAt() > now) return true;
                Player p = Bukkit.getPlayer(e.uuid());
                if (p == null || matches.matchOf(e.uuid()).isPresent()) {
                    queuedByPlayer.remove(e.uuid());
                    return true;
                }
                return false;
            });
            int teamSize = key.type().teamSize();
            if (teamSize < 2) continue;
            int needed = teamSize * 2;
            if (waiting.size() < needed) continue;
            if (tryFormMatch(key, waiting, now, needed)) {
                queues.remove(key, waiting);
            }
        }
    }

    private boolean tryFormMatch(QueueKey key, List<QueueEntry> waiting, long now, int needed) {
        QueueEntry anchor = waiting.getFirst();
        int waitedSeconds = (int) Math.max(0, (now - anchor.joinedAt()) / 1000);
        int window = key.type().ranked()
                ? Math.min(MAX_RATING_WINDOW, BASE_RATING_WINDOW + waitedSeconds * WINDOW_PER_SECOND)
                : Integer.MAX_VALUE;

        List<QueueEntry> candidates = new ArrayList<>(waiting);
        candidates.sort(Comparator.comparingInt(e -> Math.abs(e.rating() - anchor.rating())));
        List<QueueEntry> selected = new ArrayList<>();
        for (QueueEntry candidate : candidates) {
            if (Math.abs(candidate.rating() - anchor.rating()) <= window) {
                selected.add(candidate);
                if (selected.size() == needed) break;
            }
        }
        if (selected.size() < needed) return false;

        // Balance teams by rating for 2v2 / 4v4; simple alternate for 1v1
        int teamSize = key.type().teamSize() / 2;
        selected.sort(Comparator.comparingInt(QueueEntry::rating).reversed());
        List<MatchManager.ParticipantRequest> requests = new ArrayList<>();
        for (int i = 0; i < selected.size(); i++) {
            QueueEntry e = selected.get(i);
            int teamId = teamSize == 1 ? (i % 2) : ((i / teamSize) % 2);
            requests.add(new MatchManager.ParticipantRequest(e.uuid(), teamId, null));
            queuedByPlayer.remove(e.uuid());
        }
        boolean started = matches.startMatch(requests, key.type(), key.profile(),
                key.type().ranked()).isPresent();
        if (!started) {
            for (MatchManager.ParticipantRequest r : requests) {
                queuedByPlayer.put(r.uuid(), key);
            }
        }
        return started;
    }

    public int queuedCount() {
        return queuedByPlayer.size();
    }
}
