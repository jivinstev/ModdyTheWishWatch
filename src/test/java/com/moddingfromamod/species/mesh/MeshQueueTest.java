package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

/**
 * The line for detailed-creature jobs: the cap, first come first served, a stop while waiting, the wait limit,
 * and a failed job freeing its slot. Driven by a fake clock that the queue's own "sleep" advances: no real sleeps.
 */
class MeshQueueTest {

    private final AtomicLong now = new AtomicLong(1_000);
    private final MeshQueue q = new MeshQueue(2, now::get);

    /** A sleep that moves the fake clock, and runs {@code each} once per look (another job ending, a stop...). */
    private MeshQueue.Sleeper sleeps(Runnable each) {
        return ms -> {
            now.addAndGet(ms);
            each.run();
        };
    }

    @Test
    void twoRunAtOnceAndTheThirdWaits() {
        MeshQueue.Ticket a = q.enter("a");
        MeshQueue.Ticket b = q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        assertTrue(q.runs(a) && q.runs(b));
        assertFalse(q.runs(c), "the cap is 2");
        assertEquals("2/2 running, 1 waiting", q.depth());
        assertEquals(0, q.ahead(c), "c is next");
    }

    @Test
    void slotsGoInTheOrderJobsAsked() {
        MeshQueue.Ticket a = q.enter("a");
        q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        MeshQueue.Ticket d = q.enter("d");
        MeshQueue.Ticket e = q.enter("e");
        assertEquals(2, q.ahead(e));
        q.leave(a);
        assertTrue(q.runs(c), "the head of the line gets the slot the moment it frees");
        assertFalse(q.runs(d) || q.runs(e));
        assertEquals(1, q.ahead(e));
    }

    @Test
    void aLaterJobNeverOvertakesAnEarlierOneThatHasNotLookedYet() {
        MeshQueue.Ticket a = q.enter("a");
        q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        MeshQueue.Ticket d = q.enter("d");
        q.leave(a);
        // d looks first, before c's thread has looked again: c already holds the slot
        assertTrue(q.runs(c));
        assertFalse(q.runs(d));
    }

    @Test
    void aWaitingJobRunsWhenASlotFreesAndSaysHowManyAreAhead() throws InterruptedException {
        MeshQueue.Ticket a = q.enter("a");
        MeshQueue.Ticket b = q.enter("b");
        q.enter("c");                                   // waiting, ahead of d
        MeshQueue.Ticket d = q.enter("d");
        List<Integer> said = new ArrayList<>();
        AtomicInteger looks = new AtomicInteger();
        MeshQueue.Wait w = q.await(d, () -> false, 60_000, 250, said::add, sleeps(() -> {
            int n = looks.incrementAndGet();
            if (n == 4) {
                q.leave(a);                             // c runs; d is next
            } else if (n == 8) {
                q.leave(b);                             // d runs
            }
        }));
        assertEquals(MeshQueue.Outcome.RUN, w.outcome());
        assertEquals(List.of(1, 0), said, "the bar hears each change once: 1 ahead, then next");
        assertEquals(2_000, w.waitedMs(), "8 looks of 250 ms");
        assertTrue(q.runs(d));
        assertEquals("2/2 running, 0 waiting", q.depth());
    }

    @Test
    void aJobWithAFreeSlotRunsAtOnceAndNeverSleeps() throws InterruptedException {
        MeshQueue.Ticket a = q.enter("a");
        MeshQueue.Wait w = q.await(a, () -> false, 0, 250, n -> {
            throw new AssertionError("nothing to say");
        }, ms -> {
            throw new AssertionError("no sleep");
        });
        assertEquals(new MeshQueue.Wait(MeshQueue.Outcome.RUN, 0), w);
    }

    @Test
    void aStoppedWishLeavesTheLineAtOnce() throws InterruptedException {
        q.enter("a");
        q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        MeshQueue.Ticket d = q.enter("d");
        AtomicInteger looks = new AtomicInteger();
        MeshQueue.Wait w = q.await(c, () -> looks.get() >= 3, 60_000, 250, n -> { }, sleeps(looks::incrementAndGet));
        assertEquals(MeshQueue.Outcome.STOPPED, w.outcome());
        assertEquals(750, w.waitedMs(), "it went at the first look after the stop");
        assertEquals(0, q.ahead(d), "d moved up");
        assertEquals("2/2 running, 1 waiting", q.depth());
    }

    @Test
    void aStopWhileWaitingNeverTakesASlot() {
        MeshQueue.Ticket a = q.enter("a");
        q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        MeshQueue.Ticket d = q.enter("d");
        q.leave(c);                                     // stopped while in line
        q.leave(a);
        assertTrue(q.runs(d), "the slot went past the stopped job to the next");
    }

