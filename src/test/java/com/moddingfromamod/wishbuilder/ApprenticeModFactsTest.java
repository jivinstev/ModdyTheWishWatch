package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.content.ContentFacts;
import com.moddingfromamod.content.ContentIndex;
import com.moddingfromamod.content.Found;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * #399, #400: a mod's display name narrows a wish ("a beasts of legend gargoyle"), and boss, hostile, friendly and pet
 * narrow its creatures by the content index's facts ("a gt mobs boss", "a pet from beasts of legend" is no answer when
 * the mod has no pet). Java held to its Python twin on the shared cases, src/test/resources/apprentice/mod-facts-asks.json
 * (tools/test-apprentice-modfacts.py), plus the egg a found creature's tile shows.
 */
class ApprenticeModFactsTest {

    private static Apprentice apprentice;
    private static JsonObject cases;

    @BeforeAll
    static void install() throws Exception {
        try (var in = ApprenticeModFactsTest.class.getResourceAsStream("/apprentice/mod-facts-asks.json")) {
            cases = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        Found.use(null);
        Found.useFacts(null);
        List<ContentIndex.Entry> entries = new ArrayList<>(Found.index().entries());
        for (JsonElement e : cases.getAsJsonArray("entries")) {
            var a = e.getAsJsonArray();
            entries.add(new ContentIndex.Entry(a.get(0).getAsString(), ContentIndex.Kind.valueOf(a.get(1).getAsString()),
                    a.get(2).getAsString()));
        }
        ContentFacts base = Found.contentFacts();
        Map<String, ContentFacts.Mob> mobs = new HashMap<>(base.mobs());
        for (var e : cases.getAsJsonObject("mobs").entrySet()) {
            var a = e.getValue().getAsJsonArray();
            mobs.put(e.getKey(), new ContentFacts.Mob(a.get(0).isJsonNull() ? null : a.get(0).getAsString(),
                    a.get(1).getAsBoolean(), a.get(2).getAsBoolean(), a.get(3).getAsBoolean()));
        }
        Map<String, String> mods = new HashMap<>(base.mods());
        cases.getAsJsonObject("mods").entrySet().forEach(e -> mods.put(e.getKey(), e.getValue().getAsString()));
        ContentIndex ix = new ContentIndex(entries, Apprentice.english());
        ContentFacts facts = new ContentFacts(mobs, mods);
        Found.use(() -> ix);
        Found.useFacts(() -> facts);
        apprentice = new Apprentice(BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED), Apprentice.english());
    }

    @AfterAll
    static void back() {
        Found.use(null);
        Found.useFacts(null);
    }

    private static List<String> page(String text) {
        List<String> out = new ArrayList<>();
        for (Apprentice.Pick p : apprentice.match(text).offers()) {
            List<String> slots = new ArrayList<>(p.picks().keySet());
            java.util.Collections.sort(slots);
            List<String> parts = new ArrayList<>();
            for (String s : slots) {
                parts.add(s + "=" + String.join(",", p.picks().get(s)));
            }
            out.add(p.kind() + "/" + p.form() + ":" + String.join(";", parts));
        }
        return out;
    }

    @Test
    void javaAnswersEveryCaseAsItsTwin() {
        Map<String, List<String>> want = new LinkedHashMap<>();
        Map<String, List<String>> got = new LinkedHashMap<>();
        for (var e : cases.getAsJsonObject("pages").entrySet()) {
            List<String> w = new ArrayList<>();
            e.getValue().getAsJsonArray().forEach(x -> w.add(x.getAsString()));
            want.put(e.getKey(), w);
            got.put(e.getKey(), page(e.getKey()));
        }
        assertEquals(want, got);
    }

    @Test
    void aFoundCreatureShowsTheEggItsFactsName() {
        assertEquals("zzb:spawn_egg_gargoyle", BuilderFlow.mobIcon("zzb:stone_gargoyle"));
        assertEquals("gtmobsmod:frost_wraith_spawn_egg", BuilderFlow.mobIcon("gtmobsmod:frost_wraith"));
        assertEquals("minecraft:paper", BuilderFlow.mobIcon("gtmobsmod:moss_sheep"));
        assertEquals("minecraft:cow_spawn_egg", BuilderFlow.mobIcon("minecraft:cow"));
    }

    @Test
    void qualityWordsAlone() {
        assertEquals(java.util.EnumSet.of(ContentFacts.Quality.BOSS), ContentFacts.qualities(List.of("boss", "from", "the")));
        assertEquals(null, ContentFacts.qualities(List.of("boss", "dragon")));
        assertEquals(null, ContentFacts.qualities(List.of("from", "the")));
        ContentFacts.Mob friendlyBoss = new ContentFacts.Mob(null, true, false, false);
        assertEquals(true, ContentFacts.Quality.BOSS.of(friendlyBoss) && ContentFacts.Quality.FRIENDLY.of(friendlyBoss));
    }

    private static List<String> findCreatures(String typed) {
        return BuilderFind.searchCreatures(typed, r -> true).stream().map(BuilderFind.Result::id).toList();
    }

    @Test
    void findReadsTheModsNameAndItsCreaturesQualities() {
        assertEquals("zzb gargoyle", BuilderFind.modNamed("Beasts of Legend gargoyle"));
        assertEquals(List.of("zzb:stone_gargoyle"), findCreatures("beasts of legend gargoyle"));
        assertEquals(List.of("gtmobsmod:ferrous_sentinel"), findCreatures("gt mobs mod boss"));
        assertEquals(List.of("gtmobsmod:glimmer_fox"), findCreatures("gt mobs mod pet"));
        assertEquals(List.of("zzb:stone_gargoyle"), findCreatures("beasts of legend boss"));
        assertEquals(List.of(), findCreatures("beasts of legend pet"));   // a quality none of its creatures has: nothing
        assertEquals(List.of("gtmobsmod:frost_wraith"), findCreatures("frost wraith"));   // no quality: as before
    }
}
