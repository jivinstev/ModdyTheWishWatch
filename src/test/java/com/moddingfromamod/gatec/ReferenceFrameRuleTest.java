package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.moddingfromamod.testing.SourceRoots;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * <b>A rig film's reference frame waits for the world to finish drawing, never for a tick count</b> (docs/TESTING.md,
 * rule 16). Read as source text because the films are client-only classes.
 *
 * <p>Why a check: vanillastage took its empty stage after a fixed 80 ticks and its destination 20 ticks after the rig
 * reached the client. The bottom edge of its frame is far superflat ground, and on 1.21.11 and 26.1.2 those chunks
 * were still arriving then, so every later frame differed from the destination by the ground that arrived (3286 to
 * 4989 px) and A8 read MISSED on CI. The other films had moved to {@link ClientHarness#settledStage} for the same
 * reason (#171); this one never had, and nothing said so.
 */
class ReferenceFrameRuleTest {

    private static final Path FILMS = Path.of("src/main/java/com/moddingfromamod/gatec");

    /** {@code grab(mc, "empty")}, {@code grab(mc, "0-empty")}: a frame taken as a film's empty-stage reference. */
    private static final Pattern EMPTY_GRAB = Pattern.compile("grab\\(\\s*mc\\s*,\\s*\"[0-9a-z]*-?empty\"\\s*\\)");

    private static final Pattern SETTLED = Pattern.compile("ClientHarness\\.settled(Stage|Frame)\\(");

    @Test
    @DisplayName("every empty-stage reference a film grabs is taken through ClientHarness.settledStage/settledFrame")
    void everyEmptyReferenceIsSettled() throws Exception {
        List<String> bare = new ArrayList<>();
        int found = 0;
        try (Stream<Path> files = SourceRoots.list(FILMS)) {
            for (Path f : files.filter(p -> p.getFileName().toString().endsWith("ClientTest.java")).sorted().toList()) {
                List<String> lines = Files.readAllLines(f);
                for (int i = 0; i < lines.size(); i++) {
                    if (EMPTY_GRAB.matcher(lines.get(i)).find()) {
                        found++;
                        if (!SETTLED.matcher(lines.get(i)).find()) {
                            bare.add(f.getFileName() + ":" + (i + 1) + ": " + lines.get(i).trim());
                        }
                    }
                }
            }
        }
        assertTrue(found >= 4, "found only " + found + " empty-stage grabs: has the films' grab idiom changed?");
        assertTrue(bare.isEmpty(), "an empty-stage reference taken on a tick count, not once the world has finished "
                + "drawing (wrap it: ClientHarness.settledStage(mc, SIG, ticks, () -> grab(mc, \"empty\"))):\n  "
                + String.join("\n  ", bare));
    }

    @Test
    @DisplayName("vanillastage's destination, the reference of G3's floor and all of A8, is taken settled too")
    void theStageFilmsDestinationIsSettled() throws Exception {
        String src = Files.readString(SourceRoots.file(FILMS.resolve("VanillaStageClientTest.java")));
        Matcher dest = Pattern.compile("ClientHarness\\.settledFrame\\([^;]*grab\\(\\s*mc\\s*,\\s*\"destination\"\\s*\\)",
                Pattern.DOTALL).matcher(src);
        assertTrue(dest.find(), "VanillaStageClientTest must take its \"destination\" frame through "
                + "ClientHarness.settledFrame: every A8 number and G3's floor are measured against it");
        assertFalse(Pattern.compile("shot\\s*=\\s*grab\\(\\s*mc\\s*,\\s*\"destination\"").matcher(src).find(),
                "VanillaStageClientTest takes its destination with a bare grab again");
    }
}
