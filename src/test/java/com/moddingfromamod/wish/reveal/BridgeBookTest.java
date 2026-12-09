package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Which pillars a bridge of light joins, and that it survives one side committing and re-forming. */
class BridgeBookTest {

    private static final UUID APPRENTICE = new UUID(0, 1);
    private static final UUID MAGICIAN = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);

    private static BridgeBook.Top top(UUID owner, UUID wish, double x, double z) {
        return new BridgeBook.Top(owner, wish, "overworld", x, 70, z, 0x4FE6FF);
    }

    @Test
    void twoWishersNearEachOtherAreJoinedAndOneWisherAloneIsNot() {
        BridgeBook b = new BridgeBook();
        UUID w1 = new UUID(1, 1), w2 = new UUID(1, 2), w3 = new UUID(1, 3);
        var ch = b.update(List.of(top(APPRENTICE, w1, 0, 0), top(APPRENTICE, w3, 4, 0)), 0);
        assertTrue(ch.formed().isEmpty(), "one wisher's two pillars are not bridged");
        ch = b.update(List.of(top(APPRENTICE, w1, 0, 0), top(MAGICIAN, w2, 8, 0)), 2);
        assertEquals(1, ch.formed().size());
        assertEquals(1, b.bridges().size());
        ch = b.update(List.of(top(APPRENTICE, w1, 0, 0), top(MAGICIAN, w2, 8, 0)), 4);
        assertTrue(ch.formed().isEmpty() && ch.moved().isEmpty() && ch.gone().isEmpty(), "nothing changed, nothing redrawn");
    }

    @Test
    void tooFarApartOrInAnotherWorldIsNoBridge() {
        BridgeBook b = new BridgeBook();
        b.update(List.of(top(APPRENTICE, new UUID(1, 1), 0, 0), top(MAGICIAN, new UUID(1, 2), 25, 0)), 0);
        assertTrue(b.bridges().isEmpty(), "25 blocks is past the 24-block range");
        b.update(List.of(top(APPRENTICE, new UUID(1, 1), 0, 0),
                new BridgeBook.Top(MAGICIAN, new UUID(1, 2), "the_end", 3, 70, 0, 1)), 2);
        assertTrue(b.bridges().isEmpty(), "another world");
        b.update(List.of(top(APPRENTICE, new UUID(1, 1), 0, 0), top(MAGICIAN, new UUID(1, 2), 16, 16)), 4);
        assertEquals(1, b.bridges().size(), "22.6 blocks on the diagonal is in range");
    }

    @Test
    void theApprenticeCommitsAndReRisesBesideTheMagicianAndTheBridgeHolds() {
        BridgeBook b = new BridgeBook();
        UUID quick1 = new UUID(2, 3), quick2 = new UUID(2, 4), slow = new UUID(2, 40);
        b.update(List.of(top(APPRENTICE, quick1, 0, 0), top(MAGICIAN, slow, 6, 0)), 0);
        assertEquals(1, b.bridges().size());
        // The first quick wish commits (its item handoff takes the pillar): the end holds where it was
        b.committed(APPRENTICE);
        var ch = b.update(List.of(top(MAGICIAN, slow, 6, 0)), 2);
        assertTrue(ch.gone().isEmpty(), "a committing side keeps its bridge");
        assertTrue(b.bridges().values().iterator().next().holding());
        ch = b.update(List.of(top(MAGICIAN, slow, 6, 0)), 2 + PillarLook.BRIDGE_GRACE - 10);
        assertTrue(ch.gone().isEmpty(), "still within the grace");
        // A second quick wish rises a little to the side: the end re-forms on the new pillar
        ch = b.update(List.of(top(APPRENTICE, quick2, 1, 2), top(MAGICIAN, slow, 6, 0)), 2 + PillarLook.BRIDGE_GRACE - 8);
        assertEquals(1, ch.moved().size(), "the end moved to the new pillar");
        assertTrue(ch.formed().isEmpty(), "the same bridge, not a new one");
        BridgeBook.Bridge br = b.bridges().values().iterator().next();
        assertFalse(br.holding());
        assertEquals(quick2, (br.a.equals(APPRENTICE) ? br.endA : br.endB).wish());
        assertEquals(0, br.born, "it is the bridge from the start");
    }

    @Test
    void aSideThatCommittedAndNeverCameBackLetsGoAfterTheGrace() {
        BridgeBook b = new BridgeBook();
        b.update(List.of(top(APPRENTICE, new UUID(3, 1), 0, 0), top(MAGICIAN, new UUID(3, 2), 6, 0)), 0);
        b.committed(APPRENTICE);
        b.update(List.of(top(MAGICIAN, new UUID(3, 2), 6, 0)), 2);
        var ch = b.update(List.of(top(MAGICIAN, new UUID(3, 2), 6, 0)), 2 + PillarLook.BRIDGE_GRACE + 2);
        assertEquals(1, ch.gone().size());
        assertTrue(b.bridges().isEmpty());
    }

    @Test
    void aSideThatWasStoppedOrCancelledGoesAtOnce() {
        BridgeBook b = new BridgeBook();
        b.update(List.of(top(APPRENTICE, new UUID(4, 1), 0, 0), top(MAGICIAN, new UUID(4, 2), 6, 0)), 0);
        var ch = b.update(List.of(top(MAGICIAN, new UUID(4, 2), 6, 0)), 2);
        assertEquals(1, ch.gone().size(), "no commit: a stop takes the bridge down at once");
        b.update(List.of(top(APPRENTICE, new UUID(4, 1), 0, 0), top(MAGICIAN, new UUID(4, 2), 6, 0)), 4);
        b.committed(APPRENTICE);
        b.committed(MAGICIAN);
        ch = b.update(List.of(), 6);
        assertEquals(1, ch.gone().size(), "both sides gone: no bridge between nothing");
    }

    @Test
    void aWisherWhoLeavesTakesTheirBridgesAndACrowdIsCapped() {
        BridgeBook b = new BridgeBook();
        b.update(List.of(top(APPRENTICE, new UUID(5, 1), 0, 0), top(MAGICIAN, new UUID(5, 2), 6, 0),
                top(THIRD, new UUID(5, 3), 3, 5)), 0);
        assertEquals(3, b.bridges().size(), "three wishers: three pairs");
        assertEquals(2, b.dropOwner(MAGICIAN).size());
        assertEquals(1, b.bridges().size());
        BridgeBook crowd = new BridgeBook();
        List<BridgeBook.Top> many = new java.util.ArrayList<>();
        for (int i = 0; i < 8; i++) {
            many.add(top(new UUID(9, i), new UUID(8, i), i * 2, 0));
        }
        crowd.update(many, 0);
        assertEquals(PillarLook.MAX_BRIDGES, crowd.bridges().size(), "eight wishers: the nearest pairs, capped");
    }
}
