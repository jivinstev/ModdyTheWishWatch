package com.moddingfromamod.agent.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@code plan_wish} carries the calls that used to follow it in a turn of their own: the spot it confirms (as
 * {@code conjure_at} did), how the bar moves (no {@code set_status} for a one-step plan) and its lookups. Measured on
 * Muse Wonder, those turns each re-read the whole context.
 */
class PlanWishFoldTest {

    @Test
    void aThingThatAppearsHasItsSpotLockedAndNeedsNoConjureAt() {
        for (String kind : new String[] {"creature", "building", "picture", "event"}) {
            String note = PlanWishTool.spotNote(true, kind);
            assertTrue(note.contains("LOCKED") && note.contains("no conjure_at"), kind + ": " + note);
            assertTrue(note.contains("`up`") && note.contains("`at`"), "the two reasons to move it: " + note);
        }
    }

    @Test
    void anItemOrNoSpotOrNoKindSaysNothingAboutTheSpot() {
        assertEquals("", PlanWishTool.spotNote(true, "item"));
        assertEquals("", PlanWishTool.spotNote(true, "other"));
        assertEquals("", PlanWishTool.spotNote(false, "creature"));
        assertEquals("", PlanWishTool.spotNote(true, null));
    }

    @Test
    void aPlanIsToldNotToSpendASetStatusAtAnyLength() {
        String one = PlanWishTool.stepsNote(1);
        assertTrue(one.contains("`status`") && one.contains("not with set_status"), one);
        // several steps: the making call that starts step 2 carries `step`, no set_status turn
        String three = PlanWishTool.stepsNote(3);
        assertTrue(three.contains("`step`") && three.contains("step 2") && three.contains("no set_status"), three);
        assertFalse(three.contains("call set_status"), three);
    }

    @Test
    void aPlanWithNothingToPhotographEndsWithFinishWishAlone() {
        for (String kind : new String[] {"other", "power"}) {
            String note = PlanWishTool.finishNote(kind);
            assertTrue(note.contains("no finish_building") && note.contains("finish_wish")
                    && note.contains("`template`"), kind + ": " + note);
        }
        for (String kind : new String[] {"creature", "building", "picture", "event", "item"}) {
            String note = PlanWishTool.finishNote(kind);
            assertTrue(note.contains("finish_building") && note.contains("`template`")
                    && !note.contains("no finish_building"), kind + ": " + note);
        }
        assertTrue(PlanWishTool.finishNote(null).contains("call finish_building"), "no kind: the old ending");
    }

    @Test
    void theMakingToolsTakeStep() {
        for (var tool : new com.moddingfromamod.agent.McpTool[] {new BuildStructureTool(), new SculptCreatureTool(),
                new PaintSurfaceTool(), new MakeItemTool(), new ModifyMobTool()}) {
            var props = tool.inputSchema().getAsJsonObject("properties");
            assertTrue(props.has("step"), tool.name() + ": " + props.keySet());
        }
        var fw = new FinishWishTool().inputSchema().getAsJsonObject("properties");
        assertTrue(fw.has("template"), "finish_wish takes the button: " + fw.keySet());
    }

    @Test
    void theSchemaOffersFindAndStatus() {
        var props = new PlanWishTool().inputSchema().getAsJsonObject("properties");
        assertTrue(props.has("find") && props.has("status"), props.keySet().toString());
    }

    private static int bytes(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }

    @Test
    void aShortReplyIsUntouched() {
        assertEquals("head lessons", PlanWishTool.fit("head ", "lessons"));
        assertEquals("head", PlanWishTool.fit("head", null));
    }

    @Test
    void theLookupsAreNeverCutAndTheReplyFitsWhatMuseCodeShows() {
        // the creature lessons are what made a creature plan 40-43 KB, cut by Muse Code at ~32 KB from the END
        String lessons = com.moddingfromamod.wish.WishLessons.appendTo("creature");
        String head = "Plan set, 1 step(s). LOOKUP: his creatures — dragon_1, wolfy." + "x".repeat(3_000);
        String reply = PlanWishTool.fit(head, lessons.repeat(3));
        assertTrue(bytes(reply) <= PlanWishTool.REPLY_BYTES, bytes(reply) + " bytes");
        assertTrue(reply.startsWith(head), "the head (plan, notes, lookups) is whole");
        assertTrue(reply.endsWith(PlanWishTool.LESSONS_CUT), "the cut is said");
        String kept = reply.substring(head.length(), reply.length() - PlanWishTool.LESSONS_CUT.length());
        assertTrue(lessons.repeat(3).startsWith(kept), "only the END of the lessons is left out");
        assertTrue(kept.isEmpty() || kept.endsWith("\n") || lessons.repeat(3).charAt(kept.length()) == '\n',
                "cut at a line");
    }

    @Test
    void wideCharactersAreCountedAsTheBytesTheyAre() {
        String reply = PlanWishTool.fit("head\n", "✨ a sparkle line — with a dash\n".repeat(4_000));
        assertTrue(bytes(reply) <= PlanWishTool.REPLY_BYTES, bytes(reply) + " bytes");
        assertTrue(reply.endsWith(PlanWishTool.LESSONS_CUT));
    }

    @Test
    void aHeadOverTheLimitIsKeptWholeAndTheLessonsGo() {
        String head = "y".repeat(PlanWishTool.REPLY_BYTES + 10);
        assertEquals(head + PlanWishTool.LESSONS_CUT, PlanWishTool.fit(head, "lessons"));
    }
}
