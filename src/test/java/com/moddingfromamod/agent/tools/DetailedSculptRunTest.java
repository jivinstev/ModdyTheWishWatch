package com.moddingfromamod.agent.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.ActionLog;
import com.moddingfromamod.plugin.PluginScope;
import com.moddingfromamod.plugin.Plugins;
import com.moddingfromamod.runtime.RuntimeConfig;
import com.moddingfromamod.species.DetailedCreatures;
import com.moddingfromamod.species.DetailedSculpt;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code sculpt_creature}'s {@code quality}: fast by default, high handed to a server's {@link DetailedCreatures}
 * maker, whose steps reach the wish's bar as it reports them, and the fast creature whenever there is no maker or it
 * does not answer.
 */
@ExtendWith(PluginScope.class)
class DetailedSculptRunTest {

    private static final String HOME = ModdingFromAModMod.MODID + ".home";
    private String homeBefore;

    @BeforeEach
    void ownHome(@TempDir Path dir) {
        homeBefore = System.getProperty(HOME);
        System.setProperty(HOME, dir.toString());
        RuntimeConfig.invalidate();
        ActionLog.resetForTest();
        DetailedSculptRun.waitMsForTest = 0;
    }

    @AfterEach
    void restore() {
        if (homeBefore == null) {
            System.clearProperty(HOME);
        } else {
            System.setProperty(HOME, homeBefore);
        }
        RuntimeConfig.invalidate();
        ActionLog.resetForTest();
        DetailedSculptRun.waitMsForTest = 0;
    }

