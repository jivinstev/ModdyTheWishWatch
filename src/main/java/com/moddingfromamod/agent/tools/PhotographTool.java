package com.moddingfromamod.agent.tools;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;


import com.google.gson.JsonObject;
import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.agent.McpTool;
import com.moddingfromamod.agent.Schemas;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.runtime.RuntimeConfig;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Look at what you just made.</b> Returns a picture of what this wish made, so the agent can answer the one question
 * no number answers: does it look right? Asked for Chucko McBurger, the system once produced a blood-red zombie and
 * reported total success, because nothing ever looked at it.
 *
 * <p>This class decides WHAT the picture is of. An item is drawn from its icon here; everything else is asked of the
 * {@link com.moddingfromamod.wish.WishCamera} a server may have installed. With none there is no photograph, and the wish
 * finishes without one: a player's position, view and body are never used to take one.
 *
 * <p>The image is returned <b>inline</b>, not as a path: the agent runs with no file-reading tool.
 */
public final class PhotographTool implements McpTool {


    private static final Logger LOGGER = LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    @Override
    public String name() {
        return "photograph";
    }

    @Override
    public String description() {
        return "SEE what you made. Takes a photograph of it and returns the "
                + "actual picture to you. Use it after making or changing a creature, especially a "
                + "character with a look to get right — you cannot tell whimsical from terrifying "
                + "from the numbers, and the child can. If it looks wrong, fix it with "
                + "sculpt_creature or paint_creature and photograph it again before saying you're "
                + "done. ALWAYS pass 'subject' with the ARTIFACT'S ID — a creature, a BUILDING, "
                + "a MACHINE, an ITEM. It points the camera at that thing and you get it "
                + "from FOUR SIDES in one picture, framed for what it is: "
                + "a building from outside and in. Without it the camera picks the newest "
                + "thing THIS wish made, or looks at the spot the wish landed, from one side only.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject s = Schemas.object();
        Schemas.prop(s, "label", "string",
                "USE THE ARTIFACT'S ID — the same id you gave sculpt_creature, build_structure"
                        + " or make_item. The photo is filed under it, and that is how it "
                        + "reaches the child's wish card: a shot named anything else is a picture "
                        + "nobody can find again.");
        Schemas.prop(s, "subject", "string",
                "OPTIONAL but strongly recommended: the id of the thing to point the camera at — a "
                        + "CREATURE, a BUILDING, "
                        + "a MACHINE or an ITEM, whichever you just "
                        + "made. Not creatures only: this field said \"a creature\" for a long time "
                        + "and every other framing path was skipped for years as a result (#219). "
                        + "With it you get four sides, framed for what the thing IS; without it the "
                        + "camera picks the newest thing this wish made, or the spot it landed.");
        return s;
    }

    @Override
    public ToolResult call(JsonObject args) {
        String label = args != null && args.has("label") && args.get("label").isJsonPrimitive()
                ? args.get("label").getAsString() : "photo";
        String subject = args != null && args.has("subject") && args.get("subject").isJsonPrimitive()
                ? args.get("subject").getAsString() : "";
        awaitTransformations();
        return capture(label, subject, null);
    }

    /** The longest a photograph waits for a creature to finish transforming. */
    static final long TRANSFORM_WAIT_MS = 4000;

