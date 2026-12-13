package com.moddingfromamod.world;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.advancements.critereon.ImpossibleTrigger;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/**
 * #402: "What do I do now?" with no world goal list answers from an installed mod's own advancement tree that he has
 * started: its next unearned goal, in the tree's own words. A tree he has not started, vanilla's, and Moddy's own are
 * never the answer. The tree is a stand-in mod's (namespace {@code gtquestmod}), added to the server's tree for the test.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class GoalGuideModTreeGameTest {

    private GoalGuideModTreeGameTest() {
    }

    private static AdvancementHolder node(String path, AdvancementHolder parent, String title) {
        Advancement.Builder b = Advancement.Builder.advancement()
                .display(Items.AMETHYST_SHARD, Component.literal(title), Component.literal(title + ", the mod's own words"),
                        null, AdvancementType.TASK, false, false, false)
                .addCriterion("done", CriteriaTriggers.IMPOSSIBLE.createCriterion(new ImpossibleTrigger.TriggerInstance()));
        if (parent != null) {
            b.parent(parent);
        }
        return b.build(ResourceLocation.fromNamespaceAndPath("gtquestmod", path));
    }

    @GameTest(template = "empty_test", batch = "goalGuideModTree")
    public static void aStartedModTreeAnswersWhatToDoNext(GameTestHelper helper) {
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtquester");
        var tree = helper.getLevel().getServer().getAdvancements().tree();
        AdvancementHolder root = node("root", null, "Quest begins");
        AdvancementHolder first = node("find_crystal", root, "Find the crystal");
        AdvancementHolder second = node("light_beacon", first, "Light the beacon");
        AdvancementHolder other = node("other/root", null, "Another tree");
        tree.addAll(List.of(root, first, second, other));
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () -> tree.remove(Set.of(root.id(), first.id(),
                second.id(), other.id())));
        // not started: nothing to say yet (the "be creative" page), whatever trees are installed
        helper.assertFalse(GoalGuide.next(p, WorldGuide.NONE).tree(),
                Component.literal("an unstarted mod tree answered: " + GoalGuide.next(p, WorldGuide.NONE)));
        p.getAdvancements().award(root, "done");
        GoalGuide.Answer a = GoalGuide.next(p, WorldGuide.NONE);
        helper.assertTrue(a.tree() && a.goal() != null && a.goal().id().equals(first.id().toString())
                        && a.goal().title().equals("Find the crystal"),
                Component.literal("started tree, next step: " + a));
        p.getAdvancements().award(first, "done");
        a = GoalGuide.next(p, WorldGuide.NONE);
        helper.assertTrue(a.goal() != null && a.goal().title().equals("Light the beacon"),
                Component.literal("after the first step: " + a));
        // it only reads: nothing was granted by asking
        helper.assertFalse(p.getAdvancements().getOrStartProgress(second).isDone(),
                Component.literal("asking granted the next step"));
        helper.succeed();
    }
}
