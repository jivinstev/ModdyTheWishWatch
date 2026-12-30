package com.moddingfromamod.wish;

import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>The next wish, ready in the box</b> (step 5). When he opens the wish box
 * with nothing in it, it opens with ONE idea already typed, and Moddy says so in a line. He can send it as it is,
 * change it, or clear it and type his own. The idea comes from the first of:
 * <ol>
 *   <li>Moddy's own "you could wish…" after a wish that could be better ({@link #rememberAgent});</li>
 *   <li>the world guide's wish for the goal he is on, once per goal ({@code GoalGuide});</li>
 *   <li>otherwise #202's recommendation ({@link Recommender}, its candidates made by {@link NextIdeas}): build on
 *       what he just made, the same interest in another kind, something new, or "take me to" a thing of his that
 *       stands far away. Every candidate is a sentence a local tier reads as a sure wish before it is offered.</li>
 * </ol>
 * An idea sent EXACTLY as offered is granted the instant way where it has one: a starter as its own button
 * (PRESET, its recipe), a change through the Builder's edit ({@code BuilderMake.modify}); any other idea is the
 * ordinary typed wish it was checked as (the re-wish reader or the Apprentice reads it sure). Edited, it is an
 * ordinary typed wish. Nothing is promised about its price (owner: tell him what it cost after, never before). Every offer and
 * what he did with it is an action-log {@code prefill} record. Off for a world by the {@code wish.prefill} knob.
 */
@net.neoforged.fml.common.EventBusSubscriber
public final class NextWish {

    private NextWish() {
    }

    /** The knob that turns it off on a server (on when unset). */
    public static final String KNOB = "wish.prefill";

    /** What he is told when the box opens with an idea in it. */
    public static final String SAID = "💡 I put an idea in your wish box! Send it, change it, or type your own.";

    /**
     * Where an idea came from, for the action log: the agent, the world guide, or one of #202's kinds (its
     * {@link Recommender.Kind} by name).
     */
    public enum Rung { AGENT, GUIDE, BUILD_ON, SAME_INTEREST, SOMETHING_NEW, GO_TO, KEPT }

