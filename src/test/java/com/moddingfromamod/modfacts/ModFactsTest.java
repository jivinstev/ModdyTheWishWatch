package com.moddingfromamod.modfacts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/** The jar reader, the command rule and the id fixer, on a fixture mod written in this test (no real mod named). */
class ModFactsTest {

    static JarView fixture() {
        Map<String, String> f = new TreeMap<>();
        f.put("META-INF/neoforge.mods.toml", "modLoader=\"javafml\"\n[[mods]] #mandatory\nmodId=\"examplemod\"\n"
                + "displayName=\"Example Mod\"\ndescription='''Adds a storm boss.'''\nversion=\"1.0\"\n");
        f.put("assets/examplemod/lang/en_us.json", "{\"entity.examplemod.storm\":\"Storm\",\"item.examplemod.storm_spawn_egg\":"
                + "\"Storm Spawn Egg\",\"item.examplemod.gem\":\"Gem\",\"block.examplemod.altar\":\"Altar\","
                + "\"commands.examplemod.phase.success\":\"Set phase %s\",\"gui.examplemod.config.speed.description\":"
                + "\"Evolution from phases 0 to 7\",\"item.examplemod.gem.tooltip\":\"Glows\","
                + "\"advancements.examplemod.root.title\":\"Begin\",\"advancements.examplemod.root.description\":\"Start\","
                + "\"advancements.examplemod.kill.title\":\"Win\",\"advancements.examplemod.kill.description\":\"Defeat it\"}");
        f.put("data/examplemod/advancement/root.json", "{\"display\":{\"title\":{\"translate\":\"advancements.examplemod.root.title\"},"
                + "\"description\":{\"translate\":\"advancements.examplemod.root.description\"}},\"criteria\":{\"a\":{\"trigger\":\"minecraft:tick\"}}}");
        f.put("data/examplemod/advancement/kill.json", "// a comment line a lenient parser must skip\n{\"parent\":\"examplemod:root\","
                + "\"display\":{\"title\":{\"translate\":\"advancements.examplemod.kill.title\"},"
                + "\"description\":{\"translate\":\"advancements.examplemod.kill.description\"}},"
                + "\"criteria\":{\"a\":{\"trigger\":\"minecraft:impossible\"}}}");
        f.put("data/examplemod/worldgen/structure/burning_arena.json", "{}");
        f.put("data/examplemod/dimension/sky.json", "{}");
        f.put("data/examplemod/loot_table/entities/storm.json", "{\"pools\":[{\"entries\":[{\"type\":\"minecraft:item\","
                + "\"name\":\"examplemod:gem\"}]}]}");
        f.put("data/examplemod/neoforge/biome_modifier/spawns.json", "{\"type\":\"neoforge:add_spawns\",\"biomes\":\"#minecraft:is_forest\","
                + "\"spawners\":{\"type\":\"examplemod:storm\",\"weight\":5}}");
        return new JarView() {
            @Override
            public List<String> paths() {
                return List.copyOf(f.keySet());
            }

            @Override
            public byte[] read(String p) {
                String s = f.get(p);
                return s == null ? null : s.getBytes(StandardCharsets.UTF_8);
            }
        };
    }

    @Test
    void readsWhatAJarSaysAboutItself() {
        JarFacts j = JarFacts.read(fixture(), "examplemod");
        assertEquals("Example Mod", j.displayName());
        assertEquals("Adds a storm boss.", j.description());
        assertEquals("Storm", j.mobs().get("examplemod:storm"));
        assertEquals("Gem", j.items().get("examplemod:gem"));
        assertEquals("Set phase %s", j.commandText().get("commands.examplemod.phase.success"));
        assertEquals("Evolution from phases 0 to 7", j.settingsText().get("gui.examplemod.config.speed.description"));
        assertEquals(List.of(List.of("examplemod:root", "examplemod:kill")), j.chains());
        assertTrue(j.advancements().get("examplemod:kill").codeGranted());
        assertEquals("Win", j.advancements().get("examplemod:kill").title());
        assertEquals(List.of("examplemod:burning_arena"), j.structures());
        assertEquals(List.of("examplemod:sky"), j.dimensions());
        assertEquals(List.of("examplemod:gem"), j.drops().get("examplemod:storm"));
        assertEquals("examplemod:storm", j.spawns().get(0).mob());
    }

