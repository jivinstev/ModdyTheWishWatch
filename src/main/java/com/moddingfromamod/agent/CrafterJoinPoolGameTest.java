package com.moddingfromamod.agent;

import com.moddingfromamod.seam.PlayerSeams;
import com.moddingfromamod.testing.GateShards;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>Only a Magician's join starts the wish pool</b> ({@code IdlePolicy.wakesThePool}).
 *
 * <p>A Wish Crafter's wishes go to the Apprentice and the Builder and never reach a worker, but his join
 * used to start the pool all the same. A parked worker takes a model turn each time its {@code await_wish}
 * wait ends empty, so on a world with an open Crafters door every Crafter visit kept a worker polling the
 * model for the whole idle grace: on 2026-12-15 that was most of a week's subscription window, with no
 * wish granted.
 *
 * <p>This drives the REAL join ({@link MockPlayerNetwork#inLevel} → vanilla's {@code placeNewPlayer} →
 * {@code PlayerLoggedInEvent} → {@code WishAgent.onPlayerJoin}) with the pool's start replaced by a counter
 * (a gate never launches a worker). The Crafter is marked before he joins ({@link PlayerSeams#crafter}, the
 * mark {@code CrafterService.role} reads first), so the shared server's own door is untouched.
 *
 * <p>🔴 <b>Verified to fail</b> with the guard removed from {@code onPlayerJoin}: the Crafter's join then
 * counts a start.
 *
 * <p>Its own batch: the seams are statics, and a neighbour's join or wish would otherwise wake this fake.
 */
@GameTestHolder(GateShards.DEFAULT)
public class CrafterJoinPoolGameTest {

    @GameTest(template = "empty_test", batch = "crafterJoinPool", timeoutTicks = 2400)
    public static void aCrafterJoinNeverStartsThePoolAMagicianJoinDoes(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        var realWanted = AgentSession.wakeWanted;
        var realStart = AgentSession.wakeStart;
        AtomicInteger starts = new AtomicInteger();
        AgentSession.wakeWanted = () -> starts.get() == 0;     // the pool is down until the fake "starts" it
        AgentSession.wakeStart = starts::incrementAndGet;
        UUID crafterId = UUID.randomUUID();
        PlayerSeams.crafter(crafterId);
        MockPlayerNetwork.afterTest(helper, () -> {      // put back whether it passes or fails
            AgentSession.wakeWanted = realWanted;
            AgentSession.wakeStart = realStart;
            PlayerSeams.clear(crafterId);
        });

        // a wake still running from a neighbour (its fake can sleep) would swallow ours: start clear of it
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertFalse(AgentSession.waking(), Component.literal("a wake still running")))
                .thenExecute(() -> {
                    ServerPlayer crafter = MockPlayerNetwork.inLevel(helper, "crafterjoin", crafterId);
                    MockPlayerNetwork.afterTest(helper, () -> MockPlayerNetwork.remove(crafter));
                })
                // the wake runs on its own thread: give a wrong one time to land before judging
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(starts.get() == 0, Component.literal(
                            "a Wish Crafter's join started the wish pool (" + starts.get() + " start(s)): his wishes "
                            + "never reach a worker, and a parked worker polls the model until the idle reap"));
                    ServerPlayer magician = MockPlayerNetwork.inLevel(helper, "magicianjoin", UUID.randomUUID());
                    MockPlayerNetwork.afterTest(helper, () -> MockPlayerNetwork.remove(magician));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(starts.get() == 1, Component.literal("a Magician's join did not start the pool ("
                            + starts.get() + " starts)"));
                    helper.assertFalse(AgentSession.waking(), Component.literal("still starting"));
                })
                .thenSucceed();
    }
}
