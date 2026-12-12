package com.moddingfromamod.content;

import com.google.gson.Gson;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * <b>The committed snapshot of what is installed is what the game really registers</b>. Gate A and
 * {@code tools/content_search.py} search {@code corpus/apprentice/content-index.json} because a unit test has no
 * registry; this holds that file equal to {@link ContentIndexes#entries()} in a real server, so the tests can never
 * search a different game from the one children play. It writes the live entries to {@code build/content-index.json};
 * after a version bump or a new item, {@code python3 tools/content_search.py accept} copies them over, or
 * {@code ./gradlew refreshContentIndex} runs this test alone in its write mode ({@code moddingfromamod.contentIndexWrite}),
 * which writes the snapshot itself. That task is declared in {@code .port/GENERATED.json}, so the port tooling remakes the
 * snapshot at every Minecraft version.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class ContentIndexGameTest {

    private ContentIndexGameTest() {
    }

    @GameTest(template = "empty_test")
    public static void theSnapshotIsWhatTheGameRegisters(GameTestHelper helper) {
        try {
            String live = text(ContentIndexes.entries(), ContentIndexes.facts());
            Path repo = repo();
            Files.createDirectories(repo.resolve("build"));
            Files.writeString(repo.resolve("build/content-index.json"), live, StandardCharsets.UTF_8);
            Path snap = repo.resolve("corpus/apprentice/content-index.json");
            if (Boolean.getBoolean(ModdingFromAModMod.MODID + ".contentIndexWrite")) {    // ./gradlew refreshContentIndex
                Files.writeString(snap, live, StandardCharsets.UTF_8);
                helper.succeed();
                return;
            }
            String kept = Files.exists(snap) ? Files.readString(snap, StandardCharsets.UTF_8) : "";
            helper.assertTrue(live.equals(kept), Component.literal("corpus/apprentice/content-index.json is not what this "
                    + "game registers (a new item, a renamed block, a version bump). Run: python3 tools/content_search.py accept"));
            helper.assertTrue(ContentIndexes.live().search("honey block", java.util.Set.of(), 3).stream()
                    .anyMatch(h -> h.entry().id().equals("minecraft:honey_block")), Component.literal("the live index finds the honey block"));
            helper.succeed();
        } catch (java.io.IOException e) {
            helper.fail(Component.literal("could not read or write the snapshot: " + e));
        }
    }

    /**
     * #399, #400: the creature facts read from the registries, where they run (the same code a mod's creature takes; this
     * server has no mod with creatures, so the modded cases are ApprenticeModFactsTest's): a boss by its health or tag, its
     * egg, hostile by category, tameable by what a made one is; and a found creature's tile shows the egg its facts name.
     */
    @GameTest(template = "empty_test")
    public static void theCreatureFactsAreTheGamesOwn(GameTestHelper helper) {
        com.moddingfromamod.content.ContentFacts f = ContentIndexes.facts();
        helper.assertTrue(f != null, Component.literal("no creature facts with a server running"));
        var warden = f.mob("minecraft:warden");
        helper.assertTrue(warden != null && warden.boss() && warden.hostile() && !warden.tame()
                && "minecraft:warden_spawn_egg".equals(warden.egg()), Component.literal("the warden's facts: " + warden));
        var dragon = f.mob("minecraft:ender_dragon");
        helper.assertTrue(dragon != null && dragon.boss(), Component.literal("the ender dragon is a boss: " + dragon));
        for (String pet : java.util.List.of("minecraft:wolf", "minecraft:cat", "minecraft:horse", "minecraft:parrot")) {
            helper.assertTrue(f.mob(pet) != null && f.mob(pet).tame() && !f.mob(pet).hostile(),
                    Component.literal(pet + " is a pet and not hostile: " + f.mob(pet)));
        }
        var cow = f.mob("minecraft:cow");
        helper.assertTrue(cow != null && !cow.boss() && !cow.hostile() && !cow.tame(), Component.literal("a cow: " + cow));
        var golem = f.mob("minecraft:iron_golem");
        helper.assertTrue(golem != null && !golem.boss(), Component.literal("an iron golem is no boss: " + golem));
        helper.assertTrue("Minecraft".equals(f.modName("minecraft")), Component.literal("the mod name: " + f.mods()));
        helper.assertTrue("minecraft:warden_spawn_egg".equals(com.moddingfromamod.wishbuilder.BuilderFlow.mobIconOf("minecraft:warden")),
                Component.literal("a found warden's tile icon"));
        helper.succeed();
    }

    /**
     * #425: the creature facts are built on the server thread, never by a thread off it. Building makes one of every
     * creature, and from 1.21.10 a zombie villager reads its biome as it is made, which waits for a chunk only the
     * server thread loads; the Apprentice's warm-up building them under a lock the server thread also took hung the
     * server. Here a thread off the server asks first, and must get the facts the server thread built, not build them.
     */
    @GameTest(template = "empty_test", timeoutTicks = 1200)
    public static void theCreatureFactsAreBuiltOnTheServerThread(GameTestHelper helper) {
        Thread server = Thread.currentThread();
        ContentIndexes.forgetFactsForTest();
        java.util.concurrent.atomic.AtomicReference<ContentFacts> got = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        Thread off = new Thread(() -> {
            try {
                got.set(ContentIndexes.facts());
            } finally {
                done.set(true);
            }
        }, "moddy-test-off-thread-facts");
        off.setDaemon(true);
        off.start();
        helper.succeedWhen(() -> {
            helper.assertTrue(done.get(), Component.literal("the off-thread caller is still waiting for the facts"));
            helper.assertTrue(got.get() != null && got.get().mob("minecraft:zombie_villager") != null,
                    Component.literal("the off-thread caller got no facts: " + got.get()));
            helper.assertTrue(ContentIndexes.builtOn == server, Component.literal("the facts were built on "
                    + ContentIndexes.builtOn + ", not on the server thread"));
            helper.assertTrue(ContentIndexes.facts() == got.get(),
                    Component.literal("the server thread and the off-thread caller read different facts"));
        });
    }

    /** One entry a line, [id, kind, name], so a change reads as a diff. */
    static String text(List<ContentIndex.Entry> entries, com.moddingfromamod.content.ContentFacts facts) {
        StringBuilder sb = new StringBuilder("{\"_comment\": \"Every item, block and entity this game registers, with its English "
                + "name. GENERATED by ContentIndexGameTest; refresh with: python3 tools/content_search.py accept\",\n\"entries\": [\n");
        Gson g = new Gson();
        for (int i = 0; i < entries.size(); i++) {
            ContentIndex.Entry e = entries.get(i);
            sb.append(g.toJson(List.of(e.id(), e.kind().name(), e.name()))).append(i + 1 < entries.size() ? ",\n" : "\n");
        }
        sb.append("],\n\"mobs\": {\n");
        // #399, #400: each creature's [egg, boss, hostile, tame], one a line, sorted by id
        List<String> ids = new java.util.ArrayList<>(facts.mobs().keySet());
        java.util.Collections.sort(ids);
        for (int i = 0; i < ids.size(); i++) {
            var m = facts.mobs().get(ids.get(i));
            List<Object> row = new java.util.ArrayList<>();
            row.add(m.egg());
            row.add(m.boss());
            row.add(m.hostile());
            row.add(m.tame());
            sb.append(g.toJson(ids.get(i))).append(": ").append(new com.google.gson.GsonBuilder().serializeNulls().create().toJson(row))
                    .append(i + 1 < ids.size() ? ",\n" : "\n");
        }
        sb.append("},\n\"mods\": ").append(g.toJson(new java.util.TreeMap<>(facts.mods()))).append("\n");
        return sb.append("}\n").toString();
    }

    /** The checkout: the first directory up from the run directory that holds corpus/apprentice. */
    static Path repo() {
        Path p = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (p != null && !Files.isDirectory(p.resolve("corpus/apprentice"))) {
            p = p.getParent();
        }
        return p == null ? Path.of(".") : p;
    }
}
