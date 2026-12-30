package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** A camera for the wishes that need one, sized by their camera time. */
class PhotoNeedTest {
    private static final long T0 = 1_000_000L;

    private static UUID id() {
        return UUID.randomUUID();
    }

    @Test
    void aSubmittedWishWantsACameraBeforeItsKindIsKnown() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        assertTrue(n.wantsPhoto(w), "until it says what it is making, a photograph is possible");
    }

    @Test
    void anItemOrAQuestionNeedsNoPhotograph() {
        for (String kind : List.of("item", "tool", "weapon", "other", "", "rule", "datapack")) {
            var n = new PhotoNeed();
            UUID w = id();
            n.open(w, T0);
            n.declared(w, kind, T0 + 5_000);
            assertFalse(n.wantsPhoto(w), kind + ": its photograph still takes no camera (an item is drawn)");
        }
    }

    @Test
    void aNoneWishThatMakesACreatureOrAsksForAPhotoNeedsACameraAfterAll() {
        var n = new PhotoNeed();
        UUID a = id();
        n.open(a, T0);
        n.declared(a, "item", T0);
        n.made(a, "creature", T0 + 1);
        assertEquals(PhotoNeed.Phase.NEEDS, n.phase(a));
        assertEquals("creature", n.cls(a));

        UUID b = id();
        n.open(b, T0);
        n.declared(b, "other", T0);
        n.photographing(b, T0 + 1);
        assertEquals(PhotoNeed.Phase.NEEDS, n.phase(b));
        assertEquals("photo", n.cls(b), "one plain shot");
    }

    @Test
    void aWishThatNeedsACameraNeverFallsBackToNone() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        n.declared(w, "creature", T0);
        n.declared(w, "item", T0 + 1);           // a re-plan
        n.made(w, "item", T0 + 2);                // it also made an item
        n.made(w, "datapack", T0 + 3);
        assertEquals(PhotoNeed.Phase.NEEDS, n.phase(w));
        assertEquals("creature", n.cls(w));
        n.made(w, "build", T0 + 4);               // the dearer class wins
        assertEquals("building", n.cls(w));
        n.declared(w, "picture", T0 + 5);         // and is never cheapened
        assertEquals("building", n.cls(w));
    }

    @Test
    void madeKindsThatSayNothingAboutTheCameraLeaveAPendingWishPending() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        n.made(w, "datapack", T0);
        n.made(w, null, T0);
        assertEquals(PhotoNeed.Phase.PENDING, n.phase(w));
        n.made(w, "item", T0);
        assertEquals(PhotoNeed.Phase.NONE, n.phase(w), "a wish whose first thing is an item");
    }

    @Test
    void closeForgetsTheWish() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        n.close(w);
        assertNull(n.phase(w));
        assertTrue(n.wantsPhoto(w), "unknown means a camera may be taken — the old behaviour");
        n.open(null, T0);
        n.close(null);
        n.declared(null, "creature", T0);
    }

    @Test
    void openIsIdempotentAndKeepsTheFirstClock() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        n.declared(w, "creature", T0 + 1);
        n.open(w, T0 + 2);
        assertEquals(PhotoNeed.Phase.NEEDS, n.phase(w), "a second open never resets a known kind");
        assertEquals(T0, n.all().get(w).openedMs(), "clock from the first open");
    }

    @Test
    void concurrentCallsNeverLoseAWish() throws Exception {
        var n = new PhotoNeed();
        var ids = new java.util.concurrent.CopyOnWriteArrayList<UUID>();
        var threads = new java.util.ArrayList<Thread>();
        for (int t = 0; t < 8; t++) {
            threads.add(new Thread(() -> {
                for (int i = 0; i < 500; i++) {
                    UUID w = UUID.randomUUID();
                    n.open(w, T0);
                    n.declared(w, i % 2 == 0 ? "creature" : "item", T0);
                    n.made(w, "creature", T0);
                    ids.add(w);
                }
            }));
        }
        threads.forEach(Thread::start);
        for (Thread t : threads) {
            t.join();
        }
        assertEquals(4000, ids.stream().filter(w -> "creature".equals(n.cls(w))).count(), "every wish ended up NEEDS");
        n.keepOnly(ids.subList(0, 10));
        assertEquals(10, n.all().size(), "an entry whose wish ended by another path is pruned, not leaked");
    }

    // ── a wish that puts back something kept takes no camera and no photograph ──

    @Test
    void aReplayLetsTheCameraGoEvenAfterItsPlanAskedForOne() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        n.declared(w, "creature", T0 + 1);
        assertEquals(PhotoNeed.Phase.NEEDS, n.phase(w));
        n.reused(w, null, null, T0 + 2);         // run_command: wishmob spawn pet_fox
        assertEquals(PhotoNeed.Phase.NONE, n.phase(w));
        assertTrue(n.reuseOnly(w));
        n.photographing(w, T0 + 3);
        assertEquals(PhotoNeed.Phase.NONE, n.phase(w), "its photograph does not wake one either");
    }

    @Test
    void theKeptThingItselfIsNotNewWhenItsToolRecordsIt() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        n.reused(w, "event", "volcano_6_1", T0 + 1);  // stage_event, the same design again
        n.made(w, "event", "volcano_6_1", T0 + 2);    // McpProtocol's record of it
        assertTrue(n.reuseOnly(w));
        assertEquals(PhotoNeed.Phase.NONE, n.phase(w));
    }

    @Test
    void somethingNewBesideItStillGetsItsCamera() {
        var n = new PhotoNeed();
        UUID w = id();
        n.open(w, T0);
        n.reused(w, "contraption", "flour_mill", T0 + 1);
        n.made(w, "contraption", "flour_mill", T0 + 2);
        n.made(w, "creature", "miller_cat", T0 + 3);   // and a new pet beside it
        assertFalse(n.reuseOnly(w));
        assertEquals(PhotoNeed.Phase.NEEDS, n.phase(w));
        // a replay AFTER something new never takes its camera away
        UUID v = id();
        n.open(v, T0);
        n.made(v, "creature", "dragon", T0 + 1);
        n.reused(v, null, null, T0 + 2);
        assertFalse(n.reuseOnly(v));
        assertEquals(PhotoNeed.Phase.NEEDS, n.phase(v));
    }

    @Test
    void closingForgetsTheReuse() {
        var n = new PhotoNeed();
        UUID w = id();
        n.reused(w, null, null, T0);
        n.close(w);
        assertFalse(n.reuseOnly(w));
    }
}
