package com.moddingfromamod.agent.tools;

import com.google.gson.JsonObject;
import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.species.DetailedCreatures;
import com.moddingfromamod.species.DetailedSculpt;
import com.moddingfromamod.marshal.WishRun;
import com.moddingfromamod.wish.WishPlan;
import com.moddingfromamod.wish.WishProgress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/**
 * <b>{@code sculpt_creature}'s {@code quality: "high"}, carried out</b>: hands the creature to the server's
 * {@link DetailedCreatures} maker, shows the player the maker's own steps on the wish's bar while it works, and gives
 * the tool back the arguments to build (the maker's detailed shape, or the fast one) with a line for the agent.
 *
 * <p>The decisions are {@link DetailedSculpt}'s (pure, Gate A). With no maker (the public mod) nothing is asked,
 * nothing waits and no model or web call is made: the fast creature is built and the agent is told high quality is not
 * available here.
 *
 * <p><b>The maker runs on a thread of its own</b>, a plain daemon thread with its own try/catch, so a maker that hangs
 * or throws costs the wish at most {@link DetailedSculpt#MAX_WAIT_MS} and never the server. Being a thread of its own,
 * it is outside a Builder make's local-only guard ({@code marshal/LocalOnly}): a detailed creature is the one step of a
 * make that a server's own maker may do, and only when the player picked "Detailed" or said so in words. The core
 * itself calls no model and no web service here.
 */
public final class DetailedSculptRun {

    private static final Logger LOGGER = LoggerFactory.getLogger("mfam-detailed-creature");

    private DetailedSculptRun() {
    }

    /**
     * What to build and what to add to the reply.
     *
     * @param args    the sculpt's arguments to build (no {@code quality} in them)
     * @param outcome how a high-quality ask came out, or {@code null} for a fast call
     * @param note    the line for the agent ("" for none)
     */
    public record Result(JsonObject args, DetailedSculpt.Outcome outcome, String note) {
    }

    /** Test seam: how long to wait for a maker; {@code <= 0} means {@link DetailedSculpt#MAX_WAIT_MS}. */
    static volatile long waitMsForTest = 0;

    /** Resolve a call's quality. Called on the tool's thread, never the server thread. */
    public static Result resolve(JsonObject args) {
        if (DetailedSculpt.of(args) != DetailedSculpt.Quality.HIGH) {
            if (args != null && args.has(DetailedSculpt.ARG)) {
                JsonObject plain = args.deepCopy();
                plain.remove(DetailedSculpt.ARG);
                return new Result(plain, null, "");
            }
            return new Result(args, null, "");
        }
        JsonObject fast = DetailedSculpt.merged(args, null);
        Optional<DetailedCreatures> maker = DetailedCreatures.provider();
        if (maker.isEmpty()) {
            return outcome(fast, DetailedSculpt.Outcome.NOT_AVAILABLE, "");
        }
        var run = com.moddingfromamod.agent.AgentContext.currentRun();
        UUID wish = run == null ? null : run.wishId();
        UUID player = run != null ? run.playerId() : uuid(com.moddingfromamod.agent.AgentContext.currentPlayerId());
        String id = com.moddingfromamod.runtime.ModelRepository.sanitizeKey(str(args, "id"));
        String name = SculptCreatureTool.nameIn(args, id.replace('_', ' '));
        String words = run == null ? "" : run.text();
        String character = com.moddingfromamod.marshal.LocalOnly.active() ? ""   // a make names no character
                : characterFor(com.moddingfromamod.reference.CharacterResolver.resolveSubject(words),
                        com.moddingfromamod.reference.CharacterLineage.forSpecies(id),
                        com.moddingfromamod.reference.CharacterResolver::resolveSubject);
        com.moddingfromamod.world.Bases.Pos where = null;
        var spot = run == null ? null : run.anchor();
        if (spot != null) {
            where = new com.moddingfromamod.world.Bases.Pos(spot.dimension(), spot.x() + 0.5, spot.y(), spot.z() + 0.5);
        }
        DetailedCreatures.Ask ask = new DetailedCreatures.Ask(player, wish, words, character, id, name, where, fast);
        Shown shown = Shown.onTheBar(player, wish, name);
        try {
            Result r = ask(maker.get(), ask, shown, fast, com.moddingfromamod.agent.AgentContext::ownWishEnded);
            remember(run, id, r.outcome());
            return r;
        } finally {
            shown.close();
        }
    }

