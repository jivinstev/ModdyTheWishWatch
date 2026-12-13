package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.moddingfromamod.ui.PickPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

/**
 * <b>Any Minecraft item as a Builder item</b> (#234): which items, with which trigger, is decided by rules over the
 * registry, never a list. The registry here is a small stand-in for the game's, set and cleared around each test.
 */
@ResourceLock("ItemBases.registry")
class ItemBasesTest {

    private static final Map<String, String> REGISTRY = new LinkedHashMap<>();

    static {
        for (String id : List.of("goat_horn", "brush", "spyglass", "stick", "bone", "egg", "ender_pearl", "apple",
                "golden_apple", "netherite_sword", "netherite_pickaxe", "turtle_helmet", "elytra", "shield",
                "bucket", "water_bucket", "fishing_rod", "zombie_spawn_egg", "oak_boat", "flint_and_steel",
                "command_block", "structure_block", "bow", "blaze_rod", "diamond_sword", "stone_sword", "sand", "cake",
                "chicken", "creaking_heart", "music_disc_blocks", "grass_block", "note_block", "fern")) {
            REGISTRY.put("minecraft:" + id, "common");
        }
        REGISTRY.put("minecraft:totem_of_undying", "uncommon");
        REGISTRY.put("minecraft:enchanted_golden_apple", "rare");
        REGISTRY.put("othermod:magic_trinket", "common");
    }

    @BeforeEach
    void give() {
        ItemBases.setRegistry(REGISTRY);
    }

    @AfterEach
    void clear() {
        ItemBases.setRegistry(Map.of());
    }

    @Test
    void eachItemRidesWhatItDoesWhenUsed() {
        assertEquals("on_use_done", ItemBases.triggerFor("minecraft:goat_horn"), "blown, then the wish");
        assertEquals("on_use_done", ItemBases.triggerFor("minecraft:spyglass"));
        assertEquals("held", ItemBases.triggerFor("minecraft:stick"), "nothing of its own: held and tapped, like a wand");
        assertEquals("on_throw_land", ItemBases.triggerFor("minecraft:ender_pearl"));
        assertEquals("on_consume", ItemBases.triggerFor("minecraft:apple"));
        assertEquals("on_hit", ItemBases.triggerFor("minecraft:netherite_sword"), "a weapon fires when it hits");
        assertEquals("on_mine", ItemBases.triggerFor("minecraft:netherite_pickaxe"), "a tool when it mines");
        assertEquals("worn_head", ItemBases.triggerFor("minecraft:turtle_helmet"));
        assertEquals("worn_chest", ItemBases.triggerFor("minecraft:elytra"));
        for (String taken : List.of("bucket", "water_bucket", "fishing_rod", "zombie_spawn_egg", "oak_boat", "flint_and_steel")) {
            assertNull(ItemBases.triggerFor("minecraft:" + taken), taken + "'s own use has no trigger to ride: a power would take it away");
        }
    }

    @Test
    void offeredByRuleNeverForbiddenNeverTwiceNeverAnotherModsUnknownItem() {
        assertNotNull(ItemBases.of("minecraft:goat_horn"));
        assertNotNull(ItemBases.of("minecraft:totem_of_undying"), "rare things are allowed: a wish is magic");
        assertNotNull(ItemBases.of("minecraft:enchanted_golden_apple"));
        assertNull(ItemBases.of("minecraft:command_block"), "never what a wish may not hand over");
        assertNull(ItemBases.of("minecraft:structure_block"));
        assertNull(ItemBases.of("minecraft:bucket"));
        assertNull(ItemBases.of("minecraft:bow"), "a bow IS the stock bow: offered once");
        assertNull(ItemBases.of("minecraft:blaze_rod"), "the wand's own tile is the wand");
        assertNull(ItemBases.of("minecraft:diamond_sword"), "the stock sword's own item");
        assertNull(ItemBases.of("othermod:magic_trinket"), "another mod's actions are not in the trigger table");
        BuilderItemPowers.Stock horn = BuilderItemPowers.stock("minecraft:goat_horn");
        assertNotNull(horn, "stock() finds a derived item by its registry id");
        assertEquals("minecraft:goat_horn", horn.base(), "built on the real item: every client draws it, and it is still blown");
        assertEquals("Goat Horn", horn.label());
        assertTrue(horn.words().contains("goat horn") && horn.words().contains("horn"),
                "its name, and its last word when no other item ends in it: " + horn.words());
        assertFalse(ItemBases.of("minecraft:netherite_sword").words().contains("sword"),
                "'sword' is the stock sword's word, never a derived item's");
    }

