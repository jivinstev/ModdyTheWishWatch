package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.moddingfromamod.wishbuilder.Apprentice;
import com.moddingfromamod.wishbuilder.BuilderAllowlist;
import com.moddingfromamod.wishbuilder.BuilderTree;
import com.moddingfromamod.wishbuilder.EditIdeas;
import com.moddingfromamod.wishbuilder.LibraryPresets;
import com.moddingfromamod.wishbuilder.RewishReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * #202: every idea is a real wish by construction. Every line of {@code nextwish/ideas.json}, filled for every example,
 * is read by the Apprentice as SURE and of the kind it names, and the re-wish reader leaves it alone for a player who
 * has things; every change offered on a thing the Magician made, and every "take me to", is read SURE as that change
 * or that trip to that thing; every starter's phrase is a sentence the box may show.
 */
class NextIdeaPoolTest {

    private static final BuilderTree TREE = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
    private static final Apprentice APPRENTICE = new Apprentice(TREE, Apprentice.english());
    private static final RewishReader READER = new RewishReader(TREE);

    /**
     * The creatures a player makes most, as {thing} is filled from them. Not every creature reads sure in every
     * template ("a fox I can ride" does not: the fox is a real mob, not a Builder body); that is why an idea is also
     * read again, for HIS creature, before it is offered ({@code NextIdeas.readAsNew}).
     */
    static final List<String> CREATURES = List.of("dragon", "cat", "horse", "pig", "whale", "wolf", "chicken");

    /** Things of his, of every kind the watch lists, with names Moddy gives and names a child chooses. */
    static final List<RewishReader.Thing> HIS = List.of(
            new RewishReader.Thing("sp_1", "species", "Skye the Dragon"),
            new RewishReader.Thing("sp_2", "species", "Blueberry"),
            new RewishReader.Thing("b_1", "build", "Lava Castle"),
            new RewishReader.Thing("b_2", "build", "Secret Treehouse"),
            new RewishReader.Thing("i_1", "item", "Lightning Sword"),
            new RewishReader.Thing("i_2", "item", "Gold Big Shiny Crown"));

    private static String sure(String words, String kind) {
        Apprentice.Answer a = APPRENTICE.match(words);
        if (a.offers().isEmpty()) {
            return "nothing offered";
        }
        Apprentice.Confidence c = APPRENTICE.confidence(words, a);
        if (c.band() != Apprentice.Band.SURE) {
            return "not sure (" + c.band() + ", " + a.reach() + ")";
        }
        if (!a.offers().get(0).kind().equals(kind)) {
            return "read as a " + a.offers().get(0).kind() + ", not a " + kind;
        }
        RewishReader.Answer r = READER.read(words, HIS, List.of(), "sp_1");
        if (r.band() != RewishReader.Band.NOTHING) {
            return "the re-wish reader takes it: " + r.intent() + " " + r.band() + " " + r.label();
        }
        return null;
    }

    @Test
    void everyNewWishIsReadSureAsItsKind() {
        List<String> wrong = new ArrayList<>();
        for (NextIdeaPool.Line l : NextIdeaPool.shipped().fresh()) {
            assertTrue(Recommender.offerable(l.words()), "not a sentence the box shows: " + l.words());
            String why = sure(l.words(), l.kind());
            if (why != null) {
                wrong.add(l.words() + ": " + why);
            }
        }
        assertTrue(wrong.isEmpty(), String.join("\n", wrong));
        assertTrue(NextIdeaPool.shipped().fresh().size() >= 20, "a pool big enough that ideas rarely repeat");
    }