    @Test
    void aJobThatWaitsTooLongIsHandedBack() throws InterruptedException {
        q.enter("a");
        q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        MeshQueue.Ticket d = q.enter("d");
        MeshQueue.Wait w = q.await(c, () -> false, 150_000, 250, n -> { }, sleeps(() -> { }));
        assertEquals(MeshQueue.Outcome.TOO_LONG, w.outcome());
        assertEquals(150_250, w.waitedMs(), "it went at the first look past the limit");
        assertFalse(q.runs(c));
        assertEquals(0, q.ahead(d), "it left the line");
        assertEquals("2/2 running, 1 waiting", q.depth());
    }

    @Test
    void theWaitLimitCountsTheLineOnlyNotTheJob() throws InterruptedException {
        MeshQueue.Ticket a = q.enter("a");
        q.enter("b");
        now.addAndGet(200_000);                         // long-running jobs: c joined only now
        MeshQueue.Ticket c = q.enter("c");
        AtomicInteger looks = new AtomicInteger();
        MeshQueue.Wait w = q.await(c, () -> false, 150_000, 250, n -> { }, sleeps(() -> {
            if (looks.incrementAndGet() == 2) {
                q.leave(a);
            }
        }));
        assertEquals(MeshQueue.Outcome.RUN, w.outcome());
        assertEquals(500, w.waitedMs());
        assertEquals(now.get(), c.started(), "its own timeout counts from here, when it got its slot");
    }

    @Test
    void aJobThatFailsFreesItsSlot() {
        MeshQueue.Ticket a = q.enter("a");
        q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        try {
            throw new IllegalStateException("the job failed");
        } catch (IllegalStateException e) {
            // the server leaves in a finally, whatever the job did
        } finally {
            q.leave(a);
        }
        assertTrue(q.runs(c));
        q.leave(a);                                     // leaving twice changes nothing
        assertEquals("2/2 running, 0 waiting", q.depth());
    }

    @Test
    void anInterruptedWaitLeavesTheLine() {
        q.enter("a");
        q.enter("b");
        MeshQueue.Ticket c = q.enter("c");
        assertThrows(InterruptedException.class, () -> q.await(c, () -> false, 60_000, 250, n -> { }, ms -> {
            throw new InterruptedException();
        }));
        assertEquals("2/2 running, 0 waiting", q.depth());
    }

    @Test
    void aCapOfOneRunsOneAtATime() {
        MeshQueue one = new MeshQueue(1, now::get);
        MeshQueue.Ticket a = one.enter("a");
        MeshQueue.Ticket b = one.enter("b");
        assertTrue(one.runs(a));
        assertFalse(one.runs(b));
        assertEquals(1, new MeshQueue(0, now::get).cap(), "never zero: a server would wait forever");
    }

    @Test
    void theBarSaysWhereTheCreatureIsInLine() {
        assertEquals("Your fox is next at the 3D workshop...", MeshQueue.waitingWords("fox", 0));
        assertEquals("Your fox is waiting its turn at the 3D workshop (1 creature ahead)...",
                MeshQueue.waitingWords("fox", 1));
        assertEquals("Your Badger is waiting its turn at the 3D workshop (3 creatures ahead)...",
                MeshQueue.waitingWords("Badger", 3));
        assertEquals("Your creature is next at the 3D workshop...", MeshQueue.waitingWords(" ", 0));
    }

    @Test
    void theServerReadsItsCapAndWaitFromProperties() {
        String jobs = System.getProperty("moddingfromamod.hqmesh.maxJobs");
        String wait = System.getProperty("moddingfromamod.hqmesh.queueWaitS");
        try {
            System.clearProperty("moddingfromamod.hqmesh.maxJobs");
            System.clearProperty("moddingfromamod.hqmesh.queueWaitS");
            assertEquals(2, MeshJob.maxJobs());
            assertEquals(150_000, MeshJob.queueWaitMs());
            assertTrue(MeshJob.queueWaitMs() + 90_000 <= 240_000, "a job that starts at the limit fits the core's wait");
            System.setProperty("moddingfromamod.hqmesh.maxJobs", "3");
            System.setProperty("moddingfromamod.hqmesh.queueWaitS", "60");
            assertEquals(3, MeshJob.maxJobs());
            assertEquals(60_000, MeshJob.queueWaitMs());
            System.setProperty("moddingfromamod.hqmesh.maxJobs", "lots");
            assertEquals(2, MeshJob.maxJobs());
        } finally {
            restore("moddingfromamod.hqmesh.maxJobs", jobs);
            restore("moddingfromamod.hqmesh.queueWaitS", wait);
        }
    }

    private static void restore(String k, String v) {
        if (v == null) {
            System.clearProperty(k);
        } else {
            System.setProperty(k, v);
        }
    }
}
