package com.moddingfromamod.datapack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * <b>A coalesced follow-up reload never switches off a pack another kick switched on.</b>
 *
 * <p>Every make kicks a reload, and the reload a kick asks for is computed from the selection
 * APPLIED when it was asked (a reload lands later). A kick that arrives while a reload is running is
 * deferred into one follow-up, and that follow-up used to apply the LAST selection it was handed,
 * as if it were a superset. It is not one for a ready-made pack, which the world's store does not
 * list: two makes during one reload left only the second's pack on, and a make in the short gap
 * between a reload finishing and its queued follow-up starting reloaded on its own and was then
 * switched straight back off by the follow-up's older list. Gate B saw it as a magic block that
 * never grew its body, a wind charge whose landing function never ran, and a fork "refused" by the
 * server (MagicBlockGameTest, ThrowAndUseDoneShapeGameTest, ChildForkGameTest).
 *
 * <p>Driven through {@link DatapackReloader#kickReload(DatapackReloader.ReloadDriver, List)} with a
 * fake server: reloads are futures this test completes, and the server thread's queue is run by
 * hand, so every interleaving is chosen, not hoped for.
 */
class DatapackReloadFollowUpTest {

    private static final String VANILLA = "vanilla";

    /** A server whose reloads finish when the test says and whose queued tasks run when it says. */
    private static final class FakeServer implements DatapackReloader.ReloadDriver {
        final List<List<String>> applied = new ArrayList<>();
        final Deque<CompletableFuture<Void>> running = new ArrayDeque<>();
        final Deque<Runnable> queue = new ArrayDeque<>();
        int maxAtOnce;
        /** What the server does while it waits inside the next reload call: another wish's task. */
        Runnable whileWaiting;

        @Override
        public CompletableFuture<Void> reload(List<String> selection) {
            applied.add(List.copyOf(selection));
            CompletableFuture<Void> f = new CompletableFuture<>();
            running.add(f);
            maxAtOnce = Math.max(maxAtOnce, (int) running.stream().filter(r -> !r.isDone()).count());
            Runnable task = whileWaiting;
            whileWaiting = null;
            if (task != null) {
                task.run();
                running.remove(f);
                f.complete(null);   // on the server thread the call comes back only once the reload has landed
            }
            return f;
        }

        @Override
        public void onServerThread(Runnable task) {
            queue.add(task);
        }

        void finishOldest() {
            running.removeFirst().complete(null);
        }

        void runQueue() {
            while (!queue.isEmpty()) {
                queue.removeFirst().run();
            }
        }

        List<String> last() {
            return applied.get(applied.size() - 1);
        }
    }

    private static String pack(String id) {
        return DatapackReloader.packId(id);
    }

    @AfterEach
    void tearDown() {
        DatapackReloader.resetCoalescing();
        DatapackReloader.forgetDisabled(pack("x"));
    }

    @Test
    void aKickInTheGapBeforeTheQueuedFollowUpIsNotSwitchedOffByIt() {
        FakeServer server = new FakeServer();
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("a")));      // reload A runs
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("b")));      // B waits behind it
        server.finishOldest();                                                 // A lands; follow-up queued, not run
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("a"), pack("e"))); // E in the gap
        server.runQueue();
        while (!server.running.isEmpty()) {
            server.finishOldest();
            server.runQueue();
        }

        List<String> last = server.last();
        assertTrue(last.contains(pack("e")), "E's pack was switched off by an older follow-up: " + server.applied);
        assertTrue(last.contains(pack("b")), "B's pack never went on: " + server.applied);
        assertTrue(last.contains(pack("a")), "A's pack was switched back off: " + server.applied);
        assertEquals(1, server.maxAtOnce, "reloads must still never stack: " + server.applied);
    }

    /** The real server: the reload call itself runs other tasks and returns when the reload has landed. */
    @Test
    void aKickFromInsideTheReloadCallWaitsForItToLand() {
        FakeServer server = new FakeServer();
        boolean[] settledInside = {true};
        server.whileWaiting = () -> {
            DatapackReloader.kickReload(server, List.of(VANILLA, pack("b")));
            settledInside[0] = DatapackReloader.awaitSettled(0);
        };
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("a")));

        assertEquals(1, server.maxAtOnce, "a reload started inside another: " + server.applied);
        assertFalse(settledInside[0], "b's make was told its pack is on while it still waited");
        assertFalse(DatapackReloader.awaitSettled(0), "b's reload is still to come");
        server.runQueue();
        assertTrue(server.last().contains(pack("a")) && server.last().contains(pack("b")), String.valueOf(server.applied));
        assertFalse(DatapackReloader.awaitSettled(0), "the follow-up is running");
        server.finishOldest();
        server.runQueue();
        assertTrue(DatapackReloader.awaitSettled(0), "everything landed");
        assertEquals(2, server.applied.size(), "one follow-up: " + server.applied);
    }

    @Test
    void aReloadThatFailsHoldsNobodyUp() {
        DatapackReloader.ReloadDriver broken = new DatapackReloader.ReloadDriver() {
            @Override
            public CompletableFuture<Void> reload(List<String> selection) {
                throw new IllegalStateException("no reload");
            }

            @Override
            public void onServerThread(Runnable task) {
                task.run();
            }
        };
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> DatapackReloader.kickReload(broken, List.of(VANILLA)));
        assertTrue(DatapackReloader.awaitSettled(0), "a reload that never started still reads as running");
    }

    @Test
    void twoKicksDuringOneReloadBothGoOn() {
        FakeServer server = new FakeServer();
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("a")));
        // both computed while A was running, so neither knows the other or A
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("b")));
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("c")));
        server.finishOldest();
        server.runQueue();

        assertEquals(2, server.applied.size(), "one follow-up for every kick that waited: " + server.applied);
        List<String> last = server.last();
        for (String id : List.of("a", "b", "c")) {
            assertTrue(last.contains(pack(id)), id + " is off after the follow-up: " + server.applied);
        }
        assertTrue(last.contains(VANILLA));
    }

    @Test
    void aPackSwitchedOffWhileWaitingStaysOff() {
        FakeServer server = new FakeServer();
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("a"), pack("x")));
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("a"), pack("x"), pack("b")));
        DatapackReloader.rememberDisabled(pack("x"));                           // a disable arrives
        DatapackReloader.kickReload(server, List.of(VANILLA, pack("a"), pack("b")));
        server.finishOldest();
        server.runQueue();

        List<String> last = server.last();
        assertFalse(last.contains(pack("x")), "a disable must not be undone by a list from before it: "
                + server.applied);
        assertTrue(last.contains(pack("a")) && last.contains(pack("b")), String.valueOf(server.applied));
    }

    @Test
    void theLoadedCheckMatchesThePackExactly() {
        assertFalse(DatapackVerifier.isSelected(List.of(VANILLA, pack("abc_extra")), "abc"),
                "file/abc_extra.zip is not the pack abc");
        assertFalse(DatapackVerifier.isSelected(List.of(pack("gt_fork_wand_1_bob")), "gt_fork_wand_1"));
        assertTrue(DatapackVerifier.isSelected(List.of(VANILLA, pack("abc")), "abc"));
        assertTrue(DatapackVerifier.isSelected(List.of(pack("abc")), " ABC "));
    }
}