    @Test
    void everyInterestTemplateFilledForEveryExampleIsReadSureAsItsKind() {
        List<String> wrong = new ArrayList<>();
        int filled = 0;
        for (NextIdeaPool.Line l : NextIdeaPool.shipped().interest()) {
            assertFalse(l.after().contains(l.kind()), "the same interest in ANOTHER kind: " + l);
            for (String creature : CREATURES) {
                for (String colour : EditIdeas.IDEA_SOLIDS) {
                    String words = NextIdeaPool.fill(l.words(), creature, colour);
                    if (words == null) {
                        continue;
                    }
                    filled++;
                    assertTrue(Recommender.offerable(words), "not a sentence the box shows: " + words);
                    String why = sure(words, l.kind());
                    if (why != null && !wrong.contains(words + ": " + why)) {
                        wrong.add(words + ": " + why);
                    }
                }
            }
        }
        assertTrue(filled > 0);
        assertTrue(wrong.isEmpty(), wrong.size() + "\n" + String.join("\n", wrong));
    }

    @Test
    void aTemplateMissingItsSlotIsNotFilled() {
        assertNull(NextIdeaPool.fill("A {colour} sword", "dragon", null));
        assertNull(NextIdeaPool.fill("A {thing} I can ride", "", "red"));
        assertEquals("A dragon I can ride", NextIdeaPool.fill("A {thing} I can ride", "Dragon", null));
        assertEquals("An orange sword", NextIdeaPool.fill("A {colour} sword", null, "orange"));
    }

    @Test
    void everyChangeOfferedOnAMagicianThingIsReadSureAsThatChange() {
        List<String> wrong = new ArrayList<>();
        for (RewishReader.Thing t : HIS) {
            String what = NextIdeas.what(t.what());
            String said = EditIdeas.said(t.name(), true, what);
            for (EditIdeas.Idea idea : EditIdeas.forMagician(what, said)) {
                assertTrue(Recommender.offerable(idea.words()), idea.words());
                RewishReader.Answer a = READER.read(idea.words(), HIS, List.of(), "sp_1");
                if (a.band() != RewishReader.Band.SURE || a.intent() != RewishReader.Intent.EDIT || !t.id().equals(a.label())) {
                    wrong.add(idea.words() + " about " + t.name() + " -> " + a.intent() + " " + a.band() + " " + a.label());
                }
            }
        }
        assertTrue(wrong.isEmpty(), wrong.size() + "\n" + String.join("\n", wrong));
    }

    @Test
    void everyTakeMeToIsReadSureAsATripToThatThing() {
        List<String> wrong = new ArrayList<>();
        for (RewishReader.Thing t : HIS) {
            String what = NextIdeas.what(t.what());
            if (!what.equals("creature") && !what.equals("building")) {
                continue;
            }
            String words = "Take me to " + EditIdeas.said(t.name(), true, what);
            RewishReader.Answer a = READER.read(words, HIS, List.of(), "sp_1");
            if (a.band() != RewishReader.Band.SURE || a.intent() != RewishReader.Intent.COMMAND || !"go".equals(a.verb())
                    || !t.id().equals(a.label())) {
                wrong.add(words + " -> " + a.intent() + " " + a.band() + " " + a.verb() + " " + a.label());
            }
        }
        assertTrue(wrong.isEmpty(), String.join("\n", wrong));
    }

    @Test
    void everyStarterPhraseIsASentenceAndMostFitTheBox() throws Exception {
        try (var in = getClass().getResourceAsStream("/starter-library/templates.json")) {
            var templates = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject()
                    .getAsJsonArray("templates");
            int fits = 0;
            for (var t : templates) {
                String words = Recommender.sentence(t.getAsJsonObject().get("phrase").getAsString());
                assertTrue(Character.isUpperCase(words.charAt(0)) && !words.contains("!"), words);
                // one longer than the box shows is never offered (Recommender.offerable); the rest must be
                fits += Recommender.offerable(words) ? 1 : 0;
                assertTrue(Recommender.offerable(words) || words.length() > Recommender.LONGEST,
                        "a starter's idea is not a sentence the box shows: " + words);
            }
            assertTrue(fits * 4 >= templates.size() * 3, "most starters fit the box: " + fits + " of " + templates.size());
        }
    }
}
