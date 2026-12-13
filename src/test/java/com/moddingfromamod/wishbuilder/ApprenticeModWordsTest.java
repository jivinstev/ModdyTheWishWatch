package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import com.moddingfromamod.content.ContentIndex;
import com.moddingfromamod.content.Found;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * #380: resolving a mod's things from typed words, Java held to its Python twin (tools/apprentice_match.py). Each
 * expected page below is what the reference answers over the same index: the committed snapshot plus two invented mods
 * ({@code gtmobsmod}, "GT Mobs Mod", and {@code othermod}). The four signals: the mod's name as a qualifier, a part of
 * one thing's name, a longer misspelt name over a shorter exact one inside it, and a pick of every thing a name names.
 */
class ApprenticeModWordsTest {

    private static Apprentice apprentice;

    @BeforeAll
    static void install() {
        Found.use(null);
        List<ContentIndex.Entry> entries = new ArrayList<>(Found.index().entries());
        String[][] extra = {
                {"gtmobsmod:frost_wraith", "MOB", "Frost Wraith"}, {"gtmobsmod:ferrous_sentinel", "MOB", "Ferrous Sentinel"},
                {"gtmobsmod:sickly_zombie", "MOB", "Sickly Zombie"}, {"gtmobsmod:nyx_bloom", "ITEM", "Nyx Bloom"},
                {"gtmobsmod:nyx_bloom", "MOB", "Nyx Bloom"}, {"gtmobsmod:glow_staff", "ITEM", "Glow Staff"},
                {"othermod:glow_staff", "ITEM", "Glow Staff"}, {"gtmobsmod:umbra", "MOB", "Umbra"},
                {"gtmobsmod:umbra_follower", "MOB", "Umbra"}};
        for (String[] e : extra) {
            entries.add(new ContentIndex.Entry(e[0], ContentIndex.Kind.valueOf(e[1]), e[2]));
        }
        ContentIndex ix = new ContentIndex(entries, Apprentice.english());
        Found.use(() -> ix);
        apprentice = new Apprentice(BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED), Apprentice.english());
    }

    @AfterAll
    static void back() {
        Found.use(null);
    }

    private static List<String> page(String text) {
        List<String> out = new ArrayList<>();
        for (Apprentice.Pick p : apprentice.match(text).offers()) {
            StringBuilder b = new StringBuilder(p.kind() + "/" + p.form() + ":");
            List<String> slots = new ArrayList<>(p.picks().keySet());
            java.util.Collections.sort(slots);
            List<String> parts = new ArrayList<>();
            for (String s : slots) {
                parts.add(s + "=" + String.join(",", p.picks().get(s)));
            }
            out.add(b.append(String.join(";", parts)).toString());
        }
        return out;
    }

    @Test
    void theModsNameNarrowsTheSearchToThatMod() {
        assertEquals(List.of("creature/animal:from=mob:gtmobsmod:frost_wraith"), page("a gt mobs wraith"));
        assertEquals(List.of("creature/animal:from=mob:gtmobsmod:ferrous_sentinel"), page("the gt mobs mod sentinel"));
        assertEquals(List.of("creature/animal:from=mob:gtmobsmod:frost_wraith"), page("a frost wraith that is a gt mobs thing"));
    }

    @Test
    void aPartOfOneThingsNameAndALongerMisspeltName() {
        assertEquals(List.of("creature/animal:from=mob:gtmobsmod:ferrous_sentinel"), page("a sentinel"));
        assertEquals(List.of("creature/animal:from=mob:gtmobsmod:sickly_zombie"), page("a sickley zombie"));
        // a vanilla name is still the vanilla thing, and an English word alone names nothing new
        assertEquals(List.of("creature/animal:from=mob:minecraft:zombie"), page("a zombie"));
        assertEquals(List.of("creature/animal:from=mob:minecraft:creeper", "picture/ready:from=pictures/starter_creeper_face"),
                page("a charged creeper"));
    }

    @Test
    void aNameTwoThingsShareIsAPickOfBoth() {
        assertEquals(List.of("creature/animal:from=mob:gtmobsmod:umbra", "creature/animal:from=mob:gtmobsmod:umbra_follower"),
                page("an umbra"));
        assertEquals(List.of("supplies/ready:from=item:gtmobsmod:glow_staff", "supplies/ready:from=item:othermod:glow_staff",
                "item/made_up:power=itempower:glow;shape=stock:staff"), page("give me a glow staff"));
        assertEquals(List.of("creature/animal:from=mob:gtmobsmod:nyx_bloom", "supplies/ready:from=item:gtmobsmod:nyx_bloom"),
                page("a nyx bloom"));
    }
}
