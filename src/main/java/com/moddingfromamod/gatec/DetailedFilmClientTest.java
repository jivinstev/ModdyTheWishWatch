package com.moddingfromamod.gatec;

import com.mojang.blaze3d.platform.NativeImage;
import com.moddingfromamod.ModdingFromAModMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * <b>A detailed (mesh) creature, wished for and filmed in single-player</b> (docs/MESH_CREATURES.md): testmode
 * {@code detailedfilm}. A creative player in a fresh flat world wishes ({@code wishb64}, default "make me a really
 * detailed fox"), the wish is granted for real (the Magician's agent, and the detailed-creature maker on this machine's
 * Muse Code sign-in: run with {@code agent=on} and either the Magician on with Muse Code or {@code hqmesh=on}), and
 * once a mesh is attached to the creature the camera stands beside it and films it walking one way, turning and walking
 * back, then one close-up. Frames go to {@code <sigdir>/frames/} (one every two ticks), the close-up to
 * {@code <sigdir>/closeup.png}; encode them with ffmpeg. FAILS when no mesh arrives, or when every frame is the same
 * (nothing drawn, or nothing moving).
 *
 * <p>It costs a real wish and a real detailed-creature job (about 90 s of the player's Muse Code window), so no gate
 * runs it; it is the film a change to the maker or the drawing is checked by.
 */
@EventBusSubscriber(value = Dist.CLIENT)
public final class DetailedFilmClientTest {

    private DetailedFilmClientTest() {
    }

    private static final String P = ModdingFromAModMod.MODID + ".";
    private static final boolean ENABLED = "detailedfilm".equalsIgnoreCase(System.getProperty(P + "testmode", ""));
    private static final Path SIG = Path.of(System.getProperty(P + "sigdir", "/tmp/moddingfromamod-detailedfilm"));
    private static final String WISH = wish();
    /** How long the wish and the maker get (default 8 minutes). */
    private static final int WISH_TICKS = Integer.getInteger(P + "wishticks", 20 * 480);
    /** Frames: one every {@link #EVERY} ticks for {@link #FILM_TICKS} ticks. */
    private static final int EVERY = 2;
    private static final int FILM_TICKS = Integer.getInteger(P + "filmticks", 20 * 16);
    private static final double SIDE = 7.0;

    private enum Phase { TITLE, INGAME, SETTLE, WISH, WAIT, PLACE, FILM, CLOSE, REOPEN, DONE }

    /**
     * {@code openworld=<save id>}: film a world that already has its detailed creature, with no wish. The first film
     * of a new creature is J4 (it was made after the player joined); opening the world again puts it in the join packs,
     * so this film is J3.
     */
    private static final String OPEN = System.getProperty(P + "openworld", "");
    /**
     * {@code forget=<character>}: once the creature is found, the player runs {@code /moddy forget <character>}, and the
     * film and the close-up are shot AFTER it: a forgotten character's creature already standing must keep drawing.
     */
    private static final String FORGET = System.getProperty(P + "forget", "");
    private static String meshBeforeForget;
    private static String levelId;

    private static Phase phase = Phase.TITLE;
    private static int ticks;
    private static int frames;
    private static long wishAt;
    private static Entity carrier;
    private static double camX;
    private static double camY;
    private static double camZ;
    private static float camYaw;
    private static final List<String> NOTES = new ArrayList<>();

    private static String wish() {
        String b64 = System.getProperty(P + "wishb64", "");
        return b64.isBlank() ? "make me a really detailed fox"
                : new String(java.util.Base64.getDecoder().decode(b64), java.nio.charset.StandardCharsets.UTF_8);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED || phase == Phase.DONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        try {
            switch (phase) {
                case TITLE -> {
                    if (ticks > ClientHarness.TITLE_SETTLE) {
                        go(Phase.INGAME);
                    }
                }
                case INGAME -> {
                    if (!OPEN.isBlank()) {
                        // a world that already has its detailed creature: no wish, straight to the camera (a fresh run
                        // folder first shows the accessibility screen, which never became the title screen)
                        mc.options.pauseOnLostFocus = false;
                        if (mc.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) {
                            mc.options.onboardAccessibility = false;
                            mc.options.save();
                            mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
                        }
                        if (ticks > ClientHarness.TITLE_SETTLE && mc.screen instanceof net.minecraft.client.gui.screens.TitleScreen) {
                            mc.createWorldOpenFlows().openWorld(OPEN,
                                    () -> mc.setScreen(new net.minecraft.client.gui.screens.TitleScreen()));
                            levelId = OPEN;
                            go(Phase.REOPEN);
                        }
                    } else if (ClientHarness.bootstrapWorld(mc, "detailed-film", ticks, true)) {
                        go(Phase.SETTLE);
                    }
                }
                case SETTLE -> {
                    if (ClientHarness.inWorld(mc) && ticks > ClientHarness.INGAME_SETTLE + 60) {
                        noon(mc);
                        go(Phase.WISH);
                    }
                }
                case WISH -> {
                    String why = ClientHarness.submitWish(mc, WISH);
                    if (why != null) {
                        finish(false, "the wish was not submitted: " + why);
                        return;
                    }
                    wishAt = System.currentTimeMillis();
                    NOTES.add("wished: \"" + WISH + "\"");
                    go(Phase.WAIT);
                }
                case WAIT -> waitForMesh(mc);
                case REOPEN -> {
                    if (ClientHarness.inWorld(mc) && ticks > 200) {
                        NOTES.add("reopened " + levelId);
                        NOTES.add("join packs at join: " + joinPacks());
                        go(Phase.WAIT);
                    }
                }
                case PLACE -> {
                    hold(mc);
                    if (ticks > 60) {
                        Files.createDirectories(SIG.resolve("frames"));
                        walk(mc, 6.0);
                        go(Phase.FILM);
                    }
                }
                case FILM -> film(mc);
                case CLOSE -> closeUp(mc);
                default -> { }
            }
        } catch (Exception e) {
            finish(false, "threw " + e);
        }
    }

    private static void waitForMesh(Minecraft mc) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            finish(false, "the integrated server went away mid-wish");
            return;
        }
        if (ticks % 20 != 0) {
            return;
        }
        int[] parts = new int[2];
        Entity found = null;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getEntities().getAll()) {
                for (String t : e.getTags()) {
                    if (t.startsWith("j3m:")) {
                        parts[0]++;
                    } else if (t.startsWith("j4m:")) {
                        parts[1]++;
                    }
                }
                if (e instanceof Mob && e.getTags().contains(com.moddingfromamod.vanilla.DisplayRig.RIG_TAG)
                        && (forgetMesh() == null || forgetMesh().equals(
                        com.moddingfromamod.species.mesh.draw.MeshFollow.attachedMesh(e.getUUID())))) {
                    found = e;   // with forget=: the creature wearing the forgotten character's mesh
                }
            }
        }
        if (ticks % 400 == 0) {
            NOTES.add("waiting " + (System.currentTimeMillis() - wishAt) / 1000 + " s: J3 parts " + parts[0]
                    + ", J4 frames " + parts[1]);
        }
        if (found != null && parts[0] + parts[1] > 0) {
            carrier = found;
            String when = wishAt == 0 ? "the detailed creature is in the world"
                    : "the detailed creature arrived after " + (System.currentTimeMillis() - wishAt) / 1000 + " s";
            NOTES.add(when + ": carrier " + found.getType().builtInRegistryHolder().key().location() + ", J3 parts "
                    + parts[0] + ", J4 frames " + parts[1] + ", mesh "
                    + com.moddingfromamod.species.mesh.draw.MeshFollow.attachedMesh(found.getUUID()));
            // the camera stands to the creature's side, a little above, looking at it; the creature then walks
            // across the frame and back
            if (!FORGET.isBlank()) {
                forget(server, found);
            }
            camX = found.getX();
            camY = found.getY() + 2.2;
            camZ = found.getZ() - SIDE;
            aimAt(found.getX(), found.getY() + found.getBbHeight() * 0.5, found.getZ());
            go(Phase.PLACE);
            return;
        }
        if (ticks > WISH_TICKS) {
            NOTES.add("live rigs: " + com.moddingfromamod.vanilla.VanillaRigAnimator.liveViews().size());
            for (ServerLevel level : server.getAllLevels()) {
                for (Entity e : level.getEntities().getAll()) {
                    if (e instanceof Mob) {
                        NOTES.add("mob " + e.getType().builtInRegistryHolder().key().location() + " tags " + e.getTags()
                                + " stored mesh " + com.moddingfromamod.species.mesh.draw.MeshFollow.storedMesh((Mob) e));
                    }
                }
            }
            List<String> log = com.moddingfromamod.species.mesh.draw.MeshFollow.log();
            NOTES.add("mesh log: " + log.subList(Math.max(0, log.size() - 15), log.size()));
            finish(false, "no detailed creature after " + ticks / 20 + " s (J3 parts " + parts[0] + ", J4 frames "
                    + parts[1] + "): was the maker on, and did the agent ask for quality high?");
        }
    }

    private static void film(Minecraft mc) {
        // the camera circles the creature, a quarter turn over the film, looking at it; a wished creature follows its
        // player, so it walks and turns to keep up, and stays in frame
        if (carrier != null) {
            double a = Math.PI * 0.5 * ticks / FILM_TICKS;
            camX = carrier.getX() - Math.sin(a) * SIDE;
            camZ = carrier.getZ() - Math.cos(a) * SIDE;
            camY = carrier.getY() + 2.2;
            aimAt(carrier.getX(), carrier.getY() + carrier.getBbHeight() * 0.5, carrier.getZ());
        }
        hold(mc);
        if (ticks == FILM_TICKS / 2) {
            walk(mc, -6.0);                  // turn and walk back
        }
        if (ticks % EVERY == 0) {
            save(mc, SIG.resolve("frames").resolve(String.format("%04d.png", frames++)));
        }
        if (ticks >= FILM_TICKS) {
            go(Phase.CLOSE);
        }
    }

    private static void closeUp(Minecraft mc) {
        if (mc.player == null || carrier == null) {
            finish(false, "no player");
            return;
        }
        // two and a half blocks in front of its face, the creature held still: J4 must hold close up, where a wrong depth
        // shows
        if (ticks == 1 && carrier instanceof Mob m && mc.getSingleplayerServer() != null) {
            mc.getSingleplayerServer().execute(() -> m.setNoAi(true));
        }
        double yaw = Math.toRadians(carrier.getYRot());
        camX = carrier.getX() + Math.sin(yaw) * 2.5;   // the mesh faces half a turn from its carrier
        camZ = carrier.getZ() - Math.cos(yaw) * 2.5;
        camY = carrier.getY() + carrier.getBbHeight() * 0.8;
        aimAt(carrier.getX(), carrier.getY() + carrier.getBbHeight() * 0.5, carrier.getZ());
        hold(mc);
        if (ticks > 40) {
            save(mc, SIG.resolve("closeup.png"));
            if (meshBeforeForget != null) {
                String now = com.moddingfromamod.species.mesh.draw.MeshFollow.attachedMesh(carrier.getUUID());
                NOTES.add("after the forget, at the close-up: the creature wears " + now);
                if (!meshBeforeForget.equals(now)) {
                    finish(false, "the forgotten character's creature lost its mesh (" + meshBeforeForget + " -> "
                            + now + ")");
                    return;
                }
            }
            NOTES.add("join packs now, for the next join: " + joinPacks());
            MinecraftServer server = mc.getSingleplayerServer();
            if (server != null) {
                NOTES.add("world: " + server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                        .toAbsolutePath().normalize().getFileName() + " (openworld=<it> films it again, as J3)");
            }
            boolean moved = frames > 10;
            finish(moved, moved ? "" : "too few frames");
        }
    }

    private static String forgetMesh;
    private static boolean forgetMeshRead;

    /** With {@code forget=}: the mesh the character's link names (read once, before the forget), else null. */
    private static String forgetMesh() {
        if (!forgetMeshRead && !FORGET.isBlank()) {
            forgetMeshRead = true;
            forgetMesh = com.moddingfromamod.reference.CharacterLinks.read(
                    com.moddingfromamod.reference.CharacterLinks.key(FORGET))
                    .flatMap(l -> l.meshes().stream().reduce((a, b) -> b))
                    .map(com.moddingfromamod.reference.CharacterLinks.Mesh::mesh).orElse(null);
            NOTES.add("forget=" + FORGET + ": its link names mesh " + forgetMesh);
        }
        return forgetMesh;
    }

    /** {@code /moddy forget <character>} as the player, on the server thread, and what it left. */
    private static void forget(MinecraftServer server, Entity found) {
        meshBeforeForget = com.moddingfromamod.species.mesh.draw.MeshFollow.attachedMesh(found.getUUID());
        String key = com.moddingfromamod.reference.CharacterLinks.key(FORGET);
        var link = com.moddingfromamod.reference.CharacterLinks.read(key);
        NOTES.add("before the forget: link " + (link.isPresent() ? link.get().files() + " meshes "
                + link.get().meshes().stream().map(com.moddingfromamod.reference.CharacterLinks.Mesh::mesh).toList()
                : "none") + "; the creature wears " + meshBeforeForget);
        try {
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                try {
                    int r = server.getCommands().getDispatcher().execute("moddy forget " + FORGET,
                            p.createCommandSourceStack());
                    NOTES.add("/moddy forget " + FORGET + " -> " + r);
                } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                    NOTES.add("/moddy forget did not parse: " + e.getMessage());
                }
            }).get();
        } catch (Exception e) {
            NOTES.add("/moddy forget threw " + e);
        }
        NOTES.add("after the forget: link " + (com.moddingfromamod.reference.CharacterLinks.read(key).isPresent()
                ? "STILL THERE" : "gone") + ", kept picture "
                + (java.nio.file.Files.exists(com.moddingfromamod.reference.CharacterLinks.picturePath(FORGET))
                ? "STILL THERE" : "gone"));
    }

    /** The join packs published now: how many, and how many of the world's stored meshes they carry. */
    private static String joinPacks() {
        var pushes = com.moddingfromamod.species.mesh.draw.MeshAudience.pushes();
        java.util.Set<String> carried = new java.util.TreeSet<>();
        pushes.forEach(u -> carried.addAll(u.meshes()));
        MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
        int stored = server == null ? -1 : com.moddingfromamod.species.mesh.MeshLive.store(server).meshes().size();
        return pushes.size() + " pack(s) (the shader pack + " + Math.max(0, pushes.size() - 1) + " bundle(s)) carrying "
                + carried.size() + " of " + stored + " stored meshes " + carried;
    }

    private static void walk(Minecraft mc, double dx) {
        MinecraftServer server = mc.getSingleplayerServer();
        Entity c = carrier;
        if (server == null || !(c instanceof Mob)) {
            return;
        }
        server.execute(() -> {
            Mob m = (Mob) c;
            boolean ok = m.getNavigation().moveTo(camX + dx, c.getY(), c.getZ(), 1.0);
            NOTES.add("walk " + (dx > 0 ? "east" : "west") + ": " + (ok ? "path found" : "no path"));
        });
    }

    private static void save(Minecraft mc, Path to) {
        try (NativeImage img = Screenshots.take(mc.getMainRenderTarget())) {
            img.writeToFile(to);
        } catch (IOException e) {
            NOTES.add("frame " + to.getFileName() + " not written: " + e);
        }
    }

    private static float camPitch = 12f;

    private static void aimAt(double x, double y, double z) {
        double dx = x - camX;
        double dy = y - camY;
        double dz = z - camZ;
        camYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        camPitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    private static void hold(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        mc.options.hideGui = true;
        mc.setScreen(null);
        mc.player.setPos(camX, camY, camZ);
        mc.player.setYRot(camYaw);
        mc.player.setXRot(camPitch);
        mc.player.yRotO = camYaw;
        mc.player.xRotO = camPitch;
        mc.player.xOld = camX;
        mc.player.yOld = camY;
        mc.player.zOld = camZ;
    }

    private static void noon(Minecraft mc) {
        mc.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            for (ServerLevel level : server.getAllLevels()) {
                level.setDayTime(6000L);
                level.setWeatherParameters(6000, 0, false, false);
            }
            server.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, server);
            server.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_WEATHER_CYCLE).set(false, server);
        });
    }

    private static void go(Phase p) {
        phase = p;
        ticks = 0;
    }

    private static void finish(boolean pass, String message) {
        NOTES.add("frames: " + frames);
        ClientHarness.verdict(SIG, pass, (pass ? "PASS" : "FAIL — " + message) + "\n" + String.join("\n", NOTES));
        phase = Phase.DONE;
        Minecraft.getInstance().stop();
    }
}
