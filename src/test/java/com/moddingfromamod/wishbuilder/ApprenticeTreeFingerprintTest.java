package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.COMMAND;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.CURRENT;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.RECORDED;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.diff;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.fingerprint;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.message;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.render;
import static com.moddingfromamod.wishbuilder.ApprenticeTreeFingerprintDiffTest.tree;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * <b>The Apprentice was last refreshed against THIS Builder tree</b>.
 *
 * <p>The Apprentice's trained layer, its recorded answers, its sensitivity corpus and its floors are all built
 * from the Builder's tree. When the tree changes (a pick added, removed, reworded, a slot's rules changed) they go
 * stale silently: a new pick is trained but never tested on independent wording, and the quality number describes
 * the old tree. This test turns that into a failure that names what changed and the ONE command to run.
 *
 * <p>It costs milliseconds and runs no model. An unchanged tree passes. The refresh itself
 * ({@code ./tools/apprentice-refresh.sh}) is run in the pull request that changed the tree, and it writes the
 * fingerprint LAST, so a refresh that stopped halfway leaves this red. CI then checks the committed numbers with no
 * model ({@code docs/APPRENTICE_REFRESH.md}).
 *
 * <p>The fingerprint covers what a typed wish can depend on: each kind's label and words, each slot's rules
 * (label, most, required, default, steps, clashes) and each entry's label, words, constraints and facts.
 *
 * <p>How a fingerprint is taken and compared is {@code ApprenticeTreeFingerprintDiffTest}.
 */
class ApprenticeTreeFingerprintTest {

    @Test
    @DisplayName("the Builder tree is the one the Apprentice was last refreshed against (else: ./tools/apprentice-refresh.sh)")
    void theTreeIsTheOneTheApprenticeWasRefreshedAgainst() throws IOException {
        JsonObject now = fingerprint(tree());
        Files.createDirectories(CURRENT.getParent());
        Files.writeString(CURRENT, render(now), StandardCharsets.UTF_8);   // what the refresh records, as its last step
        assertTrue(Files.exists(RECORDED), RECORDED + " is missing. Run " + COMMAND);
        JsonObject was = JsonParser.parseString(Files.readString(RECORDED, StandardCharsets.UTF_8)).getAsJsonObject();
        List<String> diff = diff(was, now);
        if (!diff.isEmpty()) {
            fail(message(diff));
        }
        assertEquals(was.get("hash").getAsString(), now.get("hash").getAsString(), "the parts agree and the hash does "
                + "not: " + RECORDED + " was edited by hand. Run " + COMMAND);
    }
}