    private static JsonObject j(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static final String HIGH_CALL = "{\"id\":\"ember\",\"name\":\"Ember\",\"quality\":\"high\","
            + "\"parts\":[{\"name\":\"body\",\"from\":[0,0,0],\"to\":[8,8,8],\"colour\":\"red\"}],"
            + "\"kits\":[{\"kit\":\"wing\",\"on\":\"body\"}]}";

    /** What reached the bar: each step's words and fraction, and the end. */
    static final class Recorded implements DetailedSculptRun.Shown.Sink {
        final List<String> words = new ArrayList<>();
        final List<Float> fractions = new ArrayList<>();
        boolean ended;

        @Override
        public synchronized void step(String w, float f) {
            words.add(w);
            fractions.add(f);
        }

        @Override
        public synchronized void end() {
            ended = true;
        }
    }

    private static DetailedCreatures.Ask ask() {
        return new DetailedCreatures.Ask(UUID.randomUUID(), UUID.randomUUID(), "a really detailed dragon", "",
                "ember", "Ember", null, j(HIGH_CALL));
    }

    // ---- the schema ----

    @Test
    void theSchemaOffersFastAndHighAndSaysTheTradeoff() {
        JsonObject q = new SculptCreatureTool().inputSchema().getAsJsonObject("properties").getAsJsonObject("quality");
        assertEquals("string", q.get("type").getAsString());
        JsonArray e = q.getAsJsonArray("enum");
        assertEquals(List.of("fast", "high"), List.of(e.get(0).getAsString(), e.get(1).getAsString()));
        String d = q.get("description").getAsString();
        String first = d.substring(0, d.indexOf(". ") + 1);
        assertTrue(first.length() <= com.moddingfromamod.agent.ToolDescriptions.SHORT_ARG_CHARS,
                "the short tool list keeps the first sentence, whole: " + first);
        assertTrue(first.contains("only if the child explicitly asks") && first.contains("default \"fast\""), first);
        assertTrue(d.contains("ONLY when the child explicitly asks for detail, realism, high quality or a lifelike look"), d);
        assertTrue(d.contains("about 90 seconds more"), d);
        assertTrue(d.contains("Never choose it on your own"), d);
        assertFalse(new SculptCreatureTool().inputSchema().getAsJsonArray("required").toString().contains("quality"),
                "fast is the default: quality is never required");
        String summary = com.moddingfromamod.agent.ToolDescriptions.SUMMARIES.get("sculpt_creature");
        assertTrue(summary.contains("quality \"high\"") && summary.contains("never on your own; default fast"), summary);
    }

    // ---- no maker: the plain single-player game ----

    @Test
    void withNoMakerHighIsTheFastCreatureAndTheReplySaysSo() {
        DetailedSculptRun.Result r = DetailedSculptRun.resolve(j(HIGH_CALL));
        assertEquals(DetailedSculpt.Outcome.NOT_AVAILABLE, r.outcome());
        assertFalse(r.args().has("quality"));
        assertEquals(1, r.args().getAsJsonArray("parts").size(), "the fast shape the call carried");
        assertTrue(r.args().has("kits"));
        assertTrue(r.note().contains("HIGH QUALITY is not available here, so this is the standard creature"), r.note());
    }

    @Test
    void aFastCallIsUntouchedAndSaysNothing() {
        JsonObject call = j("{\"id\":\"ember\",\"parts\":[]}");
        DetailedSculptRun.Result r = DetailedSculptRun.resolve(call);
        assertNull(r.outcome());
        assertEquals("", r.note());
        assertEquals(call, r.args());
        DetailedSculptRun.Result fast = DetailedSculptRun.resolve(j("{\"id\":\"ember\",\"quality\":\"fast\"}"));
        assertNull(fast.outcome());
        assertFalse(fast.args().has("quality"));
    }

    @Test
    void aRegisteredMakerIsAskedForHighOnly() {
        AtomicBoolean asked = new AtomicBoolean();
        Plugins.shared().replaceForTest(DetailedCreatures.class, (a, p) -> {
            asked.set(true);
            return DetailedCreatures.Answer.notHandled();
        });
        try {
            DetailedSculptRun.resolve(j("{\"id\":\"ember\"}"));
            assertFalse(asked.get(), "a fast creature never reaches the maker");
            DetailedSculptRun.Result r = DetailedSculptRun.resolve(j(HIGH_CALL));
            assertTrue(asked.get());
            assertEquals(DetailedSculpt.Outcome.NOT_HANDLED, r.outcome());
            assertTrue(r.note().contains("standard creature"), r.note());
        } finally {
            Plugins.shared().replaceForTest(DetailedCreatures.class, null);
        }
    }

    // ---- a maker, and its steps on the bar ----

    /** A maker that hangs a few bones of a larger shape: the shape reaches the build beside the bones, uncut. */
    @Test
    void aMakersFullShapeTravelsWithItsBones() {
        StringBuilder big = new StringBuilder("[");
        for (int i = 0; i < 100; i++) {
            big.append(i == 0 ? "" : ",").append("{\"name\":\"s").append(i).append("\"}");
        }
        big.append("]");
        DetailedCreatures maker = (a, p) -> DetailedCreatures.Answer.made(j("{\"parts\":[{\"name\":\"body\"},"
                + "{\"name\":\"head\"}],\"" + DetailedSculpt.FULL_SHAPE + "\":" + big + "}"));
        DetailedSculptRun.Result r = DetailedSculptRun.ask(maker, ask(),
                new DetailedSculptRun.Shown("Ember", "", new Recorded()), DetailedSculpt.merged(j(HIGH_CALL), null),
                () -> false);
        assertEquals(DetailedSculpt.Outcome.MADE, r.outcome());
        assertEquals(2, r.args().getAsJsonArray("parts").size());
        assertEquals(100, r.args().getAsJsonArray(DetailedSculpt.FULL_SHAPE).size());
        // and a fast call cannot carry one
        JsonObject sneaky = j(HIGH_CALL.replace("\"high\"", "\"fast\"").replace("{\"id\"",
                "{\"" + DetailedSculpt.FULL_SHAPE + "\":[],\"id\""));
        assertFalse(DetailedSculptRun.resolve(sneaky).args().has(DetailedSculpt.FULL_SHAPE));
    }

    @Test
    void aMakersStepsReachTheBarAsItReportsThemAndItsShapeIsBuilt() {
        Recorded bar = new Recorded();
        DetailedSculptRun.Shown shown = new DetailedSculptRun.Shown("Ember", "abcd1234", bar);
        DetailedCreatures maker = (a, p) -> {
            p.step("Imagining a dragon called Ember...", 0.1);
            p.step("Sculpting Ember in 3D...", 0.4);
            p.step(0.7);   // the core's own words for that point
            p.step("Bringing Ember into the world...", 0.95);
            JsonObject shape = j("{\"parts\":[{\"name\":\"a\"},{\"name\":\"b\"},{\"name\":\"c\"}]}");
            return DetailedCreatures.Answer.made(shape, "the tail is a little shorter");
        };
        DetailedSculptRun.Result r = DetailedSculptRun.ask(maker, ask(), shown, DetailedSculpt.merged(j(HIGH_CALL), null),
                () -> false);
        shown.close();
        assertEquals(List.of("Imagining your Ember...", "Imagining a dragon called Ember...", "Sculpting Ember in 3D...",
                "Teaching your Ember to walk...", "Bringing Ember into the world..."), bar.words,
                "the core's first words at once, then the maker's own, as it said them");
        assertEquals(0f, bar.fractions.get(0), 1e-6);
        assertEquals(0.95f, bar.fractions.get(4), 1e-6);
        assertTrue(bar.ended, "the bar goes back to the plan");
        assertEquals(DetailedSculpt.Outcome.MADE, r.outcome());
        assertEquals(3, r.args().getAsJsonArray("parts").size());
        assertFalse(r.args().has("kits"), "the fast kits are not stuck on the detailed body");
        assertEquals("ember", r.args().get("id").getAsString());
        assertTrue(r.note().contains("HIGH QUALITY") && r.note().contains("the tail is a little shorter"), r.note());
        assertTrue(shown.stopped(), "closed: a late step shows nothing");
        shown.step("late", 1);
        assertEquals(5, bar.words.size());
    }

    @Test
    void wordsAChildMustNotReadAreTheCoresOwn() {
        Recorded bar = new Recorded();
        DetailedSculptRun.Shown shown = new DetailedSculptRun.Shown("Ember", "abcd1234", bar);
        shown.step("Ember wants cocaine", 0.3);   // a CLEARLY term of the shipped lexicon
        shown.step("   \n ", 0.6);
        assertEquals(List.of("Sculpting your Ember in 3D...", "Teaching your Ember to walk..."), bar.words);
    }

    @Test
    void aMakerThatFailsOrHangsGivesTheFastCreature() {
        JsonObject fast = DetailedSculpt.merged(j(HIGH_CALL), null);
        DetailedSculptRun.Result threw = DetailedSculptRun.ask((a, p) -> {
            throw new IllegalStateException("no");
        }, ask(), new DetailedSculptRun.Shown("Ember", "", new Recorded()), fast, () -> false);
        assertEquals(DetailedSculpt.Outcome.FAILED, threw.outcome());
        assertEquals(fast, threw.args());

        DetailedSculptRun.Result nothing = DetailedSculptRun.ask((a, p) -> null, ask(),
                new DetailedSculptRun.Shown("Ember", "", new Recorded()), fast, () -> false);
        assertEquals(DetailedSculpt.Outcome.NOT_HANDLED, nothing.outcome());

        DetailedSculptRun.waitMsForTest = 300;
        DetailedSculptRun.Shown shown = new DetailedSculptRun.Shown("Ember", "", new Recorded());
        long t0 = System.currentTimeMillis();
        DetailedSculptRun.Result hung = DetailedSculptRun.ask((a, p) -> {
            while (!p.stopped()) {
                sleep(20);
            }
            return DetailedCreatures.Answer.made(j("{\"parts\":[]}"));
        }, ask(), shown, fast, () -> false);
        assertEquals(DetailedSculpt.Outcome.FAILED, hung.outcome());
        assertEquals(fast, hung.args(), "the fast creature, not the late answer");
        assertTrue(System.currentTimeMillis() - t0 < 5_000, "it stopped waiting");
        shown.close();
    }

    @Test
    void aStoppedWishStopsWaitingAtOnce() {
        AtomicBoolean ended = new AtomicBoolean();
        DetailedSculptRun.Shown shown = new DetailedSculptRun.Shown("Ember", "", new Recorded());
        DetailedSculptRun.Result r = DetailedSculptRun.ask((a, p) -> {
            ended.set(true);
            while (!p.stopped()) {
                sleep(20);
            }
            return DetailedCreatures.Answer.notHandled();
        }, ask(), shown, DetailedSculpt.merged(j(HIGH_CALL), null), ended::get);
        assertEquals(DetailedSculpt.Outcome.STOPPED, r.outcome());
        assertEquals("", r.note());
        shown.close();
    }

    // ---- a stand-in teaches no button ----

    @Test
    void aWishWhoseDetailedCreatureFellBackTeachesNoButton() {
        var run = com.moddingfromamod.marshal.WishRun.detachedForTest(UUID.randomUUID(), UUID.randomUUID(),
                "a really detailed wolf");
        assertNull(DetailedSculptRun.noButtonBecause(run), "nothing yet");
        DetailedSculptRun.remember(run, "detailed_wolf", DetailedSculpt.Outcome.NOT_HANDLED);
        String why = DetailedSculptRun.noButtonBecause(run);
        assertTrue(why != null && why.contains("detailed_wolf is a stand-in for a detailed creature")
                && why.contains("the next wish for it asks for the detailed one again"), why);
        assertNull(FinishWishTool.teachingRefusal(null, run, true, p -> false),
                "and finish_wish does not ask it to teach one");
        DetailedSculptRun.remember(run, "detailed_wolf", DetailedSculpt.Outcome.STOPPED);
        assertTrue(DetailedSculptRun.noButtonBecause(run) != null, "a stop changes nothing");
        DetailedSculptRun.remember(run, "detailed_wolf", DetailedSculpt.Outcome.MADE);
        assertNull(DetailedSculptRun.noButtonBecause(run), "made after all: it may be taught");
        DetailedSculptRun.remember(run, "other", DetailedSculpt.Outcome.FAILED);
        assertTrue(DetailedSculptRun.noButtonBecause(run) != null, "too slow is a stand-in too");
    }

    @Test
    void withNoMakerTheFastCreatureMayBeTaught() {
        var run = com.moddingfromamod.marshal.WishRun.detachedForTest(UUID.randomUUID(), UUID.randomUUID(), "w");
        DetailedSculptRun.remember(run, "wolf", DetailedSculpt.Outcome.NOT_AVAILABLE);
        assertNull(DetailedSculptRun.noButtonBecause(run), "with no maker every wish for it is the fast one");
        assertFalse(DetailedSculptRun.standsIn(DetailedSculpt.Outcome.MADE));
        assertTrue(DetailedSculptRun.standsIn(DetailedSculpt.Outcome.NOT_HANDLED));
        assertTrue(DetailedSculptRun.standsIn(DetailedSculpt.Outcome.FAILED));
    }

    // ---- the Ask's character: a named character, never a real animal ----

    private static java.util.Optional<com.moddingfromamod.reference.CharacterResolver.Resolved> subject(String name,
            com.moddingfromamod.reference.SubjectKind kind) {
        return java.util.Optional.of(new com.moddingfromamod.reference.CharacterResolver.Resolved(name, kind));
    }

    @Test
    void aRealAnimalIsNoCharacterAndANamedCharacterIs() {
        var none = java.util.Optional.<com.moddingfromamod.reference.CharacterResolver.Resolved>empty();
        java.util.function.Function<String, java.util.Optional<com.moddingfromamod.reference.CharacterResolver.Resolved>>
                classify = n -> n.equals("Spikor") ? subject(n, com.moddingfromamod.reference.SubjectKind.CHARACTER)
                        : subject(n, com.moddingfromamod.reference.SubjectKind.CREATURE);
        assertEquals("", DetailedSculptRun.characterFor(subject("Wolf", com.moddingfromamod.reference.SubjectKind.CREATURE),
                java.util.Optional.empty(), classify), "\"a really detailed wolf\" is a wolf, made from the words");
        assertEquals("Spikor", DetailedSculptRun.characterFor(
                subject("Spikor", com.moddingfromamod.reference.SubjectKind.CHARACTER), java.util.Optional.empty(), classify));
        assertEquals("", DetailedSculptRun.characterFor(subject("Someone", com.moddingfromamod.reference.SubjectKind.PERSON),
                java.util.Optional.empty(), classify));
        assertEquals("", DetailedSculptRun.characterFor(subject("Wolf", com.moddingfromamod.reference.SubjectKind.CREATURE),
                java.util.Optional.of("Spikor"), classify), "the words' own subject wins over the creature's lineage");
        assertEquals("Spikor", DetailedSculptRun.characterFor(none, java.util.Optional.of("Spikor"), classify),
                "a creature whose lineage is a character keeps it");
        assertEquals("", DetailedSculptRun.characterFor(none, java.util.Optional.of("Wolf"), classify),
                "a lineage that is a real animal is no character");
        assertEquals("", DetailedSculptRun.characterFor(none, java.util.Optional.empty(), classify));
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