    @Test
    void aThingHeUsesAndFinishesTakesEveryHeldPower() {
        BuilderItemPowers.Stock horn = ItemBases.of("minecraft:goat_horn");
        BuilderItemPowers.Stock wand = BuilderItemPowers.stock("wand");
        assertEquals(BuilderItemPowers.fitting(wand).stream().map(BuilderItemPowers.Power::id).toList(),
                BuilderItemPowers.fitting(horn).stream().map(BuilderItemPowers.Power::id).toList(),
                "blown, then where he points or on him: the wand's powers");
        assertTrue(BuilderItemPowers.fitting(horn).stream().anyMatch(w -> w.id().equals("pets")));
        assertTrue(BuilderItemPowers.fitting(ItemBases.of("minecraft:netherite_sword")).stream()
                .anyMatch(w -> w.id().equals("lightning")), "a netherite sword that strikes lightning when it hits");
    }

    @Test
    void aBasicTierWorldKeepsItsNoRareThings() {
        assertNotNull(BuilderItemPowers.tiered(ItemBases.of("minecraft:goat_horn"), BuilderItemPowers.TIER_BASIC));
        assertNull(BuilderItemPowers.tiered(ItemBases.of("minecraft:totem_of_undying"), BuilderItemPowers.TIER_BASIC));
        assertNull(BuilderItemPowers.tiered(ItemBases.of("minecraft:netherite_sword"), BuilderItemPowers.TIER_BASIC));
        assertNotNull(BuilderItemPowers.tiered(ItemBases.of("minecraft:totem_of_undying"), BuilderItemPowers.TIER_ANY));
    }