    /**
     * An idea in the box: its words, where it came from, and how to grant it as it is ({@code recipe} for a starter,
     * {@code change} for a Builder edit; neither means an ordinary typed wish).
     */
    public record Idea(String words, Rung rung, String recipe, String changeOf,
                       java.util.List<com.moddingfromamod.wishbuilder.BuilderEdit.Op> change, String name) {
        public Idea {
            name = name == null ? "" : name;
        }

        public Idea(String words, Rung rung, String recipe, String changeOf,
                    java.util.List<com.moddingfromamod.wishbuilder.BuilderEdit.Op> change) {
            this(words, rung, recipe, changeOf, change, "");
        }

        /** An idea granted as the ordinary typed wish it was checked as. */
        static Idea typed(String words, Rung rung) {
            return new Idea(words, rung, "", "", java.util.List.of(), "");
        }
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("mfam-idea");
    /** An idea is worked out while the box waits on the server thread: over this it is logged. */
    static final long SLOW_MS = 50;

    private static final Map<UUID, String> AGENT = new ConcurrentHashMap<>();
    /** his own words, kept after Moddy could not answer them as typed: the next box opens with them in it. */
    private static final Map<UUID, String> KEPT = new ConcurrentHashMap<>();
    private static final Map<UUID, Set<String>> GUIDED = new ConcurrentHashMap<>();
    private static final Map<UUID, Idea> OFFERED = new ConcurrentHashMap<>();
    private static final Set<UUID> QUIET = ConcurrentHashMap.newKeySet();
    /** he pressed ✖ on the idea: the box reopens empty this once. */
    private static final Set<UUID> CLEARED = ConcurrentHashMap.newKeySet();
    /** #202: what he was shown and did not send, how many in a row, and what the last offer was. */
    private static final Map<UUID, History> HISTORY = new ConcurrentHashMap<>();
    private static volatile Random random = new Random();

    /** Moddy's own suggestion after a "could be better" wish: the first idea his next box gets. */
    public static void rememberAgent(UUID player, String suggestion) {
        if (player != null && suggestion != null && !suggestion.isBlank()) {
            AGENT.put(player, suggestion.strip());
        }
    }

    /**
     * His own words, kept for his next box: Moddy could not answer them as typed (a change the Builder makes, with instant
     * changes off here), so a misread or a refusal never costs him what he wrote. Ahead of every other idea, and only
     * for the next box. Kept whether or not ideas are on: they are his words, not an idea.
     */
    public static void keepWords(UUID player, String words) {
        if (player != null && words != null && !words.isBlank()) {
            KEPT.put(player, words.strip());
            CLEARED.remove(player);
        }
    }

    /** Is it on for this server? */
    public static boolean on() {
        return !"off".equals(com.moddingfromamod.config.ModdySettings.get(KNOB).orElse("on"));
    }

    /** The idea for his box now, or null (none, or turned off). Remembered as offered. Server thread. */
    public static Idea offer(ServerPlayer player) {
        if (player == null || !on() || QUIET.contains(player.getUUID())) {
            return null;
        }
        Idea idea = choose(player);
        if (idea != null) {
            OFFERED.put(player.getUUID(), idea);
            com.moddingfromamod.agent.ActionLog.prefill(player.getUUID().toString(), idea.rung().name(), "offered");
        }
        return idea;
    }

    /** An idea for his box, and whether it is NEW (so Moddy says so) or the one already there. */
    public record Held(Idea idea, boolean fresh) {
    }

    /**
     * the text-first watch opens the box EVERY time, so an idea he has not used stays in it and is said once.
     * A suggestion from the agent since still takes its place (and is said). Null: no idea. Server thread.
     */
    public static Held hold(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        String mine = KEPT.remove(player.getUUID());
        if (mine != null) {
            Idea idea = Idea.typed(mine, Rung.KEPT);
            OFFERED.put(player.getUUID(), idea);
            com.moddingfromamod.agent.ActionLog.prefill(player.getUUID().toString(), idea.rung().name(), "offered");
            return new Held(idea, false);
        }
        if (!on() || QUIET.contains(player.getUUID())) {
            return null;
        }
        if (CLEARED.remove(player.getUUID())) {
            return null;   //: he cleared the idea: this box is empty
        }
        Idea kept = OFFERED.get(player.getUUID());
        if (kept != null && !AGENT.containsKey(player.getUUID())) {
            return new Held(kept, false);
        }
        Idea idea = offer(player);
        return idea == null ? null : new Held(idea, true);
    }

    /**
     * test prop {@code nextwishpin} (base64 of the words): every idea is these words, so a phone run can show a
     * long one on the Bedrock idea tile. Never set on a live server.
     */
    static String pinned() {
        String b64 = System.getProperty("moddingfromamod.nextwishpin", "");
        if (b64.isBlank()) {
            return null;
        }
        try {
            return new String(java.util.Base64.getDecoder().decode(b64.strip()), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static Idea choose(ServerPlayer player) {
        UUID id = player.getUUID();
        String pin = pinned();
        if (pin != null) {
            return new Idea(pin, Rung.AGENT, "", "", java.util.List.of());
        }
        String agent = AGENT.remove(id);
        if (agent != null) {
            return new Idea(agent, Rung.AGENT, "", "", java.util.List.of());
        }
        try {
            var guide = com.moddingfromamod.world.WorldFacts.current().guide();
            var goal = com.moddingfromamod.world.GoalGuide.next(player, guide).goal();
            if (goal != null && !goal.wish().isBlank()
                    && GUIDED.computeIfAbsent(id, k -> ConcurrentHashMap.newKeySet()).add(goal.id())) {
                return new Idea(goal.wish(), Rung.GUIDE, "", "", java.util.List.of());
            }
        } catch (RuntimeException e) {
            // no guide on this world, or its tree not loaded: the next rung
        }
        return recommend(player);
    }

    /** #202: his own history, the candidates {@link NextIdeas} makes from it, and {@link Recommender}'s choice. */
    static Idea recommend(ServerPlayer player) {
        UUID id = player.getUUID();
        long began = System.nanoTime();
        History h = HISTORY.computeIfAbsent(id, k -> new History());
        NextIdeas.Made made;
        try {
            made = NextIdeas.of(player, random);
        } catch (RuntimeException e) {
            return null;   // his things did not read: no idea rather than a wrong one
        }
        h.settle(player, made.newest());
        boolean justMade = made.newest() > h.offeredAt;
        if (justMade) {
            h.ignoredInARow = 0;   //: he made something: the back-off is over
        }
        Recommender.Input in = new Recommender.Input(made.ideas(), justMade, made.streak(), !h.offeredThisSession, h.ignoredInARow, made.busy(), h.last,
                h.shown);
        Recommender.Candidate c;
        try {
            c = Recommender.choose(in, w -> com.moddingfromamod.safety.SafetyLexicon.shared().check(w).isEmpty(), random);
        } catch (RuntimeException e) {
            return null;   // his things did not read: no idea rather than a wrong one
        }
        long ms = (System.nanoTime() - began) / 1_000_000L;
        if (ms > SLOW_MS) {
            LOG.warn("[idea] the wish box waited {} ms for an idea (over {} ms)", ms, SLOW_MS);
        }
        if (c == null) {
            return null;
        }
        h.offeredThisSession = true;
        h.offeredAt = Math.max(made.newest(), System.currentTimeMillis());
        h.last = c.kind();
        return (Idea) c.grant();
    }

    /** #202's memory of one player's ideas, for this server run. */
    static final class History {
        /** what he was shown and did not send ({@link Recommender#key}). */
        final Set<String> shown = ConcurrentHashMap.newKeySet();
        int ignoredInARow;
        Recommender.Kind last;
        long offeredAt;
        boolean offeredThisSession;
        /** an idea he sent, waiting to be told whether it worked: its rung, and when. */
        Rung sent;
        long sentAt;

        /** The idea he sent last time: did it make (or change) something since? Logged once, as worked or not. */
        void settle(ServerPlayer player, long newest) {
            if (sent == null) {
                return;
            }
            boolean worked = sent == Rung.GO_TO
                    ? WishGo.canGoBack(player.getUUID(), System.currentTimeMillis())
                    : newest >= sentAt;
            com.moddingfromamod.agent.ActionLog.prefill(player.getUUID().toString(), sent.name(),
                    worked ? "worked" : "not-worked");
            sent = null;
        }
    }

    /** He left: his next box is a new session's (what he ignored is still remembered). */
    public static void loggedOut(UUID player) {
        History h = HISTORY.get(player);
        if (h != null) {
            h.offeredThisSession = false;
        }
        OFFERED.remove(player);
    }

    @net.neoforged.bus.api.SubscribeEvent
    public static void onLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        loggedOut(event.getEntity().getUUID());
    }

    /**
     * The box came back: what he sent, against what it was offered. True when this handled the wish (an idea sent as
     * it is, granted the instant way); false for the ordinary typed path. A blank send is a cancel and handles
     * nothing. Server thread.
     */
    public static boolean sent(ServerPlayer player, String typed) {
        Idea idea = OFFERED.remove(player.getUUID());
        if (idea == null) {
            return false;
        }
        String id = player.getUUID().toString();
        if (typed == null || WishText.sanitize(typed).isEmpty()) {
            com.moddingfromamod.agent.ActionLog.prefill(id, idea.rung().name(), "cleared");
            ignored(player.getUUID(), idea);
            return false;
        }
        if (!same(typed, idea.words())) {
            com.moddingfromamod.agent.ActionLog.prefill(id, idea.rung().name(), "edited");
            ignored(player.getUUID(), idea);
            return false;
        }
        com.moddingfromamod.agent.ActionLog.prefill(id, idea.rung().name(), "sent");
        History h = HISTORY.computeIfAbsent(player.getUUID(), k -> new History());
        h.ignoredInARow = 0;
        h.sent = idea.rung();
        h.sentAt = System.currentTimeMillis();
        if (!idea.recipe().isEmpty()) {
            WishService.submit(player, idea.words(), WishSource.PRESET, idea.recipe());
            return true;
        }
        if (idea.rung() == Rung.GO_TO && !idea.changeOf().isEmpty()) {
            // "take me to my castle", as offered: there at once; if it has gone since, his words go on as typed
            return WishGo.goThing(player, idea.changeOf(), idea.name()) == WishGo.Result.WENT;
        }
        if (!idea.change().isEmpty()) {
            var settings = com.moddingfromamod.wishbuilder.BuilderSettings.forPlayer(player.getUUID());
            String words = idea.words();
            // Tried on the editor when offered; if the make changed since and the edit is refused now, he still gets
            // his wish: the ordinary typed way, never nothing.
            com.moddingfromamod.wishbuilder.BuilderMake.modify(player, settings.allow(), idea.changeOf(), idea.change())
                    .thenAccept(r -> {
                        if (r.outcome() == com.moddingfromamod.wishbuilder.BuilderMake.Outcome.REFUSED) {
                            player.getServer().execute(() -> WishService.submit(player, words, WishSource.TYPED));
                        }
                    });
            return true;
        }
        return false;   // Moddy's, the guide's, or an idea checked as a sure typed wish: an ordinary wish, as typed
    }

    /** #202: an idea he cleared or replaced with his own words is never offered him again. */
    private static void ignored(UUID player, Idea idea) {
        History h = HISTORY.computeIfAbsent(player, k -> new History());
        h.shown.add(Recommender.key(idea.words()));
        h.ignoredInARow++;
    }

    /** The same words, ignoring case, spacing and end punctuation. Pure. */
    static boolean same(String a, String b) {
        return norm(a).equals(norm(b));
    }

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }

    /** The box was opened with other words: no idea of ours is in it. */
    public static void withdraw(UUID player) {
        OFFERED.remove(player);
    }

    /** ✖ pressed on the idea in his box: it goes, recorded as cleared, and the next box opens empty. */
    public static void clear(UUID player) {
        Idea idea = OFFERED.remove(player);
        if (idea != null) {
            com.moddingfromamod.agent.ActionLog.prefill(player.toString(), idea.rung().name(), "cleared");
            ignored(player, idea);
        }
        CLEARED.add(player);
    }

    /** Test seams. */
    public static void randomForTest(Random r) {
        random = r == null ? new Random() : r;
    }

    /** The idea his box holds now, or null. */
    public static Idea offered(UUID player) {
        return OFFERED.get(player);
    }

    public static void offerForTest(UUID player, Idea idea) {
        OFFERED.put(player, idea);
    }

    /** A test about something else opens HIS box with nothing offered (other players are untouched). */
    public static void quietForTest(UUID player) {
        QUIET.add(player);
    }

    public static void forget(UUID player) {
        QUIET.remove(player);
        AGENT.remove(player);
        KEPT.remove(player);
        GUIDED.remove(player);
        OFFERED.remove(player);
        CLEARED.remove(player);
        HISTORY.remove(player);
    }
}
