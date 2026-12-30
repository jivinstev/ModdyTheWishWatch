package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.testing.SourceRoots;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * <b>This mod has no camera of its own, and never borrows a player's body or screen to take a picture.</b>
 *
 * <p>It used to: with no camera client in the world, a wish's photograph froze the player who made it, turned their view,
 * made them invulnerable and carried them round what they had made. That is gone, not switched off. The one way a wish
 * asks for a photograph is the {@link WishCamera} hook, which this mod leaves empty. These checks read the source so it
 * cannot come back by a side door.
 */
class NoCameraInTheModTest {

    private static final Path SRC = Path.of("src/main/java/com/moddingfromamod");

    /** Classes that existed to photograph through a player, or to run a camera; none may return under any package. */
    private static final Pattern CAMERA_CODE = Pattern.compile("\\b(WishCapture|Viewpoint|CameraSupervisor|CameraPresence"
            + "|CameraPool|CameraWait|PhotoPayload|SpinPayload|ClipPayload|CaptureModePayload|PhotoClient|SpinClient)\\b");

    /** The wish's photograph tools: what a wish calls when it wants a picture. */
    private static final List<String> PHOTOGRAPH_TOOLS = List.of("agent/tools/PhotographTool.java",
            "agent/tools/FinishBuildingTool.java", "wish/WishCamera.java", "wish/PhotoNeed.java", "wish/PhotoSubject.java");

    /** What moves, holds, turns or protects a body. */
    private static final Pattern TOUCHES_A_PLAYER = Pattern.compile("\\.(teleport|teleportTo|snapTo|moveTo|setPos"
            + "|setYRot|setXRot|setInvulnerable|setNoGravity|setDeltaMovement|absSnapTo|setCamera)\\s*\\(");

    private static String code(Path p) throws IOException {
        return Files.readString(p, StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("//[^\n]*", "");
    }

    @Test
    @DisplayName("no camera class, and no payload that asks a player's client for a picture, is in this mod")
    void theCameraIsNotHere() throws IOException {
        List<String> found = new ArrayList<>();
        int read = 0;
        try (Stream<Path> files = SourceRoots.walk(SRC)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                read++;
                Matcher m = CAMERA_CODE.matcher(code(p));
                if (m.find()) {
                    found.add(SourceRoots.relativize(SRC, p) + " -> " + m.group());
                }
            }
        }
        assertTrue(read > 500, "read only " + read + " files: this check is looking at nothing");
        assertTrue(found.isEmpty(), "camera code is back in the mod. A photograph of the world goes through WishCamera, "
                + "and what answers it lives outside this mod:\n  " + String.join("\n  ", found));
    }

    @Test
    @DisplayName("nothing on a wish's way to a photograph moves, turns, holds or protects a player")
    void aPhotographNeverTouchesAPlayer() throws IOException {
        for (String f : PHOTOGRAPH_TOOLS) {
            Matcher m = TOUCHES_A_PLAYER.matcher(code(SRC.resolve(f)));
            assertFalse(m.find(), () -> f + " moves or protects a body (" + m.group() + "): a wish's photograph must "
                    + "leave the player exactly as they were");
        }
    }

    @Test
    @DisplayName("with nothing plugged in, a photograph is answered in words and nothing waits")
    void withNoCameraAWishCarriesOn() {
        assertFalse(WishCamera.present());
        var r = WishCamera.take("a_label_nobody_answers", "", "", null);
        assertTrue(r.isError());
        assertEquals(WishCamera.NO_CAMERA, r.text());
        assertFalse(WishCamera.canFilmEvents(null));
        assertNull(WishCamera.filmEventNow());
        assertFalse(WishCamera.serving(null));
        assertFalse(WishCamera.shooting());
    }
}
