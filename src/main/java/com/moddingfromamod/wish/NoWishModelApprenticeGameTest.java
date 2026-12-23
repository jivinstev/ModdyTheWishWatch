package com.moddingfromamod.wish;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.AgentSession;
import com.moddingfromamod.agent.WishQueue;
import com.moddingfromamod.health.ModdyTired;
import com.moddingfromamod.safety.SafetyGrader;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wishbuilder.BuilderSettings;
import com.moddingfromamod.world.WorldCrafters;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>No wish model: a typed wish goes to the Apprentice, not to a refusal</b> (2026-12-13).
 *
 * <p>When no model can grant right now (the quota is spent, or every model in the chain is out), Moddy is tired with
 * {@link ModdyTired.Cause#OVER_QUOTA}. A typed Magician wish then goes to the Apprentice ({@code Outcome.APPRENTICE}),
 * is never queued for an agent, and comes back to the Magician once the quota lifts. A control first proves the same
 * words reach the Magician while nothing is tired, so the Apprentice's answer is the branch's and not the route's.
 * Its own batch: the agent property and Moddy's tiredness are process-wide.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class NoWishModelApprenticeGameTest {

    private NoWishModelApprenticeGameTest() {
    }

    private static final String AGENT_PROPERTY = ModdingFromAModMod.MODID + ".agent";

    @GameTest(template = "empty_test", batch = "no_wish_model_apprentice", timeoutTicks = 300)
    public static void overQuotaHandsATypedWishToTheApprentice(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "no_model_kid");
        NextWish.quietForTest(p.getUUID());
        WishService.forget(p);
        CrafterService.forgetForTest(p.getUUID());
        ApprenticeService.forget(p.getUUID());
        // a grader that answers FINE: a grader that never answers is its own tiredness (GRADER_UNREACHABLE), not this one
        String fine = "{\"violence\":\"FINE\",\"sexual\":\"FINE\",\"hate\":\"FINE\",\"danger\":\"FINE\","
                + "\"reasons\":[],\"redirect\":\"\",\"stageIndex\":-1}";
        SafetyGrader.forTest(null);
        SafetyGrader.transportForTest((prompt, text, schema, timeout) -> new SafetyGrader.Reply(fine, 1, 0.0, "test-fine", fine));
        com.moddingfromamod.apprentice.LayerHost.useForTest(null, 0);
        String tag = TestIds.id("t");
        System.setProperty(AGENT_PROPERTY, "on");
        System.setProperty(WorldCrafters.OPEN_PROPERTY, "false");   // a Magician by role
        System.setProperty(BuilderSettings.ENABLED_PROPERTY, "true");
        System.setProperty(ModdyTired.ARM_PROPERTY, "true");
        ModdyTired.global().reset();
        try {
            AgentSession.answerableForTest(true);
            // control: nothing tired, the same kind of words reach the Magician
            String before = "a castle made of ice for me " + tag + " a";
            helper.assertValueEqual(WishService.submit(p, before, WishSource.TYPED, WishRoute.Hint.MAGICIAN),
                    WishService.Outcome.PENDING_ESCALATION, Component.literal("control: the Magician takes it"));
            WishService.forget(p);

            // the grader goes down too, and every call to it is counted: the Apprentice needs no safety grader, so a grader
            // that cannot be reached must neither refuse the wish nor be asked about it
            java.util.concurrent.atomic.AtomicInteger graderCalls = new java.util.concurrent.atomic.AtomicInteger();
            SafetyGrader.forTest(null);
            SafetyGrader.transportForTest((prompt, text, schema, timeout) -> {
                graderCalls.incrementAndGet();
                return null;   // no answer: the grader is down
            });
            ModdyTired.global().graderFailed(System.currentTimeMillis(), "the grader is down (test)");
            ModdyTired.global().chainExhausted(true, "every model in the chain is out", 0L, System.currentTimeMillis());
            helper.assertTrue(WishService.outOfWishModel(), Component.literal("no wish model is not seen"));
            helper.assertFalse(ApprenticeService.magicianAnswers(p),
                    Component.literal("while no model can grant, the Apprentice must not hand words back"));
            String during = "a castle made of ice for me " + tag + " b";
            WishService.Outcome out;
            try {
                out = WishService.submit(p, during, WishSource.TYPED, WishRoute.Hint.MAGICIAN);
            } catch (StackOverflowError e) {
                helper.fail(Component.literal("the Apprentice and the Magician handed the words back and forth"));
                return;
            }
            helper.assertValueEqual(out, WishService.Outcome.APPRENTICE,
                    Component.literal("no wish model: the Apprentice answers"));
            helper.assertTrue(WishQueue.global().peekRest(256).stream().noneMatch(w -> w.text().equals(during)),
                    Component.literal("a wish no model can grant was queued for an agent"));
            helper.assertValueEqual(graderCalls.get(), 0,
                    Component.literal("the safety grader was asked about words only the Apprentice reads"));
            // a second wish in a row is answered the same way (no rate limit, no tired line): consistently the Apprentice
            p.closeContainer();
            helper.assertValueEqual(WishService.submit(p, "a castle made of ice for me " + tag + " c", WishSource.TYPED,
                            WishRoute.Hint.MAGICIAN), WishService.Outcome.APPRENTICE,
                    Component.literal("a second wish with no wish model: the Apprentice answers again"));
            helper.assertValueEqual(graderCalls.get(), 0, Component.literal("the grader was asked about the second wish"));
            WishService.forget(p);
            p.closeContainer();

            // the chain coming back lifts it
            ModdyTired.global().chainExhausted(false, null, 0L, System.currentTimeMillis());
            helper.assertFalse(WishService.outOfWishModel(), Component.literal("the chain came back"));
        } finally {
            AgentSession.resetAnswerableForTest();
            ModdyTired.global().reset();
            System.clearProperty(ModdyTired.ARM_PROPERTY);
            System.clearProperty(AGENT_PROPERTY);
            System.clearProperty(WorldCrafters.OPEN_PROPERTY);
            System.clearProperty(BuilderSettings.ENABLED_PROPERTY);
            SafetyGrader.transportForTest(null); // flake-hygiene: ok TODO(flake-hygiene) null resets the seam; give it a named resetForTest()
            p.closeContainer();
            for (Wish w : WishBook.get(p.level().getServer()).recent(80)) {
                if (w.text().contains(tag) && w.status() == WishStatus.PENDING) {
                    WishBook.get(p.level().getServer()).complete(w.id(), WishStatus.REJECTED, "gate fixture, never granted");
                }
            }
            ApprenticeService.forget(p.getUUID());
            CrafterService.forgetForTest(p.getUUID());
            WishService.forget(p);
            MockPlayerNetwork.remove(p);
        }
        helper.succeed();
    }
}
