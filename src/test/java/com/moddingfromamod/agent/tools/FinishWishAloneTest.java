package com.moddingfromamod.agent.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.moddingfromamod.wish.CameraNeed;
import org.junit.jupiter.api.Test;

/**
 * <b>Which wishes end with finish_wish alone.</b> A wish whose plan said there is nothing to photograph (CameraNeed
 * NONE) ends in one call; every other wish that skipped finish_building is still asked for it once, because its
 * verdict must read the photo (FinishWishTool's class note). Behavioural: the decision, not its source text.
 */
class FinishWishAloneTest {

    @Test
    void nothingToPhotographAndGrantedEndsHereWithTheReveal() {
        assertEquals(FinishWishTool.NoFinishBuilding.REVEAL_HERE,
                FinishWishTool.withoutFinishBuilding(false, CameraNeed.Phase.NONE, true));
    }

    @Test
    void nothingToPhotographAndFailedClosesWithoutAnItsHere() {
        assertEquals(FinishWishTool.NoFinishBuilding.CLOSE,
                FinishWishTool.withoutFinishBuilding(false, CameraNeed.Phase.NONE, false));
    }

    @Test
    void somethingToPhotographIsStillAskedForFinishBuilding() {
        for (CameraNeed.Phase p : new CameraNeed.Phase[] {CameraNeed.Phase.NEEDS, CameraNeed.Phase.PENDING, null}) {
            for (boolean granted : new boolean[] {true, false}) {
                assertEquals(FinishWishTool.NoFinishBuilding.ASK,
                        FinishWishTool.withoutFinishBuilding(false, p, granted), p + " granted=" + granted);
            }
        }
    }

    @Test
    void afterFinishBuildingNothingChanges() {
        for (CameraNeed.Phase p : new CameraNeed.Phase[] {CameraNeed.Phase.NONE, CameraNeed.Phase.NEEDS, null}) {
            assertEquals(FinishWishTool.NoFinishBuilding.NOT_NEEDED,
                    FinishWishTool.withoutFinishBuilding(true, p, true), String.valueOf(p));
        }
    }
}
