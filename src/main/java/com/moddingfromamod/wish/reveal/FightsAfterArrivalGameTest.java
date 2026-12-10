package com.moddingfromamod.wish.reveal;

import java.util.List;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.mob.FightOrders;
import com.moddingfromamod.mob.FightsGameTest;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestCompat;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * <b>Made and told to fight in the same wish: the arrival plays first, then the attack</b> (#445, the owner's locked
 * rule). "A wolf that attacks the pig": the wolf is hidden and inert while its arrival plays ({@link SummonWatch}), and
 * the fights orders that come every two seconds meanwhile are held. Only once it is shown does it go for its foe, with
 * the one angry cue then, never before.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class FightsAfterArrivalGameTest {

    /** How long the arrival is held in this test (ticks): three orders' worth. */
    static final int ARRIVAL = 130;

    private FightsAfterArrivalGameTest() {
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aWolfMadeToFightAttacksOnlyAfterItsArrival(GameTestHelper helper) {
        String tag = TestIds.id("gtfarrive");
        String foeTag = TestIds.id("gtfoe");
        Mob wolf = FightsGameTest.fighter(helper, EntityType.WOLF, tag, m -> { });
        LivingEntity pig = FightsGameTest.foe(helper, foeTag);
        SummonWatch.hide(wolf, helper.getLevel());   // what a wish's summon does while its arrival plays
        List<String> clock = FightsGameTest.clockLines(tag, ",tag=" + foeTag, 8);
        FightsGameTest.run(helper, List.of("scoreboard objectives add mfam_fightt dummy"));
        int firstStamp = pig.getLastHurtByMobTimestamp();
        long[] tick = {0};
        helper.onEachTick(() -> {
            FightsGameTest.run(helper, clock);
            long now = ++tick[0];
            if (now <= ARRIVAL) {
                String early = FightsGameTest.aimedAt(wolf) == pig ? "it went for its foe"
                        : pig.getLastHurtByMob() == wolf && pig.getLastHurtByMobTimestamp() != firstStamp ? "it hit its foe"
                        : FightOrders.cued(wolf.getUUID()) ? "the angry cue played" : null;
                if (early != null) {
                    throw GameTestCompat.assertion("during its arrival (tick " + now + " of " + ARRIVAL + ") " + early);
                }
                if (now == ARRIVAL) {
                    helper.assertTrue(SummonWatch.hidden(wolf), Component.literal("the wolf was not hidden for its arrival"));
                    SummonWatch.show(wolf);   // the arrival ends
                }
            }
        });
        // after the arrival: the ordinary matrix watch (it goes for it, hits it, keeps going)
        FightsGameTest.watch(helper, wolf, pig, ARRIVAL);
    }
}
