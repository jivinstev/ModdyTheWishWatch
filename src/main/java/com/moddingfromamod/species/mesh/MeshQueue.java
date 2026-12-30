package com.moddingfromamod.species.mesh;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;

/**
 * <b>The line for detailed-creature jobs</b> : at most {@link #cap()} jobs run at once on a server, and the
 * rest wait their turn in the order they asked. The expensive part of a job is one Muse Code session using Meta's 3D
 * generation service, which takes about two jobs at a time (docs/MESH_CREATURES.md, "Performance"), so a third job
 * started beside two others would fail to fast instead of waiting a minute.
 *
 * <p>Minecraft-free and handed its clock and its sleep (CLAUDE.md: a component that waits is given its clock), so the
 * tests drive the order, the cap, a stop while waiting, the wait limit and a failed job freeing its slot without a
 * single real sleep. {@link MeshMaker} holds one per server, enters each job and leaves in a
 * {@code finally}, so a job that fails, throws or is stopped always frees its place.
 *
 * <p>A slot goes to the head of the line the moment one frees ({@link #leave}), so a later job can never overtake an
 * earlier one between two looks.
 */
public final class MeshQueue {

    /** How a wait ended. */
    public enum Outcome {
        /** The job has a slot: run it, then {@link #leave}. */
        RUN,
        /** The wish was stopped while it waited: it has left the line. */
        STOPPED,
        /** It waited longer than the limit: it has left the line, and the core makes the fast creature. */
        TOO_LONG
    }

    /** One job's place: in line, then running, then gone. */
    public static final class Ticket {
        private final String label;
        private final long entered;
        private volatile long started = -1;
        private boolean gone;           // guarded by the queue

        private Ticket(String label, long entered) {
            this.label = label;
            this.entered = entered;
        }

        public String label() {
            return label;
        }

        /** When it joined the line (the queue's clock). */
        public long entered() {
            return entered;
        }

        /** When it got its slot, or -1 if it has not (yet). */
        public long started() {
            return started;
        }
    }

    /** A wait's end: how, and how long it stood in line. */
    public record Wait(Outcome outcome, long waitedMs) {
    }

    /** What sleeping between looks means: a real sleep on a server, advancing a fake clock in a test. */
    @FunctionalInterface
    public interface Sleeper {
        void sleep(long ms) throws InterruptedException;
    }

    private final int cap;
    private final LongSupplier clock;
    private final ArrayDeque<Ticket> waiting = new ArrayDeque<>();
    private final Set<Ticket> running = new HashSet<>();

    public MeshQueue(int cap, LongSupplier clock) {
        this.cap = Math.max(1, cap);
        this.clock = clock;
    }

    public int cap() {
        return cap;
    }

    /** Join the line; with a free slot and nobody ahead, the job runs at once. */
    public synchronized Ticket enter(String label) {
        Ticket t = new Ticket(label, clock.getAsLong());
        waiting.addLast(t);
        promote();
        return t;
    }

    /**
     * Leave, whatever the state: a running job frees its slot for the head of the line, a waiting one drops out of it.
     * Safe to call twice.
     */
    public synchronized void leave(Ticket t) {
        if (t == null || t.gone) {
            return;
        }
        t.gone = true;
        if (!running.remove(t)) {
            waiting.remove(t);
        }
        promote();
    }

    /** True once the ticket holds a slot. */
    public synchronized boolean runs(Ticket t) {
        return running.contains(t);
    }

    /** How many jobs stand in line ahead of this one (0 when it runs or is next). */
    public synchronized int ahead(Ticket t) {
        int n = 0;
        for (Ticket w : waiting) {
            if (w == t) {
                return n;
            }
            n++;
        }
        return 0;
    }

    public synchronized int running() {
        return running.size();
    }

    public synchronized int waiting() {
        return waiting.size();
    }

    /** One line for the server log: {@code 2/2 running, 1 waiting}. */
    public synchronized String depth() {
        return running.size() + "/" + cap + " running, " + waiting.size() + " waiting";
    }

    /**
     * Wait for a slot, looking every {@code lookMs}: the job leaves the line the moment {@code stopped} turns true, or
     * once it has waited longer than {@code maxWaitMs}. {@code onAhead} hears how many stand ahead of it each time that
     * number changes (first at the first look), for the wish's bar. With {@link Outcome#RUN} the caller holds a slot and
     * must {@link #leave} when the job ends; with anything else it has already left.
     */
    public Wait await(Ticket t, BooleanSupplier stopped, long maxWaitMs, long lookMs, IntConsumer onAhead,
                      Sleeper sleeper) throws InterruptedException {
        int said = -1;
        try {
            while (true) {
                synchronized (this) {
                    if (running.contains(t)) {
                        return new Wait(Outcome.RUN, t.started - t.entered);
                    }
                }
                long waited = clock.getAsLong() - t.entered;
                if (stopped.getAsBoolean()) {
                    leave(t);
                    return new Wait(Outcome.STOPPED, waited);
                }
                if (waited > maxWaitMs) {
                    // a slot may have come in this very look: it is not taken, so the next in line gets it
                    leave(t);
                    return new Wait(Outcome.TOO_LONG, waited);
                }
                int ahead = ahead(t);
                if (ahead != said) {
                    said = ahead;
                    onAhead.accept(ahead);
                }
                sleeper.sleep(lookMs);
            }
        } catch (InterruptedException | RuntimeException e) {
            leave(t);
            throw e;
        }
    }

    /** Hand free slots to the head of the line, in order. */
    private void promote() {
        while (running.size() < cap && !waiting.isEmpty()) {
            Ticket t = waiting.pollFirst();
            t.started = clock.getAsLong();
            running.add(t);
        }
    }

    /**
     * The bar's words while a job waits its turn, in the job's own voice ("Sculpting your {x} in 3D..."). The 3D
     * workshop is the generation service; {@code ahead} is how many creatures are in line before this one.
     */
    public static String waitingWords(String who, int ahead) {
        String x = who == null || who.isBlank() ? "creature" : who.strip();
        if (ahead <= 0) {
            return "Your " + x + " is next at the 3D workshop...";
        }
        return "Your " + x + " is waiting its turn at the 3D workshop (" + ahead
                + (ahead == 1 ? " creature" : " creatures") + " ahead)...";
    }
}
