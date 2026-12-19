package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** No reply over ToolDescriptions.REPLY_CAP_BYTES; the rest comes, whole and in order, with the next call. */
class ReplyCapTest {

    @Test
    void aLongReplyIsCutAtAParagraphAndContinuedOnce() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; sb.length() < 75_000; i++) {
            sb.append("Paragraph ").append(i).append(" — é ").append("x".repeat(300)).append("\n\n");
        }
        String text = sb.toString();
        String[] parts = ReplyCap.split(text, ReplyCap.CAP_BYTES, 400);
        assertTrue(ToolDescriptions.bytes(parts[0]) <= ReplyCap.CAP_BYTES - 400, "the first part is over the cap");
        assertTrue(parts[0].endsWith(")") || parts[0].endsWith("x"), "not cut at a paragraph: " + parts[0].substring(parts[0].length() - 20));
        assertEquals(norm(text), norm(parts[0] + "\n\n" + parts[1]), "the split lost or changed text");

        String cutAt = "\n\n[THIS REPLY CONTINUES";
        ToolResult out = ReplyCap.cap("w", ToolResult.ok(text));
        StringBuilder got = new StringBuilder();
        int guard = 0;
        while (true) {
            assertTrue(ToolDescriptions.bytes(out.text()) <= ReplyCap.CAP_BYTES, "a reply is over the cap");
            int cut = out.text().indexOf(cutAt);
            got.append(cut < 0 ? out.text() : out.text().substring(0, cut)).append("\n\n");
            String rest = ReplyCap.take("w");
            if (rest == null) {
                assertTrue(cut < 0, "a cut was announced and nothing was held");
                break;
            }
            assertTrue(guard++ < 10, "the rest never ends");
            out = ReplyCap.cap("w", ToolResult.ok(rest));
        }
        assertEquals(norm(text), norm(got.toString()), "the continued reply is not the whole text in order");
        assertNull(ReplyCap.take("w"));
    }

    private static String norm(String s) {
        return s.replaceAll("\\n+", "\n").strip();
    }

    @Test
    void aShortReplyIsUntouched() {
        ToolResult r = ToolResult.ok("small");
        assertEquals("small", ReplyCap.cap("w2", r).text());
        assertNull(ReplyCap.take("w2"));
    }

    /** The cut note names a call that hands the rest over without being refused, so the rest is read before a making call is written. */
    @Test
    void theCutNoteSendsTheWorkerToALookOnlyCall() {
        assertTrue(ReplyCap.CUT_NOTE.contains("call set_status now"), "the cut note does not say how to read the rest");
        assertTrue(ReplyCap.readOnly("set_status"), "the call the cut note names would be refused");
    }
}
