package com.pvpcore.party;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PartyManagerTest {
    @Test
    void inviteJoinAndLeave() {
        PartyManager pm = new PartyManager();
        UUID leader = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        pm.create(leader);
        assertTrue(pm.invite(leader, member));
        assertTrue(pm.join(member, leader).isPresent());
        assertEquals(2, pm.partyOf(leader).orElseThrow().size());
        assertEquals(pm.partyOf(leader).orElseThrow(), pm.partyOf(member).orElseThrow());

        pm.leave(leader);
        assertEquals(1, pm.partyOf(member).orElseThrow().size());
        assertEquals(member, pm.partyOf(member).orElseThrow().leader());
        pm.leave(member);
        assertTrue(pm.partyOf(member).isEmpty());
    }
}
