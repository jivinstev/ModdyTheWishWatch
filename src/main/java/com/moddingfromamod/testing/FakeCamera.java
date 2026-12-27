package com.moddingfromamod.testing;

import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.tools.PhotographTool;
import com.moddingfromamod.wish.WishCamera;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import net.minecraft.server.MinecraftServer;

/**
 * <b>Be the camera for one photograph</b>: this mod has none, so a GameTest that needs a wish to HAVE a picture answers
 * for the one label it names. Any other photograph is answered as a game without a camera answers it.
 */
public final class FakeCamera implements WishCamera {

    /** A 1x1 opaque PNG. */
    private static final String ONE_PIXEL_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC";

    private FakeCamera() {
    }

    /**
     * Until {@link #leave}, a camera is in the world exactly when a mock registered as a service client is on: what a
     * server with a camera answers, for a test of what the mod keeps from its players while one is there. Process-wide
     * ({@code Plugins.replaceForTest}), so it is undone in the same tick or in a batch of its own.
     */
    public static void serve() {
        com.moddingfromamod.plugin.Plugins.shared().replaceForTest(WishCamera.class, new FakeCamera());
    }

    public static void leave() {
        com.moddingfromamod.plugin.Plugins.shared().replaceForTest(WishCamera.class, null);
    }

    /** Take {@code label}'s photograph when it is asked for. */
    public static void answer(String label) {
        STAND_INS.put(label, new FakeCamera());
    }

    @Override
    public ToolResult photograph(String label, String subject, String aim, String intro) {
        try {
            Path out = PhotographTool.photoPath(label);
            Files.createDirectories(out.getParent());
            Files.write(out, Base64.getDecoder().decode(ONE_PIXEL_PNG));
        } catch (java.io.IOException e) {
            return ToolResult.error("the test's camera could not write its picture: " + e);
        }
        return ToolResult.image(intro == null ? "Here is a photograph of it." : intro, ONE_PIXEL_PNG, "image/png");
    }

    @Override
    public boolean filmsEvents(MinecraftServer server) {
        return false;
    }

    @Override
    public ToolResult filmEvent() {
        return null;
    }

    @Override
    public boolean ready(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
                .anyMatch(p -> !com.moddingfromamod.marshal.PlayerKind.isChild(p.getUUID()));
    }

    @Override
    public boolean busy() {
        return false;
    }
}
