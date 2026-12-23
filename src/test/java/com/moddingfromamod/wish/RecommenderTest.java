package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.wish.Recommender.Candidate;
import com.moddingfromamod.wish.Recommender.Input;
import com.moddingfromamod.wish.Recommender.Kind;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** #202's rules, one by one, on the pure choice. */
class RecommenderTest {

    private static final Candidate BIGGER = new Candidate("Make my dragon bigger", Kind.BUILD_ON, null);
    private static final Candidate CASTLE = new Candidate("A red castle with a moat", Kind.SAME_INTEREST, null);
    private static final Candidate NEW = new Candidate("A sword that shoots lightning", Kind.SOMETHING_NEW, "starter_x");
    private static final Candidate GO = new Candidate("Take me to my castle", Kind.GO_TO, null);

    private static Input in(boolean justMade, int streak, boolean sessionStart, int ignored, boolean busy, Kind last,
                            Set<String> shown) {
        return new Input(k -> List.of(switch (k) {
            case BUILD_ON -> BIGGER;
            case SAME_INTEREST -> CASTLE;
            case SOMETHING_NEW -> NEW;
            case GO_TO -> GO;
        }), justMade, streak, sessionStart,
                ignored, busy, last, shown);
    }

    private static Candidate pick(Input in) {
        return Recommender.choose(in, s -> true, new Random(1));
    }

    @Test
    void rightAfterAMakeItBuildsOnIt() {
        assertEquals(BIGGER, pick(in(true, 1, false, 0, false, null, Set.of())));
        assertEquals(BIGGER, pick(in(true, 1, true, 0, false, null, Set.of())), "a make in the session beats something new");
    }

    @Test
    void aStreakOfOneKindOffersTheSameInterestEveryOtherTime() {
        assertEquals(CASTLE, pick(in(true, 2, false, 0, false, Kind.BUILD_ON, Set.of())));
        assertEquals(BIGGER, pick(in(true, 3, false, 0, false, Kind.SAME_INTEREST, Set.of())), "never twice running");
        assertEquals(CASTLE, pick(in(true, 3, false, 0, false, Kind.SAME_INTEREST, Set.of(Recommender.key(BIGGER.words())))),
                "but it is still the next best when the build-on was shown");
    }

    @Test
    void theStartOfASessionOrAnIgnoredIdeaIsSomethingNew() {
        assertEquals(NEW, pick(in(false, 1, true, 0, false, null, Set.of())));
        assertEquals(NEW, pick(in(false, 1, false, 1, false, Kind.BUILD_ON, Set.of())));
    }

    @Test
    void goToIsRotatedInNeverTwiceRunning() {
        assertEquals(GO, pick(in(false, 1, false, 0, false, Kind.BUILD_ON, Set.of())));
        assertEquals(BIGGER, pick(in(false, 1, false, 0, false, Kind.GO_TO, Set.of())));
    }

    @Test
    void nothingWhileAWishIsBeingMade() {
        assertNull(pick(in(true, 1, true, 0, true, null, Set.of())));
    }

    @Test
    void twoIgnoredInARowBacksOff() {
        assertNull(pick(in(false, 1, false, Recommender.BACK_OFF_AFTER, false, Kind.SOMETHING_NEW, Set.of())));
    }

    @Test
    void anIdeaShownAndNotSentIsNeverOfferedAgain() {
        Set<String> shown = Set.of(Recommender.key("make my DRAGON bigger!"));
        assertEquals(CASTLE, pick(in(true, 2, false, 0, false, Kind.SAME_INTEREST, shown)));
        Set<String> all = Set.of(Recommender.key(BIGGER.words()), Recommender.key(CASTLE.words()),
                Recommender.key(NEW.words()), Recommender.key(GO.words()));
        assertNull(pick(in(false, 2, false, 0, false, null, all)));
    }

    @Test
    void theSafetySweepStopsAFilledLine() {
        Candidate c = Recommender.choose(in(true, 1, false, 0, false, null, Set.of()), s -> !s.contains("dragon"),
                new Random(1));
        assertNull(c, "the build-on was the only idea after a make, and the sweep stopped it");
    }

    @Test
    void aLabelOrAnOverlongLineIsNeverOffered() {
        assertFalse(Recommender.offerable("A pet dragon that breathes fire!"));
        assertFalse(Recommender.offerable("A giant beast you ride - when you jump it leaps"));
        assertFalse(Recommender.offerable("dragon"));
        assertFalse(Recommender.offerable("a lowercase start"));
        assertFalse(Recommender.offerable("Give my {creature} wings"));
        assertFalse(Recommender.offerable("A".repeat(Recommender.LONGEST) + " b"));
        assertTrue(Recommender.offerable("Make my dragon bigger"));
        Candidate label = new Candidate("A slushie machine - fill it with ice!", Kind.SOMETHING_NEW, null);
        Input only = new Input(k -> k == Kind.SOMETHING_NEW ? List.of(label) : List.of(), false, 1, true, 0, false, null, Set.of());
        assertNull(Recommender.choose(only, s -> true, new Random(1)));
    }

    /** The dear check is asked only until one passes, never of every idea: the wish box waits for this. */
    @Test
    void onlyTheIdeasUpToTheChosenOneAreChecked() {
        int[] asked = {0};
        List<Candidate> many = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add(new Candidate("A castle number " + i, Kind.SOMETHING_NEW, i, () -> {
                asked[0]++;
                return true;
            }));
        }
        Set<Object> chosen = new java.util.HashSet<>();
        for (int seed = 0; seed < 400; seed++) {
            Input in = new Input(k -> {
                assertEquals(Kind.SOMETHING_NEW, k, "a kind whose turn never comes is never listed");
                return many;
            }, false, 1, true, 0, false, null, Set.of());
            chosen.add(Recommender.choose(in, s -> true, new Random(seed)).grant());
        }
        assertEquals(400, asked[0], "one check a choice when the first passes");
        assertEquals(40, chosen.size(), "every idea can still be chosen");
    }

    @Test
    void anIdeaThatIsNotSureIsPassedOver() {
        Candidate no = new Candidate("A locked castle", Kind.SOMETHING_NEW, null, () -> false);
        for (int seed = 0; seed < 20; seed++) {
            Input in = new Input(k -> k == Kind.SOMETHING_NEW ? List.of(no, NEW) : List.of(), false, 1, true, 0, false,
                    null, Set.of());
            assertEquals(NEW, Recommender.choose(in, s -> true, new Random(seed)));
        }
    }

    @Test
    void aStarterPhraseBecomesASentence() {
        assertEquals("Boots that let me double jump", Recommender.sentence("boots that let me DOUBLE JUMP!!!"));
        assertEquals("A giant beast I can ride", Recommender.sentence("a giant beast i can ride"));
        assertEquals("Make it rain chickens", Recommender.sentence("make it rain chickens"));
        assertEquals("A TNT cannon", Recommender.sentence("a TNT cannon"),
                "a short all-capitals word is a name, and stays");
    }
}