    @Test
    void rendersMobsStrongestFirstWithBossesAndCommandTiers() {
        JarFacts j = JarFacts.read(fixture(), "examplemod");
        var f = new ModFacts(j, List.of(new ModFacts.Mob("examplemod:storm", "monster", 400, 3.5, "examplemod:storm_spawn_egg", true)),
                List.of(new ModFacts.Command("/examplemod phase set <storm:entity> <phase:double(0.0)>", 2,
                        ModCommandTiers.tier("/examplemod phase set <storm:entity> <phase:double(0.0)>", 2))));
        String r = f.render(20_000);
        assertTrue(r.contains("examplemod:storm \"Storm\" monster hp=400 atk=3.50 BOSS egg"), r);
        assertTrue(r.contains("[allow] /examplemod phase set"), r);
        assertTrue(r.contains("phases 0 to 7"), r);
        assertTrue(r.contains("examplemod:kill *: Win: Defeat it"), r);
        assertTrue(f.oneLine().startsWith("examplemod (Example Mod): Adds a storm boss. — 1 mobs (1 bosses)"), f.oneLine());
    }

    @Test
    void commandTiersDenyServerAndDevToolingOnly() {
        assertEquals(ModCommandTiers.Tier.ALLOW, ModCommandTiers.tier("/examplemod phase evolve <s:entity> force", 2));
        assertEquals(ModCommandTiers.Tier.ALLOW, ModCommandTiers.tier("/examplemod ultimateTarget chase stop <s:entity>", 2));
        assertEquals(ModCommandTiers.Tier.DENY, ModCommandTiers.tier("/examplemod chunkLoader refresh", 2));
        assertEquals(ModCommandTiers.Tier.DENY, ModCommandTiers.tier("/examplemod config server set <v:integer()>", 2));
        assertEquals(ModCommandTiers.Tier.DENY, ModCommandTiers.tier("/examplemod shaderGenerator", 2));
        assertEquals(ModCommandTiers.Tier.DENY, ModCommandTiers.tier("/examplemod give <who:entity>", 3));
        // an ARGUMENT's name never decides: only the literal words do
        assertEquals(ModCommandTiers.Tier.ALLOW, ModCommandTiers.tier("/examplemod boom <config:string()>", 2));
    }

    @Test
    void respellsOneClearMatchAndLeavesTiesToTheAgent() {
        Set<String> known = Set.of("examplemod:burning_arena", "examplemod:ignis", "examplemod:ender_golem",
                "examplemod:ender_guardian");
        Map<String, List<String>> ns = Map.of("examplemod", List.copyOf(known));
        var r = IdRespell.fix("locate structure examplemod:burningarena", known, ns);
        assertEquals("locate structure examplemod:burning_arena", r.command());
        assertEquals(List.of("examplemod:burningarena → examplemod:burning_arena"), r.changed());
        assertTrue(IdRespell.fix("summon examplemod:ignis ~ ~ ~", known, ns).clean());
        assertTrue(IdRespell.fix("summon examplemod:dragon ~ ~ ~", known, ns).changed().isEmpty());
        // a function id or a namespace the game does not know is never touched
        assertTrue(IdRespell.fix("function examplemod:burningarena", known, ns).clean());
        assertTrue(IdRespell.fix("summon othermod:thing", known, ns).clean());
        // a capital in an id (a name filled back into one) is lowered; an NBT key that only looks like one is left alone
        assertEquals("locate structure examplemod:burning_arena",
                IdRespell.fix("locate structure examplemod:Burning_arena", known, ns).command());
        assertTrue(IdRespell.fix("summon examplemod:ignis ~ ~ ~ {CustomName:Hello}", known, ns).clean());
        var tie = IdRespell.fix("summon examplemod:ender_guardiax", Set.of("examplemod:ender_guardian",
                "examplemod:ender_guardiay"), Map.of("examplemod", List.of("examplemod:ender_guardian", "examplemod:ender_guardiay")));
        assertEquals(2, tie.ambiguous().get("examplemod:ender_guardiax").size());
        assertNull(ModCommandTiers.why("/examplemod revive <s:entity>", 0));
    }

