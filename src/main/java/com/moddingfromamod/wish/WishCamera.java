package com.moddingfromamod.wish;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.plugin.Plugins;

import net.minecraft.server.MinecraftServer;

/**
 * <b>Something that can photograph what a wish made</b>: the one hook through which this mod ever asks for a picture of
 * the world.
 *
 * <p>This mod has no camera of its own, and never borrows a player's screen, body or view to take a picture. With
 * nothing plugged in, a wish is granted, revealed and finished without one: every method here answers "no camera", and
 * the agent judges what it built from what it built. (An item's icon is drawn by the server itself and needs none.)
 *
 * <p><b>An internal seam, not an extension point</b> (docs/EXTENDING.md): it may change without notice. Register it with
 * {@code Plugins.add(WishCamera.class, impl)}; the first registration answers.
 */
public interface WishCamera {

    /** The most a staged event's first visible tick waits for a camera that is about to film it. */
    int EVENT_CUE_MAX_MS = 5000;

    /** What the agent reads when there is no camera. */
    String NO_CAMERA = "There is no camera here, so there is no photograph. Carry on without a picture; don't try again.";

    /**
     * Photograph {@code aim} (an id this wish made; blank: the place the wish landed). Off the server thread. Never null;
     * an error says in words the agent can act on why there is no picture.
     *
     * @param label   the name the photograph is filed under
     * @param subject what the agent named, blank when it named nothing
     * @param aim     what to point at: {@code subject}, else what the wish made
     * @param intro   the words to answer with, or null for the usual ones
     */
    ToolResult photograph(String label, String subject, String aim, String intro);

    /** Can an event be filmed as it starts? Server thread. */
    boolean filmsEvents(MinecraftServer server);

    /** Film the event this wish just staged, as it starts; null when it was not filmed. Off the server thread. */
    ToolResult filmEvent();

    /** Is a camera in the world and ready? Server thread. */
    boolean ready(MinecraftServer server);

    /** Is a photograph being taken right now? */
    boolean busy();

    /** A GameTest's camera for ONE photograph, by its label ({@code testing/FakeCamera}). Always empty in a game. */
    Map<String, WishCamera> STAND_INS = new ConcurrentHashMap<>();

    private static Optional<WishCamera> hook() {
        return Plugins.shared().first(WishCamera.class);
    }

    static boolean present() {
        return hook().isPresent();
    }

    static ToolResult take(String label, String subject, String aim, String intro) {
        WishCamera standIn = STAND_INS.remove(label);
        return Optional.ofNullable(standIn).or(WishCamera::hook).map(h -> h.photograph(label, subject, aim, intro)).orElseGet(() -> ToolResult.error(NO_CAMERA));
    }

    static boolean canFilmEvents(MinecraftServer server) {
        return hook().map(h -> h.filmsEvents(server)).orElse(false);
    }

    static ToolResult filmEventNow() {
        return hook().map(WishCamera::filmEvent).orElse(null);
    }

    static boolean serving(MinecraftServer server) {
        return hook().map(h -> h.ready(server)).orElse(false);
    }

    static boolean shooting() {
        return hook().map(WishCamera::busy).orElse(false);
    }
}
