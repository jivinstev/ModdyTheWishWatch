package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.moddingfromamod.content.ContentIndex;
import com.moddingfromamod.content.Found;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * #376 / #377: a creature's FROM and a rule's WHO take ANY installed creature, a mod's and a boss included, through
 * 🔍 Find and through the Apprentice. A mod's creature is a synthetic one here ({@code gtmod:sky_whale}, beside the
 * committed snapshot's vanilla ones), because the content index is all these paths read; {@code BuilderAnyMobGameTest}
 * makes a real one with a vanilla creature that is on neither list.
 */
class BuilderAnyMobTest {

    private static final String WHALE = "gtmod:sky_whale";

    @BeforeEach
    void installAModsCreature() {
        List<ContentIndex.Entry> entries = new ArrayList<>(snapshot().entries());
        entries.add(new ContentIndex.Entry(WHALE, ContentIndex.Kind.MOB, "Sky Whale"));
        ContentIndex ix = new ContentIndex(entries, Apprentice.english());
        Found.use(() -> ix);
    }

    @AfterEach
    void back() {
        Found.use(null);
    }

    private static ContentIndex snapshot() {
        Found.use(null);
        return Found.index();
    }

    private static BuilderFlow creature(BuilderAllowlist allow) {
        BuilderFlow f = new BuilderFlow(allow, LibraryPresets.SHIPPED);
        f.press("creature");
        return f;
    }

    @Test
    void aCreaturesFromFindsAModsCreatureAndABoss() {
        BuilderFlow f = creature(BuilderAllowlist.REVIEWED);
        assertEquals(BuilderFlow.Step.FROM, f.step());
        assertTrue(f.findable(), "the creature page has a 🔍 Find");
        f.find("sky wale");                                   // misspelt, as a child types it
        assertTrue(f.found().stream().anyMatch(r -> r.id().equals(WHALE)), "found: " + f.found());
        f.press(BuilderFind.tileId(f.found().stream().filter(r -> r.id().equals(WHALE)).findFirst().orElseThrow()));
        // #452: a found creature that can fight is first offered its one move, "Fights…"; then only how many
        assertEquals(BuilderFlow.Step.ABILITIES, f.step(), "a found creature that can fight is offered Fights…");
        f.press(com.moddingfromamod.ui.PickPage.NEXT_ID);
        assertEquals(BuilderFlow.Step.TUNE, f.step(), "a found creature asks only Fights… and how many");
        assertEquals("Real Sky Whales", f.pickedLabel());
        BuilderSpec spec = f.spec(Map.of("count", "1"));
        assertEquals("mob:" + WHALE, spec.from());
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), "" + BuilderAllowlist.REVIEWED.problems(spec));
        assertTrue(BuilderLowering.lower(spec, "x_1", LibraryPresets.SHIPPED).toString().contains(WHALE));

        BuilderFlow g = creature(BuilderAllowlist.REVIEWED);
        g.find("warden");                                     // a boss: offered, and the spawn budget caps how many
        assertTrue(g.found().stream().anyMatch(r -> r.id().equals("minecraft:warden")), "found: " + g.found());
        assertEquals(1, BuilderCounts.most(BuilderAllowlist.REVIEWED, BuilderSpec.Kind.CREATURE, "mob:minecraft:warden"));
        g.find("wish mob");                                   // never Moddy's own
        assertTrue(g.found().stream().noneMatch(r -> r.id().startsWith(Found.OWN)), "found: " + g.found());
    }

    @Test
    void foundCreaturesNoLongerWaitOnTheFarmAnimals() {
        // A world that lists rule mobs but no farm animal still offers real mobs found by name (#376).
        Set<String> ids = new java.util.HashSet<>(BuilderAllowlist.REVIEWED.ids());
        for (String m : BuilderFlow.FARM_ANIMALS) {
            ids.remove("mob:minecraft:" + m);
        }
        ids.add("mob:minecraft:zombie");
        BuilderAllowlist noFarm = new BuilderAllowlist(Set.of(BuilderSpec.Kind.values()), ids,
                Set.of("friendly", "shy", "wild", "guard", "pet", "stays"), BuilderCounts.TOP);
        BuilderFlow f = creature(noFarm);
        assertTrue(f.findable());
        assertTrue(f.press("mob:" + WHALE).say().isEmpty(), "a found creature on a world with no farm animals");
        // ...and a world that lists no mob at all offers none.
        Set<String> none = new java.util.HashSet<>(ids);
        none.removeIf(i -> i.startsWith("mob:"));
        BuilderAllowlist noMobs = new BuilderAllowlist(Set.of(BuilderSpec.Kind.values()), none,
                Set.of("friendly"), BuilderCounts.TOP);
        assertFalse(noMobs.offersFoundMobs());
        assertFalse(creature(noMobs).findable());
        assertFalse(creature(noMobs).press("mob:" + WHALE).say().isEmpty());
    }

    @Test
    void aRuleCanBeAboutAnyInstalledCreature() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("rule");
        f.press("when:mob_spawns");
        assertEquals(BuilderFlow.Step.WHO, f.step());
        assertTrue(f.findable(), "the WHO page has a 🔍 Find");
        assertEquals(9, f.whoTiles().size(), "the nine stay the default tiles");
        f.find("sky whale");
        BuilderFind.Result r = f.found().stream().filter(x -> x.id().equals(WHALE)).findFirst().orElseThrow();
        f.press(BuilderFind.tileId(r));
        assertEquals(BuilderFlow.Step.DOES, f.step());
        f.press("rule:glow");
        BuilderSpec spec = f.spec(Map.of());
        assertEquals("mob:" + WHALE, spec.opt("who"));
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), "" + BuilderAllowlist.REVIEWED.problems(spec));
        String calls = BuilderLowering.lower(spec, "r_1", LibraryPresets.SHIPPED).toString();
        assertTrue(calls.contains("\"who\":\"" + WHALE + "\""), calls);
        assertEquals("Sky Whales", BuilderFlow.whoLabel("mob:" + WHALE));
        assertEquals("minecraft:paper", BuilderFlow.mobIcon(WHALE), "a creature with no egg is paper");
        assertEquals("minecraft:cow_spawn_egg", BuilderFlow.mobIcon("minecraft:cow"));
        // A rule about him (jump) takes no mob, found or not.
        BuilderFlow j = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        j.press("rule");
        j.press("when:jumps");
        assertFalse(j.foundWho("mob:" + WHALE));
    }

    @Test
    void theApprenticeReadsAModsCreatureInARuleAndAnEvent() {
        BuilderTree tree = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        Apprentice a = new Apprentice(tree, Apprentice.english());
        Apprentice.Pick rule = a.match("when a sky whale spawns it glows").offers().get(0);
        assertEquals("rule", rule.kind());
        assertEquals(List.of("mob:" + WHALE), rule.picks().get("who"));
        // a listed mob inside a longer name is not that mob; a listed mob alone is still the page's own tile
        assertEquals(List.of("mob:minecraft:zombie"), a.match("when a zombie dies it drops a cake").offers().get(0).picks().get("who"));
        Apprentice.Pick event = a.match("make it rain sky whales").offers().get(0);
        assertEquals("event", event.kind(), "the event that drops them comes before the bare creature: " + event);
        assertEquals(List.of("what:" + WHALE), event.picks().get("what"));
        // ...and the bare creature is still offered.
        assertTrue(a.match("a sky whale").offers().get(0).picks().get("from").contains("mob:" + WHALE));
    }
}