    @Test
    void namesAModThingTheWishMeansWithoutNamingTheMod() {
        JarFacts j = JarFacts.read(fixture(), "examplemod");
        var f = new ModFacts(j, List.of(new ModFacts.Mob("examplemod:storm", "monster", 400, 3.5, "examplemod:storm_spawn_egg", true)),
                List.of());
        Map<String, ModFacts> all = Map.of("examplemod", f);
        assertEquals(List.of("examplemod:burning_arena"),
                ModMentions.find("take me to the burning arenas", all, Set.of()).stream().map(ModMentions.Mention::id).toList());
        assertEquals("examplemod:storm", ModMentions.find("make a big storm chase me", all, Set.of()).get(0).id());
        assertTrue(ModMentions.find("make a big storm chase me", all, Set.of()).get(0).boss());
        // one typo in a long word still counts
        assertEquals("examplemod:burning_arena", ModMentions.find("go to the burnign arena", all, Set.of()).get(0).id());
        // every word of the name must be there, and a short name alone never matches
        assertTrue(ModMentions.find("take me to the arena", all, Set.of()).isEmpty());
        assertTrue(ModMentions.find("give me a gem", all, Set.of()).isEmpty(), "a three-letter name is too common to match");
        assertTrue(ModMentions.brief("build me a castle", all, Set.of()).isEmpty());
        // a name vanilla also has is not a mention of the mod's thing
        assertTrue(ModMentions.find("make a big storm chase me", all, Set.of("minecraft:storm")).isEmpty());
        String b = ModMentions.brief("take me to the burning arena", all, Set.of());
        assertTrue(b.contains("locate structure examplemod:burning_arena"), b);
    }

    @Test
    void aCharacterNamedLikeAModCreatureIsTheModsOwn() {
        JarFacts j = JarFacts.read(fixture(), "examplemod");
        var f = new ModFacts(j, List.of(new ModFacts.Mob("examplemod:storm", "monster", 400, 3.5, "examplemod:storm_spawn_egg", true)),
                List.of());
        Map<String, ModFacts> all = Map.of("examplemod", f);
        // the wish brief's character lookup asks this before looking a character up (WishBriefs MOD_MOB)
        assertTrue(ModMentions.namesAMob("Storm", all, Set.of()));
        assertFalse(ModMentions.namesAMob("Burning Arena", all, Set.of()), "a structure is not a creature");
        assertFalse(ModMentions.namesAMob("Puffo", all, Set.of()));
        assertFalse(ModMentions.namesAMob("Storm", all, Set.of("minecraft:storm")));
    }

    @Test
    void saysWhereEachStructureGenerates() {
        JarFacts j = JarFacts.read(fixture(), "examplemod");
        var mobs = List.of(new ModFacts.Mob("examplemod:storm", "monster", 400, 3.5, null, true));
        // the End only: the mention sends the search there and the tp through execute in
        var end = new ModFacts(j, mobs, List.of(), Map.of("examplemod:burning_arena", List.of("minecraft:the_end")));
        assertEquals("generates in the End", end.whereWords("examplemod:burning_arena"));
        assertTrue(end.render(100_000).contains("  examplemod:burning_arena — generates in the End"), end.render(100_000));
        String b = ModMentions.brief("take me to the burning arena", Map.of("examplemod", end), Set.of());
        assertTrue(b.contains("generates only in the End: send locate structure examplemod:burning_arena bare, never inside "
                + "execute (it searches the End by itself), then execute in minecraft:the_end run tp him there"), b);
        // the Overworld among others: the plain line, his own dimension is searched
        var both = new ModFacts(j, mobs, List.of(), Map.of("examplemod:burning_arena",
                List.of("minecraft:overworld", "minecraft:the_nether")));
        assertEquals("generates in the Overworld, the Nether", both.whereWords("examplemod:burning_arena"));
        assertTrue(ModMentions.brief("take me to the burning arena", Map.of("examplemod", both), Set.of())
                .contains("locate structure examplemod:burning_arena, then take him there"));
        // no dimension places it: place structure makes one
        var none = new ModFacts(j, mobs, List.of(), Map.of("examplemod:burning_arena", List.of()));
        assertTrue(none.whereWords("examplemod:burning_arena").startsWith("is not placed by world generation"));
        assertTrue(ModMentions.brief("take me to the burning arena", Map.of("examplemod", none), Set.of())
                .contains("place structure examplemod:burning_arena"));
        // not asked (no live game): no claim either way, and the old one-line form
        var unknown = new ModFacts(j, mobs, List.of());
        assertNull(unknown.whereWords("examplemod:burning_arena"));
        assertTrue(unknown.render(100_000).contains("STRUCTURES: examplemod:burning_arena"));
        assertEquals("the Overworld", ModFacts.dimensionName("minecraft:overworld"));
        assertEquals("examplemod:sky", ModFacts.dimensionName("examplemod:sky"));
    }
}