    @Test
    void aHornThatCallsHisPetsIsMadeThroughTheMenus() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("item");
        assertTrue(f.page().tiles().stream().anyMatch(t -> t.id().equals(ItemBases.ANY_ID)), "🧰 on What is it?");
        assertTrue(f.press(ItemBases.ANY_ID).say().isEmpty());
        assertEquals(BuilderFlow.Step.ITEM_ANY_GROUP, f.step());
        assertTrue(f.press(ItemBases.GROUP_PREFIX + "use").say().isEmpty());
        assertEquals(BuilderFlow.Step.ITEM_ANY, f.step());
        assertTrue(f.page().tiles().stream().anyMatch(t -> t.id().equals(BuilderFlow.STOCK_PREFIX + "minecraft:goat_horn")));
        assertFalse(f.page().tiles().stream().anyMatch(t -> t.id().equals(BuilderFlow.STOCK_PREFIX + "minecraft:shield")),
                "a shield has nothing that fits it yet: not offered");
        assertTrue(f.press(BuilderFlow.STOCK_PREFIX + "minecraft:goat_horn").say().isEmpty());
        assertEquals(BuilderFlow.Step.ITEM_POWER, f.step());
        assertTrue(f.press("itempower:pets").say().isEmpty());
        BuilderSpec spec = f.spec(Map.of());
        assertEquals("minecraft:goat_horn", spec.opt("stock"));
        JsonObject made = BuilderLowering.lower(spec, "horn_test", LibraryPresets.SHIPPED).stream()
                .filter(c -> c.tool().equals("make_item")).findFirst().orElseThrow().args();
        assertEquals("on_use_done", made.get("shape").getAsString());
        assertEquals("call_pets", made.get("effect").getAsString());
        assertEquals("minecraft:goat_horn", made.get("base_item").getAsString());
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), BuilderAllowlist.REVIEWED.problems(spec).toString());
        // Back walks the way he came: the items, the groups, What is it?
        f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("item");
        f.press(ItemBases.ANY_ID);
        f.press(ItemBases.GROUP_PREFIX + "use");
        f.press(BuilderFlow.STOCK_PREFIX + "minecraft:goat_horn");
        f.press(PickPage.BACK_ID);
        assertEquals(BuilderFlow.Step.ITEM_ANY, f.step(), "back to the items he chose from");
        assertEquals(BuilderFlow.STOCK_PREFIX + "minecraft:goat_horn", f.page().tiles().stream()
                .filter(PickPage.Tile::selected).map(PickPage.Tile::id).findFirst().orElse(null));
        f.press(PickPage.BACK_ID);
        assertEquals(BuilderFlow.Step.ITEM_ANY_GROUP, f.step());
        f.press(PickPage.BACK_ID);
        assertEquals(BuilderFlow.Step.SHAPE, f.step());
    }

    @Test
    void aBigGroupTurnsItsPages() {
        Map<String, String> many = new LinkedHashMap<>(REGISTRY);
        for (int i = 0; i < 2 * PickPage.MAX_TILES; i++) {
            many.put("minecraft:test_trinket_" + i, "common");
        }
        ItemBases.setRegistry(many);
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("item");
        f.press(ItemBases.ANY_ID);
        f.press(ItemBases.GROUP_PREFIX + "hold");
        PickPage first = f.page();
        assertTrue(first.next(), "More, when a group is longer than a chest");
        f.press(PickPage.NEXT_ID);
        assertFalse(first.tiles().equals(f.page().tiles()), "More shows the next chest");
        String later = f.page().tiles().get(0).id();
        assertTrue(f.press(later).say().isEmpty(), "an item on a later page is pressed like any other");
        assertEquals(BuilderFlow.Step.ITEM_POWER, f.step());
    }

    @Test
    void theApprenticeReadsAnItemByItsName() {
        // "calls ALL my pets" is the sentence model's to read (not loaded in a unit test); the item is the keywords'.
        BuilderTree tree = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        List<Apprentice.Pick> picks = new Apprentice(tree, Apprentice.english())
                .match("a horn that calls my pets").offers();
        assertFalse(picks.isEmpty(), "the Apprentice offers something");
        Apprentice.Pick top = picks.get(0);
        assertEquals(BuilderFlow.STOCK_PREFIX + "minecraft:goat_horn", top.first("shape"), "its first tile is the horn: " + top);
        assertEquals("itempower:pets", top.first("power"));
        BuilderSpec spec = ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, tree, top);
        assertEquals("minecraft:goat_horn", spec.opt("stock"));
    }

    @Test
    void anItemLeadsOnlyAsTheHeadOfTheOpeningPhrase() {
        List<String> horn = List.of("a", "horn", "that", "calls", "my", "pets");
        assertTrue(Apprentice.openingHead(horn, 1, 2), "a horn THAT…");
        assertTrue(Apprentice.openingHead(List.of("a", "torch", "i", "can", "hold"), 1, 2), "a torch I can hold");
        assertTrue(Apprentice.openingHead(List.of("give", "me", "a", "horn"), 3, 4), "the last word");
        assertFalse(Apprentice.openingHead(List.of("a", "shovel", "that", "digs", "in", "sand"), 5, 6), "after a clause");
        assertFalse(Apprentice.openingHead(List.of("a", "castle", "made", "of", "cake"), 4, 5), "a material");
        assertFalse(Apprentice.openingHead(List.of("a", "chicken", "dragon"), 1, 2), "a word that describes the next");
        assertTrue(Apprentice.derivedItem("stock:minecraft:goat_horn"));
        assertFalse(Apprentice.derivedItem("stock:wand"), "a stock item is the Builder's own");
    }

    @Test
    void theApprenticeNeverTurnsAMaterialATypoOrAMakesNameIntoAnItem() {
        BuilderTree tree = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        Apprentice a = new Apprentice(tree, Apprentice.english());
        for (String w : List.of("a shovel that digs super fast in sand", "a castle made of candy and cake",
                "a ferm that calls my pets", "a goat hron that calls my pets", "chicken but mini", "an orange heart")) {
            for (Apprentice.Pick p : a.match(w).offers()) {
                String shape = p.first("shape");
                assertFalse(shape.startsWith(BuilderFlow.STOCK_PREFIX) && Apprentice.derivedItem(shape),
                        "'" + w + "' offered a Minecraft item it did not name as the thing itself: " + p);
            }
        }
        // the chicken creature and the heart picture keep their names; the creaking heart keeps its own
        BuilderTree.Slot shape = tree.kinds().stream().filter(k -> k.id().equals("item")).flatMap(k -> k.forms().stream())
                .flatMap(f -> f.slots().stream()).filter(s -> s.id().equals("shape")).findFirst().orElseThrow();
        assertTrue(shape.entries().stream().noneMatch(e -> e.id().equals(BuilderFlow.STOCK_PREFIX + "minecraft:chicken")),
                "raw chicken is no answer to 'a chicken': the creature has that word");
        assertEquals(List.of("creaking heart"), shape.entries().stream()
                .filter(e -> e.id().equals(BuilderFlow.STOCK_PREFIX + "minecraft:creaking_heart")).findFirst().orElseThrow().words());
        assertFalse(ItemBases.of("minecraft:music_disc_blocks").words().contains("blocks"),
                "'blocks' ends many item names: no word for one of them");
    }

    private static BuilderFlow found(String words, BuilderAllowlist allow, boolean fromGroups) {
        BuilderFlow f = new BuilderFlow(allow, LibraryPresets.SHIPPED);
        f.press("item");
        if (fromGroups) {
            f.press(ItemBases.ANY_ID);
        }
        assertTrue(f.page().tiles().stream().anyMatch(t -> t.id().equals(BuilderFind.TILE_ID)), "🔍 Find on " + f.step());
        f.press(BuilderFind.TILE_ID);
        assertTrue(f.asking());
        f.find(words);
        return f;
    }

    @Test
    void findOnTheItemPagesFindsAnyItemThisWorldOffers() {
        // #239: from What is it?, and from the Any Minecraft item page
        for (boolean fromGroups : List.of(false, true)) {
            BuilderFlow f = found("goat horn", BuilderAllowlist.REVIEWED, fromGroups);
            assertTrue(f.found().stream().anyMatch(r -> r.id().equals("minecraft:goat_horn")), f.found().toString());
            f.press(BuilderFind.RESULT_PREFIX + "minecraft:goat_horn");
            assertEquals(BuilderFlow.Step.ITEM_POWER, f.step(), "a found item goes on to What does it do?");
            assertTrue(f.press("itempower:pets").say().isEmpty());
            assertEquals("minecraft:goat_horn", f.spec(Map.of()).opt("stock"));
        }
        // a misspelling still finds it; Back walks through the item's own group
        BuilderFlow f = found("spyglas", BuilderAllowlist.REVIEWED, false);
        assertTrue(f.found().stream().anyMatch(r -> r.id().equals("minecraft:spyglass")), f.found().toString());
        f.press(BuilderFind.RESULT_PREFIX + "minecraft:spyglass");
        f.press(PickPage.BACK_ID);
        assertEquals(BuilderFlow.Step.ITEM_ANY, f.step(), "back to the items of its group");
        // a stock item is found as the stock item it is
        f = found("bow", BuilderAllowlist.REVIEWED, false);
        assertTrue(f.found().stream().anyMatch(r -> r.id().equals("minecraft:bow")), f.found().toString());
        f.press(BuilderFind.RESULT_PREFIX + "minecraft:bow");
        assertEquals(BuilderFlow.Step.ITEM_POWER, f.step());
        assertTrue(f.press("itempower:lightning").say().isEmpty());
        assertEquals("bow", f.spec(Map.of()).opt("stock"));
        // never what this world does not offer: a forbidden item, an item nothing can ride, a rare thing at the basic tier
        f = found("command block", BuilderAllowlist.REVIEWED, false);
        assertTrue(f.found().stream().noneMatch(r -> r.id().equals("minecraft:command_block")), f.found().toString());
        f = found("bucket", BuilderAllowlist.REVIEWED, false);
        assertTrue(f.found().stream().noneMatch(r -> r.id().equals("minecraft:bucket")), f.found().toString());
        BuilderAllowlist basic = BuilderAllowlist.REVIEWED.withItemTier(BuilderItemPowers.TIER_BASIC);
        f = found("totem", basic, false);
        assertTrue(f.found().stream().noneMatch(r -> r.id().equals("minecraft:totem_of_undying")), f.found().toString());
        f = found("totem", BuilderAllowlist.REVIEWED, false);
        assertTrue(f.found().stream().anyMatch(r -> r.id().equals("minecraft:totem_of_undying")), f.found().toString());
    }

    /** #378: another mod's item is offered by what its own data says, never one that places a block entity. */
    @Test
    void anotherModsItemIsABaseByWhatItsDataSays() {
        Map<String, String> reg = new LinkedHashMap<>(REGISTRY);
        reg.put("othermod:frost_blade", "rare");
        reg.put("othermod:storm_staff", "common");
        reg.put("othermod:crown", "common");
        reg.put("othermod:machine", "common");
        reg.put("moddingfromamod:wish_watch", "common");
        Map<String, String> mods = new LinkedHashMap<>();
        mods.put("othermod:frost_blade", "on_hit");     // its components: a weapon
        mods.put("othermod:storm_staff", "");           // they say nothing: held and tapped, never dropped
        mods.put("othermod:crown", "worn_head");
        mods.put("moddingfromamod:wish_watch", "");     // Moddy's own is never a base, whatever it is handed
        // othermod:machine places a block entity: ItemBaseRegistry never hands it over as a mod's item
        ItemBases.setRegistry(reg, mods);
        assertEquals("on_hit", ItemBases.of("othermod:frost_blade").shape());
        assertEquals("weapons", ItemBases.groupOf(ItemBases.of("othermod:frost_blade").shape()));
        assertEquals("held", ItemBases.of("othermod:storm_staff").shape());
        assertEquals("worn_head", ItemBases.of("othermod:crown").shape());
        assertEquals(null, ItemBases.of("othermod:machine"), "a block entity's item is not offered");
        assertEquals(null, ItemBases.of("othermod:magic_trinket"), "an item not handed over as a mod's is not offered");
        assertEquals(null, ItemBases.of("moddingfromamod:wish_watch"), "never Moddy's own");
        assertEquals("Frost Blade", ItemBases.of("othermod:frost_blade").label());
        assertEquals(false, ItemBases.offeredAt(ItemBases.of("othermod:frost_blade"), BuilderItemPowers.TIER_BASIC),
                "a rare item is not offered at the basic tier");
    }

    /**
     * A dedicated server with no language entry for a mod's item names it by its raw key, and a mod's names carry
     * apostrophes: neither may stop the Apprentice's matcher from building (it did: one key cost every typed wish).
     */
    @Test
    void aModItemNamedByItsRawKeyOrWithSymbolsStillBuildsTheMatcher() {
        java.util.List<com.moddingfromamod.content.ContentIndex.Entry> entries = new java.util.ArrayList<>();
        com.moddingfromamod.content.Found.use(null);
        entries.addAll(com.moddingfromamod.content.Found.index().entries());
        entries.add(new com.moddingfromamod.content.ContentIndex.Entry("othermod:creeper_minion_tracker",
                com.moddingfromamod.content.ContentIndex.Kind.ITEM, "item.othermod.creeper_minion_tracker"));
        entries.add(new com.moddingfromamod.content.ContentIndex.Entry("othermod:sculptor_staff",
                com.moddingfromamod.content.ContentIndex.Kind.ITEM, "Geomancer's Staff"));
        var ix = new com.moddingfromamod.content.ContentIndex(entries, Apprentice.english());
        com.moddingfromamod.content.Found.use(() -> ix);
        try {
            Map<String, String> reg = new LinkedHashMap<>(REGISTRY);
            reg.put("othermod:creeper_minion_tracker", "common");
            reg.put("othermod:sculptor_staff", "common");
            Map<String, String> mods = new LinkedHashMap<>();
            mods.put("othermod:creeper_minion_tracker", "");
            mods.put("othermod:sculptor_staff", "");
            ItemBases.setRegistry(reg, mods);
            assertEquals("Creeper Minion Tracker", ItemBases.of("othermod:creeper_minion_tracker").label(), "named from its id");
            assertEquals("Geomancer's Staff", ItemBases.of("othermod:sculptor_staff").label(), "its own name, shown as it is");
            BuilderTree tree = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
            Apprentice a = new Apprentice(tree, Apprentice.english());   // threw on the raw key
            assertTrue(a.match("a creeper minion tracker that glows").offers().stream()
                    .anyMatch(o -> o.picks().getOrDefault("shape", List.of()).stream().anyMatch(v -> v.endsWith("creeper_minion_tracker"))),
                    "and it is read by its words: " + a.match("a creeper minion tracker that glows").offers());
        } finally {
            com.moddingfromamod.content.Found.use(null);
        }
    }

    @Test
    void aRawKeyIsNamedFromItsId() {
        assertEquals("Creeper Minion Tracker", com.moddingfromamod.content.ContentIndex.readableName(
                "item.mutantmonsters.creeper_minion_tracker", "mutantmonsters:creeper_minion_tracker"));
        assertEquals("Frost Wraith", com.moddingfromamod.content.ContentIndex.readableName("", "gtmod:frost_wraith"));
        assertEquals("Mr. Wobbles", com.moddingfromamod.content.ContentIndex.readableName("Mr. Wobbles", "gtmod:wobbles"));
        assertEquals("Geomancer's Staff", com.moddingfromamod.content.ContentIndex.readableName("Geomancer's Staff", "x:y"));
    }
}
