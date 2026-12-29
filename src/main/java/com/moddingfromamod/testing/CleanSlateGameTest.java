package com.moddingfromamod.testing;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.datapack.DatapackStore;
import com.moddingfromamod.event.EventDirector;
import com.moddingfromamod.event.EventGuard;
import com.moddingfromamod.event.EventScale;
import com.moddingfromamod.item.WishItemCatalogue;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.species.SpeciesRegistry;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.vanilla.SpeciesOnRigGameTest;
import com.moddingfromamod.wish.reveal.Reveals;
import com.moddingfromamod.wish.reveal.ShockRing;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;

/** <b>What a finished batch leaves is gone before the next one starts</b> ({@link CleanSlate}): one leftover of each kind. */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class CleanSlateGameTest {

    // its own batch: a sweep is only right while no other test is running
    @GameTest(template = "empty_test", batch = "clean_slate", timeoutTicks = 400)
    public static void aFinishedBatchLeavesNothingToTheNext(GameTestHelper helper) {
        if (!CleanSlate.on()) {
            helper.succeed();
            return;
        }
        var server = helper.getLevel().getServer();
        UUID wish = UUID.randomUUID();
        Marshal.global().submit(wish, UUID.randomUUID(), "a wish nobody finished");
        String species = TestIds.id("gt_left_creature_");
        SpeciesRegistry.put(server, SpeciesOnRigGameTest.plantedSpecies(species, "{\"powers\":[]}"));
        // If the sweep misses it, it still goes when this test does.
        MockPlayerNetwork.afterTest(helper, () -> SpeciesRegistry.restoreForTest(server, species, null));
        String pack = TestIds.id("gt_left_pack_");
        WishItemCatalogue.remember(server, com.moddingfromamod.bag.WishBagGameTest.wished("Left Behind Gem"), "");
        var cow = helper.spawn(EntityType.COW, new BlockPos(1, 2, 1));
        // an event still playing: it would go on raining its creatures into the next batch's plots
        String event = TestIds.id("gt_left_event_");
        EventDirector.start(helper.getLevel(), event, "", EventScale.LITTLE, EventGuard.Policy.INTO_OPEN, false,
                (w, age) -> false);
        MockPlayerNetwork.afterTest(helper, () -> EventDirector.endForTest(server, event));
        // a reveal still playing: a finished wish's creature went on landing with its ring beside the next batch's golem
        var at = helper.absolutePos(new BlockPos(1, 2, 1));
        ShockRing.at(helper.getLevel(), at.getX(), at.getY(), at.getZ(), 6, null, null);
        try {
            Path dir = Files.createDirectories(DatapackStore.featureDir(pack));
            Files.writeString(DatapackStore.sourceFor(pack), "# left behind", StandardCharsets.UTF_8);
            Files.write(dir.resolve(pack + ".zip"), new byte[] {1});
        } catch (java.io.IOException e) {
            helper.fail(Component.literal("could not stage a leftover pack: " + e));
            return;
        }
        helper.assertTrue(DatapackStore.listIds().contains(pack) && SpeciesRegistry.get(species) != null
                && Marshal.global().run(wish).state().isLive() && Reveals.pending() > 0,
                Component.literal("control: the leftovers were not staged"));

        Map<String, List<String>> left = CleanSlate.sweep(server);

        helper.assertFalse(Marshal.global().run(wish).state().isLive(), Component.literal("the wish is still in flight"));
        helper.assertTrue(SpeciesRegistry.get(species) == null, Component.literal("the creature's design is still there"));
        helper.assertFalse(DatapackStore.listIds().contains(pack), Component.literal("the datapack is still there"));
        helper.assertTrue(WishItemCatalogue.all().stream().noneMatch(e -> "Left Behind Gem".equals(e.name())),
                Component.literal("the item is still there"));
        helper.assertTrue(EventDirector.get(server, event) == null, Component.literal("the event is still playing"));
        helper.assertTrue(Reveals.pending() == 0, Component.literal("a reveal is still to play: " + Reveals.pending()));
        helper.assertTrue(cow.isRemoved(), Component.literal("the cow is still there"));
        helper.assertTrue(left.keySet().containsAll(List.of("live wishes", "datapacks", "creature designs", "items",
                "events", "reveals", "mobs")), Component.literal("the sweep does not say what it removed: " + left));
        // and what was there before the first test stays: a second sweep finds nothing to do
        Map<String, List<String>> again = CleanSlate.sweep(server);
        helper.assertTrue(again.isEmpty(), Component.literal("a second sweep still removed something: " + again));
        helper.succeed();
    }
}