    /**
     * The Ask's {@code character}: a NAMED character only, never a real animal. The wish's own subject wins: a
     * {@code CHARACTER} gives its name, a {@code CREATURE} (a wolf, a real animal) or a person gives "" so the maker
     * makes it from the words (a real run sent "Wolf" as a character, and the maker built a cartoon wolf in a jacket).
     * With no subject in the words, the creature's remembered lineage counts only when that name is itself a
     * character.
     */
    static String characterFor(java.util.Optional<com.moddingfromamod.reference.CharacterResolver.Resolved> fromWords,
                               java.util.Optional<String> lineage,
                               java.util.function.Function<String,
                                       java.util.Optional<com.moddingfromamod.reference.CharacterResolver.Resolved>> classify) {
        if (fromWords != null && fromWords.isPresent()) {
            return isCharacter(fromWords) ? fromWords.get().name() : "";
        }
        if (lineage == null || lineage.isEmpty() || lineage.get().isBlank()) {
            return "";
        }
        return isCharacter(classify.apply(lineage.get())) ? lineage.get() : "";
    }

    private static boolean isCharacter(java.util.Optional<com.moddingfromamod.reference.CharacterResolver.Resolved> r) {
        return r != null && r.isPresent() && r.get().kind() == com.moddingfromamod.reference.SubjectKind.CHARACTER
                && r.get().name() != null && !r.get().name().isBlank();
    }

    /**
     * Is this outcome the fast creature standing in for a detailed one a maker could still make next time? Declined
     * and failed (or too slow) are; made, stopped and "no maker here" are not (with no maker, the fast creature is what
     * every wish for it gets, so it may be taught).
     */
    public static boolean standsIn(DetailedSculpt.Outcome o) {
        return o == DetailedSculpt.Outcome.NOT_HANDLED || o == DetailedSculpt.Outcome.FAILED;
    }

    /** Put the outcome on the wish's own run, which {@code add_template} reads ({@link WishRun#detailedStandIns}). */
    static void remember(WishRun run, String id, DetailedSculpt.Outcome o) {
        if (run != null && o != null && o != DetailedSculpt.Outcome.STOPPED) {
            run.detailedStandIn(id, standsIn(o));
        }
    }

    /**
     * Why this wish teaches no button, or null when it may: a creature of it stands in for a detailed one that could
     * not be made. Read by {@code add_template} (finish_building's and finish_wish's {@code template} fold into it).
     */
    public static String noButtonBecause(WishRun run) {
        if (run == null || run.detailedStandIns().isEmpty()) {
            return null;
        }
        return "NOT SAVED: " + String.join(", ", new java.util.TreeSet<>(run.detailedStandIns()))
                + " is a stand-in for a detailed creature that could not be made, so it is not saved as a button; the "
                + "next wish for it asks for the detailed one again. Finish the wish without a template.";
    }

    /** Ask the maker and wait for it, giving up when {@code ended} turns true. The seam a test drives. */
    static Result ask(DetailedCreatures maker, DetailedCreatures.Ask ask, Shown shown, JsonObject fast,
                      BooleanSupplier ended) {
        long started = System.currentTimeMillis();
        long waitMs = waitMsForTest > 0 ? waitMsForTest : DetailedSculpt.MAX_WAIT_MS;
        shown.step("", 0);
        CompletableFuture<DetailedCreatures.Answer> answer = new CompletableFuture<>();
        Thread t = new Thread(() -> {
            try {
                answer.complete(maker.make(ask, shown));
            } catch (Throwable e) {
                answer.completeExceptionally(e);
            }
        }, "moddy-detailed-creature");
        t.setDaemon(true);
        t.start();
        while (true) {
            if (ended.getAsBoolean()) {
                LOGGER.info("detailed creature {}: the wish was stopped while it was being made", ask.id());
                return outcome(fast, DetailedSculpt.Outcome.STOPPED, "");
            }
            long left = waitMs - (System.currentTimeMillis() - started);
            if (left <= 0) {
                LOGGER.warn("detailed creature {}: no answer in {} ms, made the fast one", ask.id(), waitMs);
                return outcome(fast, DetailedSculpt.Outcome.FAILED, "");
            }
            try {
                DetailedCreatures.Answer a = answer.get(Math.min(left, 250), TimeUnit.MILLISECONDS);
                if (a == null || !a.handled()) {
                    return outcome(fast, DetailedSculpt.Outcome.NOT_HANDLED, a == null ? "" : a.note());
                }
                LOGGER.info("detailed creature {}: made in {} ms", ask.id(), System.currentTimeMillis() - started);
                return outcome(DetailedSculpt.merged(fast, a.shape().orElse(null)), DetailedSculpt.Outcome.MADE, a.note());
            } catch (TimeoutException e) {
                // still working: look again
            } catch (ExecutionException e) {
                LOGGER.warn("detailed creature {}: the maker failed, made the fast one", ask.id(), e.getCause());
                return outcome(fast, DetailedSculpt.Outcome.FAILED, "");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return outcome(fast, DetailedSculpt.Outcome.STOPPED, "");
            }
        }
    }

