package com.pvpcore.party;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory party state for group queues and private challenges. */
public final class PartyManager {
    private final Map<UUID, Party> partiesByMember = new ConcurrentHashMap<>();

    public Optional<Party> partyOf(UUID uuid) {
        return Optional.ofNullable(partiesByMember.get(uuid));
    }

    public Party create(UUID leader) {
        if (partiesByMember.containsKey(leader)) {
            return partiesByMember.get(leader);
        }
        Party party = new Party(leader);
        partiesByMember.put(leader, party);
        return party;
    }

    public boolean invite(UUID inviter, UUID invitee) {
        Party party = partiesByMember.get(inviter);
        if (party == null || !party.leader().equals(inviter) || party.members().size() >= 4) {
            return false;
        }
        party.invites().add(invitee);
        return true;
    }

    public Optional<Party> join(UUID invitee, UUID inviter) {
        Party party = partiesByMember.get(inviter);
        if (party == null || !party.invites().remove(invitee)) {
            return Optional.empty();
        }
        if (partiesByMember.containsKey(invitee)) {
            return Optional.empty();
        }
        party.members().add(invitee);
        partiesByMember.put(invitee, party);
        return Optional.of(party);
    }

    public void leave(UUID uuid) {
        Party party = partiesByMember.remove(uuid);
        if (party == null) return;
        party.members().remove(uuid);
        party.invites().remove(uuid);
        if (party.members().isEmpty()) {
            disband(party);
        } else if (party.leader().equals(uuid)) {
            party.setLeader(party.members().iterator().next());
        }
    }

    public void disband(UUID uuid) {
        Party party = partiesByMember.get(uuid);
        if (party != null) disband(party);
    }

    private void disband(Party party) {
        for (UUID member : List.copyOf(party.members())) {
            partiesByMember.remove(member, party);
        }
        party.members().clear();
        party.invites().clear();
    }

    public static final class Party {
        private UUID leader;
        private final Set<UUID> members = new LinkedHashSet<>();
        private final Set<UUID> invites = new HashSet<>();

        Party(UUID leader) {
            this.leader = leader;
            members.add(leader);
        }

        public UUID leader() { return leader; }
        public void setLeader(UUID value) { this.leader = value; }
        public Set<UUID> members() { return members; }
        public Set<UUID> invites() { return invites; }
        public int size() { return members.size(); }
    }
}
