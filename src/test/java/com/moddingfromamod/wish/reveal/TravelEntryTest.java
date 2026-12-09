package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.moddingfromamod.testing.SourceRoots;
import org.junit.jupiter.api.Test;

/**
 * <b>Every trip Moddy takes a player on goes through the Go somewhere ring</b> ({@link TravelRing#go}). A new
 * {@code Teleports.player} (or {@code changeDimension}) call in shipped code is a trip with no ring and no landing
 * check, unless it is one of the few kept instant on purpose, each with its reason below. GameTests, the GameTest
 * harness and the Gate C client tests are not shipped code and may put a player anywhere.
 */
class TravelEntryTest {

    private static final Path ROOT = Path.of("src/main/java/com/moddingfromamod");

    private static final Pattern MOVE = Pattern.compile("\\bTeleports\\.player\\(|\\.changeDimension\\(");

    /** The files that may move a player at once, and why. */
    private static final Map<String, String> INSTANT = Map.of(
            "compat/Teleports.java", "the teleport itself",
            "wish/reveal/TravelRing.java", "the ring's own landing, and its kill switch",
            "world/WorldModuleHost.java", "a respawn's correction to his home (vanilla's respawn, finished), and "
                    + "Moddy's automatic save from a death loop (RespawnGuard.save -> goHome): neither is a trip he "
                    + "asked for, so no ring; his way back (/moddy back) rides it",
            "vanilla/SafePlacement.java", "a nudge out of a wall or a build that landed on him (safety, a step away)",
            "event/EventAnnounce.java", "turns his camera where he stands (only a teleport carries a rotation)",
            "lite/WatchPinStage.java", "a film stage seats its camera player",
            "lite/StockRideStage.java", "a film stage seats its camera player");

    @Test
    void everyMoveOfAPlayerInShippedCodeGoesThroughTheRing() throws IOException {
        List<String> stray = new ArrayList<>();
        try (Stream<Path> files = SourceRoots.walk(ROOT)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String rel = SourceRoots.relativize(ROOT, f).toString().replace('\\', '/');
                if (notShipped(rel) || INSTANT.containsKey(rel)) {
                    continue;
                }
                String[] lines = Files.readString(f, StandardCharsets.UTF_8).split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    String code = lines[i].replaceAll("//.*$", "");
                    if (code.trim().startsWith("*")) {
                        continue;   // javadoc
                    }
                    Matcher m = MOVE.matcher(code);
                    if (m.find()) {
                        stray.add(rel + ":" + (i + 1) + ": " + lines[i].trim());
                    }
                }
            }
        }
        assertTrue(stray.isEmpty(), "a player is moved without the Go somewhere ring; use TravelRing.go(player, "
                + "TravelRing.Target.at(...)), or add the file to INSTANT here with the reason it must be at once:\n  "
                + String.join("\n  ", stray));
    }

    @Test
    void theKeptInstantFilesStillExist() {
        for (String rel : INSTANT.keySet()) {
            assertTrue(Files.isRegularFile(SourceRoots.file(ROOT.resolve(rel))), "INSTANT names a file that is gone: " + rel);
        }
    }

    private static boolean notShipped(String rel) {
        return rel.endsWith("GameTest.java") || rel.startsWith("test/") || rel.startsWith("testing/")
                || rel.startsWith("gatec/");
    }
}