    private static Result outcome(JsonObject args, DetailedSculpt.Outcome o, String makerNote) {
        return new Result(args, o, DetailedSculpt.noteForAgent(o, makerNote));
    }

    /**
     * The maker's {@link DetailedCreatures.Progress}: each step's words are cleaned, checked as a child will read them
     * (the text layer, {@code SafetyTextSweep.childMaySee}) and shown on the wish's bar on the server thread; words
     * that are blank or do not pass are the core's own for that point. Closing it ends the detour, so the bar goes
     * back to the plan, and turns {@link #stopped()} true.
     */
    static class Shown implements DetailedCreatures.Progress {
        /** Where a checked step goes: its words and its fraction. */
        interface Sink {
            void step(String words, float fraction);

            void end();
        }

        private final String name;
        private final String shortWish;
        private final Sink sink;
        private volatile boolean closed;

        Shown(String name, String shortWish, Sink sink) {
            this.name = name;
            this.shortWish = shortWish;
            this.sink = sink;
        }

        /** Shown on this wish's bar, on the server thread. */
        static Shown onTheBar(UUID player, UUID wish, String name) {
            return new Shown(name, wish == null ? "" : wish.toString().substring(0, 8), new Sink() {
                @Override
                public void step(String words, float fraction) {
                    onServer(wish, () -> WishProgress.detour(online(player), wish, words, fraction));
                }

                @Override
                public void end() {
                    onServer(wish, () -> WishProgress.endDetour(online(player), wish));
                }
            });
        }

        /** The words a step shows, decided here (cleaned, checked, or the core's own). */
        String words(String said, double fraction) {
            String w = DetailedSculpt.cleanWords(said, WishPlan.MAX_LABEL);
            if (w.isEmpty() || !com.moddingfromamod.safety.SafetyTextSweep.childMaySee(w, "detailed creature progress",
                    shortWish)) {
                return DetailedSculpt.defaultWords(name, fraction);
            }
            return w;
        }

        @Override
        public void step(String said, double fraction) {
            if (closed) {
                return;
            }
            float f = (float) (Double.isNaN(fraction) ? 0 : Math.max(0, Math.min(1, fraction)));
            sink.step(words(said, f), f);
        }

        @Override
        public boolean stopped() {
            return closed;
        }

        void close() {
            if (closed) {
                return;
            }
            closed = true;
            sink.end();
        }

        private static net.minecraft.server.level.ServerPlayer online(UUID player) {
            var server = AgentBridge.serverOrNull();
            return server == null || player == null ? null : server.getPlayerList().getPlayer(player);
        }

        /** On the server thread, without waiting for it. */
        private static void onServer(UUID wish, Runnable r) {
            var server = AgentBridge.serverOrNull();
            if (wish == null || server == null) {
                return;
            }
            server.execute(() -> {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    LOGGER.warn("detailed creature: could not show a step", e);
                }
            });
        }
    }

    private static String str(JsonObject args, String key) {
        return args != null && args.has(key) && args.get(key).isJsonPrimitive() ? args.get(key).getAsString() : "";
    }

    private static UUID uuid(String s) {
        try {
            return s == null || s.isBlank() ? null : UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