    /**
     * A creature mid-transformation is a white body or two (two seconds): photograph it a
     * moment later. Off the server thread only — the transformation is ticked there.
     */
    private static void awaitTransformations() {
        var server = com.moddingfromamod.agent.AgentBridge.serverOrNull();
        if (server == null || server.isSameThread()) {
            return;
        }
        long until = System.currentTimeMillis() + TRANSFORM_WAIT_MS;
        while (com.moddingfromamod.vanilla.RigTransformation.anyRunning()
                && System.currentTimeMillis() < until) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * Take a photo and return it inline. Shared with {@code finish_building}, which is where the photo
     * SHOULD happen — one deterministic shot at the moment the build finishes, rather than the
     * agent having to remember. Kept here because this is where the file/timing dance lives.
     *
     * @param intro extra sentence to lead the result with, or null for the default judging prompt
     */
    // Public so the Gate-C client test can drive the REAL tool rather than a copy of its logic.
    public static ToolResult capture(String label, String subject, String intro) {
        // AN ITEM IS DRAWN, NOT PHOTOGRAPHED (2026-10-03): its picture is its icon, read off
        // the stack he holds, so an item wish wakes no camera at all. Asked BEFORE the camera wait,
        // which is the whole saving; if no icon can be drawn the camera path below still answers.
        String aim = subject == null ? "" : subject.trim();
        if (aim.isEmpty()) {
            // ⚠ "populated well before the photo" was true of every wish but the one being
            // photographed: lastArtifactFor reads FINISHED runs. A picture this wish hung is asked
            // for first, or an 8×16 board is shot from his feet with its head cut off.
            // ⚠ AND NEVER THE LAST FINISHED WISH'S THING WHILE THIS ONE IS RUNNING: an oasis
            // build was photographed as the previous wish's dragon shark, a teleport as the
            // Pegasus. With a run, only what IT made is a default; with nothing to frame the camera
            // aims at the wish's own spot below. The old default answers only when there is no run.
            var run = com.moddingfromamod.agent.AgentContext.currentRun();
            aim = com.moddingfromamod.wish.PhotoSubject.choose(run == null ? null : run.made(),
                    run == null ? lastArtifactForCurrentPlayer() : "");
        }
        String notMine = wrongSubjectNote(com.moddingfromamod.agent.AgentContext.currentRun(), aim);
        return withNote(captureSubject(label, subject, aim, intro), notMine);
    }

    /**
     * <b>Every part of a compound wish, in one picture</b>: each part photographed as
     * {@link #capture} would, and the shots stacked top to bottom (the place first). The text says
     * which part is which, so the agent can judge each.
     *
     * <p>It fails the way {@link #capture} fails (an earlier issue's review): no picture at all is an ERROR, so
     * the caller's "don't retry the camera" still answers; the first shot that fails ends the run,
     * so a dead camera costs one wait and not one per part; and the header names only the shots
     * that are IN the picture, so the agent never grades a seahorse as the castle that was left out.
     * An event is FILMED, once ({@link #captureSubject} films every shot of an event wish whatever
     * its subject), so it takes the single path.
     */
    public static ToolResult captureParts(String label, java.util.List<String> parts, String intro) {
        var run = com.moddingfromamod.agent.AgentContext.currentRun();
        String cls = run == null ? null : com.moddingfromamod.wish.PhotoNeed.shared().cls(run.wishId());
        if ("event".equals(cls)) {
            return capture(label, null, intro);
        }
        java.util.List<String> pictures = new java.util.ArrayList<>();
        java.util.List<String> shown = new java.util.ArrayList<>();
        StringBuilder notes = new StringBuilder();
        ToolResult failed = null;
        int n = 0;
        for (String part : parts) {
            n++;
            ToolResult shot = capture(label + "_" + n, part, null);
            if (shot.isError() || shot.imageBase64() == null || shot.imageBase64().isEmpty()) {
                failed = shot;
                notes.append("\n\n[").append(part).append(": no photograph — ").append(shot.text())
                        .append("]");
                break;   // a camera that failed once fails again: do not wait for it per part
            }
            pictures.add(shot.imageBase64());
            shown.add(part);
            notes.append("\n\n[").append(shown.size()).append(": ").append(part).append("] ")
                    .append(shot.text());
        }
        String stacked = pictures.isEmpty() ? null : com.moddingfromamod.wish.PhotoParts.stack(pictures);
        if (stacked == null) {
            return ToolResult.error(failed != null ? failed.text() : "no photograph came back");
        }
        StringBuilder text = new StringBuilder();
        if (intro != null && !intro.isBlank()) {
            text.append(intro).append("\n\n");
        }
        if (shown.size() == 1) {
            text.append("This wish made ").append(parts.size()).append(" things, but only ")
                    .append(shown.get(0)).append(" could be photographed; judge it, and judge the rest ")
                    .append("from what you built.");
        } else {
            text.append("This wish made ").append(parts.size()).append(" things; the picture is ")
                    .append(shown.size()).append(" photographs stacked top to bottom: ")
                    .append(String.join(", then ", shown))
                    .append(". Judge each one — and if one could be better, say which.");
            if (shown.size() < parts.size()) {
                text.append(" (").append(parts.size() - shown.size())
                        .append(" could not be photographed and are not in the picture.)");
            }
        }
        text.append(notes);
        return ToolResult.image(text.toString(), stacked, "image/png");
    }

    /**
     * <b> E: this photograph is not of the wish.</b> When the subject the camera is about to
     * frame is nothing this wish made (an agent naming an earlier wish's creature, say), the
     * agent is told before it judges — and one {@code camera-fault: photo-wrong-subject} line goes
     * to the server log for session reports. Null when there is nothing to say.
     */
    public static String wrongSubjectNote(com.moddingfromamod.marshal.WishRun run, String aim) {
        if (run == null || aim == null || aim.isBlank()) {
            return null;
        }
        java.util.List<String> also = new java.util.ArrayList<>();
        also.add(run.wentTo());
        for (var m : run.made()) {
            if (com.moddingfromamod.marshal.MadeKind.MOB.equals(m.kind())) {
                also.add(creatureSubject(m.id()));   // a changed mob's handle names its species
            }
        }
        for (var c : run.creaturesSpawned()) {
            also.add(c.species());
        }
        String resolved = creatureSubject(aim);
        if (!com.moddingfromamod.wish.PhotoSubject.notThisWish(run.made(), also, run.followup(),
                aim, resolved)) {
            return null;
        }
        java.util.List<String> mine = new java.util.ArrayList<>();
        for (var m : run.made()) {
            mine.add(m.kind() + ":" + m.id());
        }
        LOGGER.warn("camera-fault: photo-wrong-subject wish {} subject '{}' is not anything this "
                + "wish made {}", run.shortId(), aim, mine);
        return "(CAMERA FAULT: this photograph is of '" + aim + "', which is NOT something this "
                + "wish made — it is not a picture of your wish. Do not judge your wish from it; "
                + "judge from what you built.)";
    }

    private static ToolResult withNote(ToolResult r, String note) {
        if (note == null || r == null || r.isError()) {
            return r;
        }
        return new ToolResult(note + " " + r.text(), r.isError(), r.imageBase64(), r.imageMime());
    }

    private static ToolResult captureSubject(String label, String subject, String aim, String intro) {
        ToolResult icon = drawnItem(label, aim, intro);
        if (icon != null) {
            return icon;
        }
        if (lastIconUndrawable) {
            // AN ITEM HAS NO PLACE IN THE WORLD TO PHOTOGRAPH (2026-10-08: "useless photos are
            // worse than no photo"): a camera's answer for one is a field.
            LOGGER.info("photograph: '{}' is an item with no art to draw — no photograph", aim);
            return ToolResult.ok("No picture for this item: it has no icon art to draw, and a photo "
                    + "would show the world, not the item. Judge it by what it does. Call finish_wish now.");
        }
        // A WISH THAT ONLY PUT BACK KEPT THINGS takes no photograph and waits for no camera
        // (2026-10-03): nothing new exists, and its pictures from when it was first made stand.
        var reuseRun = com.moddingfromamod.agent.AgentContext.currentRun();
        if (reuseRun != null && com.moddingfromamod.wish.PhotoNeed.shared().reuseOnly(reuseRun.wishId())) {
            LOGGER.info("photograph: wish {} only put back kept things — no camera, no photograph",
                    reuseRun.shortId());
            return ToolResult.ok("Nothing new was made: this wish put back something already kept, "
                    + "exactly as it was, so it is not photographed again. Call finish_wish now.");
        }
        // Everything past here is the camera's: which camera, waiting for it, where it stands, what it films. With no
        // camera installed there is no photograph, and a player's own view is never used for one.
        return com.moddingfromamod.wish.WishCamera.take(label, subject == null ? "" : subject, creatureSubject(aim), intro);
    }

    /** Why the last item was not DRAWN (and went to the camera), or null when it was. Read by the gates. */
    public static volatile String lastIconSkip;
    /** The last subject WAS a wished item and nothing could draw it. */
    static volatile boolean lastIconUndrawable;

    /**
     * <b>An item's picture: its icon, drawn from the stack he holds</b> ({@link
     * com.moddingfromamod.item.ItemIconShot}), filed under the wish like any photograph. Null when
     * {@code subject} names no wished item, or no icon could be drawn — the wish camera is then asked.
     */
    static ToolResult drawnItem(String label, String subject, String intro) {
        if (subject == null || subject.isBlank()) {
            return null;
        }
        lastIconUndrawable = false;
        byte[] png;
        try {
            png = AgentBridge.onServer(() -> {
                var spec = com.moddingfromamod.item.ItemSpecStore.find(subject);
                if (spec == null) {
                    lastIconSkip = "'" + subject + "' names no wished item";
                    return null;
                }
                var server = AgentBridge.serverOrNull();
                ServerPlayer child = com.moddingfromamod.agent.ActingChild.person(server);
                byte[] drawn = null;
                if (child != null) {
                    var inv = child.getInventory();
                    for (int i = 0; i < inv.getContainerSize() && drawn == null; i++) {
                        var stack = inv.getItem(i);
                        if (spec.id().equals(com.moddingfromamod.item.WishItem.wishFeature(stack))) {
                            drawn = com.moddingfromamod.item.ItemIconShot.of(stack);
                        }
                    }
                }
                if (drawn == null) {
                    // Built on a real vanilla item (no icon number on the stack), or not in his
                    // hands: draw it from its DESIGN, as the account page does.
                    drawn = com.moddingfromamod.item.ItemIconShot.ofDesign(spec.icon(),
                            spec.colour() == null ? null : MakeItemTool.colourOf(spec.colour()), spec.effects());
                }
                lastIconSkip = drawn == null ? (child == null ? "no child to read the stack from"
                        : "neither his stack of " + spec.id() + " nor its design names art our library draws") : null;
                if (drawn == null) {
                    lastIconUndrawable = true;
                }
                return drawn;
            });
        } catch (AgentBridge.Unavailable e) {
            lastIconSkip = "unavailable: " + e.getMessage();
            return null;
        }
        if (png == null) {
            // Said out loud: on a bench server an item wish went to the camera instead of its icon
            // and nothing anywhere said why. Only for an ITEM: every subject is asked first.
            if (lastIconSkip != null && !lastIconSkip.endsWith("names no wished item")) {
                LOGGER.info("item icon not drawn for '{}': {} — the camera answers", subject, lastIconSkip);
            }
            return null;
        }
        Path out = photoPath(label);
        try {
            Files.createDirectories(out.getParent());
            Files.write(out, png);
            com.moddingfromamod.wish.WishShots.keep(out);   // filed under its wish, as a photograph is
        } catch (java.io.IOException e) {
            // the picture still goes to the agent; only the filing failed
        }
        String lead = intro != null ? intro
                : "This is his item, drawn exactly as its icon appears in his inventory — its picture, its "
                + "colour and what it shows it does. Judge it on this, then finish_wish.";
        return ToolResult.image(lead, java.util.Base64.getEncoder().encodeToString(png), "image/png");
    }

    /**
     * <b>A creature's HANDLE, photographed as the creature</b>. Every subject path
     * below frames a creature by its species id; {@code finish_building subject:"@llama"} — the
     * handle production minted for Spikor's carrier — answered <i>"Couldn't find a '@llama' in
     * the world to point at"</i>. So a handle that names a wished creature becomes its species id
     * here, once, and nothing below needs to know handles exist. Anything else passes unchanged.
     */
    public static String creatureSubject(String aim) {
        if (aim == null || !com.moddingfromamod.mob.EntityHandles.looksLikeHandle(aim)) {
            return aim;
        }
        var h = com.moddingfromamod.mob.EntityHandles.global().resolve(aim);
        if (h.isEmpty()) {
            return aim;
        }
        try {
            var server = AgentBridge.serverOrNull();
            java.util.function.Supplier<String> look = () -> {
                var e = com.moddingfromamod.mob.EntityCapture.findAnywhere(server, h.get().id());
                var sp = e == null ? null : com.moddingfromamod.mob.Creatures.speciesOf(e);
                return sp == null ? null : sp.id();
            };
            String live = server == null ? null
                    : server.isSameThread() ? look.get() : AgentBridge.onServer(look);
            if (live != null) {
                return live;
            }
        } catch (RuntimeException e) {
            // fall through to what the handle itself recorded
        }
        String word = com.moddingfromamod.mob.CreatureMatch.speciesOfKind(h.get().typeId());
        return word == null ? aim : word;
    }

    /** What this child most recently made, or "" if that cannot be answered here. */
    static String lastArtifactForCurrentPlayer() {
        try {
            var server = AgentBridge.serverOrNull();
            if (server == null) {
                return "";
            }
            // ⚠ THE CHILD, not the viewpoint — the ONE site in this file that is not a camera.
            // "What did he last make" is a question about a person's history; a camera has no
            // artifacts, so eyes() here would answer nothing for every wish once one is configured.
            // A history needs no body: the wish's own owner answers even after he has left, and
            // another child's history never does (decision 1).
            var run = com.moddingfromamod.agent.AgentContext.currentRun();
            ServerPlayer p = com.moddingfromamod.agent.ActingChild.person(server);
            java.util.UUID who = run != null && run.playerId() != null ? run.playerId()
                    : p == null ? null : p.getUUID();
            if (who == null) {
                return "";
            }
            return com.moddingfromamod.marshal.Marshal.global().lastArtifactFor(who);
        } catch (Exception e) {
            return "";                      // a missing default must never cost the photograph
        }
    }

    /** Where a photo with this label is kept: {@code photos/<stem>.png}, a name every OS accepts (store/SafeFileName). */
    public static Path photoPath(String label) {
        return RuntimeConfig.home().resolve("photos").resolve(com.moddingfromamod.store.SafeFileName.stem(label, 64, "photo") + ".png");
    }
}
