package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.marshal.CreatureLanding;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;

/**
 * <b>"Take me to that creature"</b> (#446), every way, with the real tools and the Go somewhere ring:
 *
 * <ul>
 *   <li>a creature flying twenty blocks up, picked on the Builder's "Creatures near me": he stands on a glass pad at
 *   its height, in front of it, facing it;</li>
 *   <li>a creature on the ground, typed to the Apprentice ("take me to the iron golem"): he stands on the ground in
 *   front of it, facing it;</li>
 *   <li>another player's pet where the world's {@code player_reach} is off: refused, and he is not moved;</li>
 *   <li>the Magician's {@code take_me_to} with a creature's name;</li>
 *   <li>every size, from a rabbit to the ender dragon: never inside it, never under it, never far off.</li>
 * </ul>
 *
 * Each is its own batch: the acting child and the world's rules are the server's while it runs. Every creature here is
 * put down by the test and taken away when it ends.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class GoToCreatureGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private GoToCreatureGameTest() {
    }

    // ── the issue's three

    @GameTest(template = "empty_test", batch = "goToCreatureFlying", timeoutTicks = 60000)
    public static void aFlyingCreatureTwentyUpGetsAPadAtItsHeight(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtgoflyer");
        drive(helper, p, "flying", (server, wrong) -> {
            Mob ghast = put(helper, server, net.minecraft.world.entity.EntityTypes.GHAST, new BlockPos(4, 22, 4), 0f);
            BuilderAllowlist allow = BuilderAllowlist.REVIEWED;
            BuilderFlow f = new BuilderFlow(allow, LibraryPresets.SHIPPED);
            f.press("go_to");
            f.nearbyTo(onServer(server, () -> GoToServer.nearbyKinds(p)));
            f.press(BuilderGoTo.CREATURES_ID);
            String tile = BuilderGoTo.NEARBY + "minecraft:ghast";
            if (f.step() != BuilderFlow.Step.GO_CREATURES || f.page().tiles().stream().noneMatch(t -> t.id().equals(tile))) {
                wrong.add("Creatures near me does not list the ghast: " + f.step() + " " + f.page().tiles());
                return;
            }
            f.press(tile);
            if (!make(server, p, f.spec(Map.of()), allow, wrong)) {
                return;
            }
            check(server, p, ghast, true, wrong);
        });
    }

    @GameTest(template = "empty_test", batch = "goToCreatureGround", timeoutTicks = 60000)
    public static void aGroundCreatureHeStandsOnTheGroundInFrontOfIt(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtgoground");
        floor(helper);
        drive(helper, p, "ground", (server, wrong) -> {
            Mob golem = put(helper, server, net.minecraft.world.entity.EntityTypes.IRON_GOLEM, new BlockPos(4, 2, 4), 0f);
            onServer(server, () -> {
                BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
                p.teleportTo(at.getX() + 0.5, at.getY() + 30, at.getZ() + 0.5);   // somewhere else: up in the air
                return null;
            });
            // the Apprentice: his typed words open the page narrowed to it, with no model
            String said = ApprenticeVisit.placeTarget("take me to the iron golem");
            BuilderAllowlist allow = BuilderAllowlist.REVIEWED;
            boolean opened = onServer(server, () -> BuilderMenus.openCreatures(p, new BuilderSettings(true, allow), said));
            BuilderFlow typed = BuilderMenus.flowOf(p);
            if (!opened || typed == null || typed.step() != BuilderFlow.Step.GO_CREATURES
                    || !typed.page().tiles().stream().map(t -> t.id()).toList().equals(List.of("nearby:minecraft:iron_golem"))) {
                wrong.add("'take me to the iron golem' did not open Creatures near me with it: " + opened + " "
                        + (typed == null ? null : typed.step() + " " + typed.page().tiles()));
                return;
            }
            typed.press("nearby:minecraft:iron_golem");
            onServer(server, () -> {
                p.closeContainer();
                return null;
            });
            if (!make(server, p, typed.spec(Map.of()), allow, wrong)) {
                return;
            }
            check(server, p, golem, false, wrong);
        });
    }

    @GameTest(template = "empty_test", batch = "goToCreatureReach", timeoutTicks = 60000)
    public static void anotherPlayersPetIsAVisitThatPlayerReachRefuses(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtgovisitor");
        ServerPlayer owner = MockPlayerNetwork.inLevel(helper, "gtgoowner");
        floor(helper);
        com.moddingfromamod.world.WorldRulesService.forTest(com.moddingfromamod.world.WorldRules.parse(
                "{\"store\":\"world-rules\",\"v\":1,\"world\":\"gt\",\"rules\":[{\"id\":\"r\","
                        + "\"type\":\"player_reach\",\"params\":{\"mode\":\"off\"}}]}", "gt").rules());
        MockPlayerNetwork.afterTest(helper, () -> com.moddingfromamod.world.WorldRulesService.forTest(null));
        drive(helper, p, "reach", (server, wrong) -> {
            Mob wolf = put(helper, server, net.minecraft.world.entity.EntityTypes.WOLF, new BlockPos(4, 2, 4), 0f);
            BlockPos[] was = {null};
            onServer(server, () -> {
                ((net.minecraft.world.entity.animal.wolf.Wolf) wolf).tame(owner);
                BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
                p.teleportTo(at.getX() + 0.5, at.getY() + 30, at.getZ() + 0.5);
                was[0] = p.blockPosition();
                MockPlayerNetwork.actingChildFor(helper, p);
                return null;
            });
            com.google.gson.JsonObject args = new com.google.gson.JsonObject();
            args.addProperty("creature", wolf.getStringUUID());
            var r = new com.moddingfromamod.agent.tools.TakeMeToTool().call(args);
            if (!r.isError() || !r.toString().contains("REFUSED")) {
                wrong.add("take_me_to went to another player's wolf where player_reach is off: " + r);
            }
            BlockPos now = onServer(server, p::blockPosition);
            if (!now.equals(was[0])) {
                wrong.add("he was moved from " + was[0].toShortString() + " to " + now.toShortString());
            }
            // the control: where visiting is open, the same call takes him there
            com.moddingfromamod.world.WorldRulesService.forTest(com.moddingfromamod.world.WorldRules.ALLOW_ALL);
            var open = new com.moddingfromamod.agent.tools.TakeMeToTool().call(args);
            if (open.isError()) {
                wrong.add("take_me_to refused another player's wolf where player_reach is open: " + open);
                return;
            }
            check(server, p, wolf, false, wrong);
        });
    }

    // ── the Magician

    @GameTest(template = "empty_test", batch = "goToCreatureMagician", timeoutTicks = 60000)
    public static void theMagiciansTakeMeToFindsACreatureByItsName(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtgomagician");
        drive(helper, p, "magician", (server, wrong) -> {
            String about = new com.moddingfromamod.agent.tools.TakeMeToTool().description();
            if (!about.contains("CREATURE near him") || !about.contains("pad")) {
                wrong.add("take_me_to's description does not tell the model it can go to any creature: " + about);
            }
            Mob ghast = put(helper, server, net.minecraft.world.entity.EntityTypes.GHAST, new BlockPos(4, 26, 4), 90f);
            onServer(server, () -> {
                MockPlayerNetwork.actingChildFor(helper, p);
                return null;
            });
            com.google.gson.JsonObject args = new com.google.gson.JsonObject();
            args.addProperty("creature", "the ghast");
            var r = new com.moddingfromamod.agent.tools.TakeMeToTool().call(args);
            LOGGER.info("go-to creature GT magician: {}", r);
            if (r.isError()) {
                wrong.add("take_me_to {creature: the ghast} refused: " + r);
                return;
            }
            check(server, p, ghast, true, wrong);
            // a name nothing near has moves him nowhere
            BlockPos there = onServer(server, p::blockPosition);
            args.addProperty("creature", "the purple snorkelwhale");
            var none = new com.moddingfromamod.agent.tools.TakeMeToTool().call(args);
            if (none.isError() || !none.toString().contains("not moved")
                    || !onServer(server, p::blockPosition).equals(there)) {
                wrong.add("a creature nobody has near moved him or said nothing: " + none);
            }
        });
    }

    // ── the replay command a taught button or a served wish runs

    @GameTest(template = "empty_test", batch = "goToCreatureWishvisit", timeoutTicks = 60000)
    public static void wishvisitReplaysACreatureTripTheSameWay(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtgovisitcmd");
        ServerPlayer owner = MockPlayerNetwork.inLevel(helper, "gtgovisitown");
        floor(helper);
        drive(helper, p, "wishvisit", (server, wrong) -> {
            for (String cmd : List.of("wishvisit nearby:minecraft:ghast", "wishvisit the iron golem",
                    "wishvisit 0f6a2c1e-0000-4000-8000-000000000446")) {
                if (!com.moddingfromamod.wish.CommandGuard.isAllowed(cmd)) {
                    wrong.add("the command guard refuses '" + cmd + "'");
                }
            }
            // a kind, nearest of it: the ghast twenty up, on a pad at its height
            Mob ghast = put(helper, server, net.minecraft.world.entity.EntityTypes.GHAST, new BlockPos(4, 22, 4), 0f);
            if (!replay(server, p, "nearby:minecraft:ghast", wrong)) {
                return;
            }
            check(server, p, ghast, true, wrong);
            onServer(server, () -> {
                ghast.discard();
                return null;
            });
            // words: the iron golem on the ground
            Mob golem = put(helper, server, net.minecraft.world.entity.EntityTypes.IRON_GOLEM, new BlockPos(4, 2, 4), 0f);
            if (!replay(server, p, "the iron golem", wrong)) {
                return;
            }
            check(server, p, golem, false, wrong);
            onServer(server, () -> {
                golem.discard();
                return null;
            });
            // another player's wolf by its uuid, where player_reach is off: refused, he stays
            Mob wolf = put(helper, server, net.minecraft.world.entity.EntityTypes.WOLF, new BlockPos(4, 2, 4), 0f);
            onServer(server, () -> {
                ((net.minecraft.world.entity.animal.wolf.Wolf) wolf).tame(owner);
                return null;
            });
            com.moddingfromamod.world.WorldRulesService.forTest(com.moddingfromamod.world.WorldRules.parse(
                    "{\"store\":\"world-rules\",\"v\":1,\"world\":\"gt\",\"rules\":[{\"id\":\"r\","
                            + "\"type\":\"player_reach\",\"params\":{\"mode\":\"off\"}}]}", "gt").rules());
            BlockPos was = onServer(server, p::blockPosition);
            int ran = onServer(server, () -> run(server, p, wolf.getStringUUID()));
            if (ran != 0 || !onServer(server, p::blockPosition).equals(was)
                    || com.moddingfromamod.wish.reveal.TravelRing.travelling(p.getUUID())) {
                wrong.add("wishvisit went to another player's wolf where player_reach is off (ran " + ran + ")");
            }
            // and his own, by its uuid, once visiting is open again
            com.moddingfromamod.world.WorldRulesService.forTest(com.moddingfromamod.world.WorldRules.ALLOW_ALL);
            onServer(server, () -> {
                ((net.minecraft.world.entity.animal.wolf.Wolf) wolf).tame(p);
                return null;
            });
            if (replay(server, p, wolf.getStringUUID(), wrong)) {
                check(server, p, wolf, false, wrong);
            }
        });
    }

    /** {@code wishvisit <id>} through the real dispatcher, at a button's permission; its count. Server thread. */
    private static int run(MinecraftServer server, ServerPlayer p, String id) {
        var src = p.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput();
        var parsed = server.getCommands().getDispatcher().parse(com.moddingfromamod.agent.tools.TakeMeToTool.VISIT + " " + id, src);
        try {
            return server.getCommands().getDispatcher().execute(parsed);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    /** Replay {@code id} and wait for the ring to land him; false (and why) when he did not go. */
    private static boolean replay(MinecraftServer server, ServerPlayer p, String id, List<String> wrong) throws Exception {
        int ran = onServer(server, () -> run(server, p, id));
        var trip = onServer(server, () -> com.moddingfromamod.wish.reveal.TravelRing.lastTrip(p.getUUID()));
        if (ran != 1 || trip == null) {
            wrong.add("wishvisit " + id + " did not set off (ran " + ran + ")");
            return false;
        }
        trip.await(com.moddingfromamod.wish.reveal.TravelRing.LANDING_WAIT_MS);
        if (trip.outcome() != com.moddingfromamod.wish.reveal.TravelRing.Outcome.WENT || !trip.ringed()) {
            wrong.add("wishvisit " + id + ": the trip ended " + trip.outcome() + " (" + trip.why() + "), ringed "
                    + trip.ringed());
            return false;
        }
        return true;
    }

    // ── every size

    /** A creature to land beside: its kind, where it is put (relative to the test), and whether it flies. */
    private record Size(EntityType<? extends Mob> type, int y, boolean flies) {
    }

    @GameTest(template = "empty_test", batch = "goToCreatureSizes", timeoutTicks = 60000)
    public static void everySizeLandsInFrontOfItFacingIt(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtgosizes");
        floor(helper);
        List<Size> sizes = List.of(new Size(net.minecraft.world.entity.EntityTypes.RABBIT, 2, false), new Size(net.minecraft.world.entity.EntityTypes.WOLF, 2, false),
                new Size(net.minecraft.world.entity.EntityTypes.IRON_GOLEM, 2, false), new Size(net.minecraft.world.entity.EntityTypes.RAVAGER, 2, false),
                new Size(net.minecraft.world.entity.EntityTypes.WARDEN, 2, false), new Size(net.minecraft.world.entity.EntityTypes.GHAST, 24, true),
                new Size(net.minecraft.world.entity.EntityTypes.PHANTOM, 30, true), new Size(net.minecraft.world.entity.EntityTypes.ENDER_DRAGON, 70, true));
        drive(helper, p, "sizes", (server, wrong) -> {
            onServer(server, () -> {
                MockPlayerNetwork.actingChildFor(helper, p);
                return null;
            });
            List<String> table = new ArrayList<>();
            for (Size s : sizes) {
                Mob m = put(helper, server, s.type(), new BlockPos(4, s.y(), 4), 0f);
                if (m.isMultipartEntity()) {   // its size is its parts', not its main hitbox's
                    String grew = onServer(server, () -> {
                        var all = com.moddingfromamod.wish.WishGo.creatureBox(m);
                        var main = m.getBoundingBox();
                        return all.width() > main.getXsize() + 0.5 || all.depth() > main.getZsize() + 0.5
                                || all.height() > main.getYsize() + 0.5 ? null
                                : "its bounds " + all + " are only its main hitbox " + main;
                    });
                    if (grew != null) {
                        wrong.add(s.type().toShortString() + ": " + grew);
                    }
                }
                BlockPos from = helper.absolutePos(new BlockPos(1, 2, 1));
                onServer(server, () -> {
                    p.teleportTo(from.getX() + 0.5, from.getY() + 100, from.getZ() + 0.5);   // off somewhere, each time
                    return null;
                });
                com.google.gson.JsonObject args = new com.google.gson.JsonObject();
                args.addProperty("creature", m.getStringUUID());
                var r = new com.moddingfromamod.agent.tools.TakeMeToTool().call(args);
                if (r.isError()) {
                    wrong.add(s.type().toShortString() + ": take_me_to refused: " + r);
                } else {
                    table.add(check(server, p, m, s.flies(), from.getX() + 0.5, from.getZ() + 0.5, wrong));
                }
                onServer(server, () -> {
                    m.discard();
                    return null;
                });
            }
            LOGGER.info("[goto-creature] sizes:\n  {}", String.join("\n  ", table));
        });
    }

    // ── the pieces

    interface Body {
        void run(MinecraftServer server, List<String> wrong) throws Exception;
    }

    /** Run {@code body} off the server thread (the tools wait for the trip), then fail with every wrong thing found. */
    private static void drive(GameTestHelper helper, ServerPlayer p, String name, Body body) {
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MinecraftServer server = helper.getLevel().getServer();
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean[] done = {false};
        if (!"reach".equals(name)) {   // an open world: the reach test sets its own
            com.moddingfromamod.world.WorldRulesService.forTest(com.moddingfromamod.world.WorldRules.ALLOW_ALL);
            MockPlayerNetwork.afterTest(helper, () -> com.moddingfromamod.world.WorldRulesService.forTest(null));
        }
        com.moddingfromamod.testing.NoRiseForTest.forPlayer(helper, p);   // the pillar's rise is BuilderMakeGameTest's
        Thread t = new Thread(() -> {
            try {
                body.run(server, wrong);
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                LOGGER.info("go-to creature GT {}: {}", name, wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "go-to-creature-gt-" + name);
        t.setDaemon(true);
        t.start();
        helper.onEachTick(() -> {
            if (done[0] && !wrong.isEmpty()) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(String.join("; ", wrong));
            }
        });
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still going"));
            helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        });
    }

    private static <T> T onServer(MinecraftServer server, Callable<T> c) throws Exception {
        return BuilderAbilityGameTest.onServer(server, c).get(30, TimeUnit.SECONDS);
    }

    /** A stone floor over the test's own ground, so a creature on it has ground to be landed beside. */
    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 9; z++) {
                helper.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
                for (int y = 2; y < 9; y++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
    }

    /**
     * One creature, still (no goals, no gravity), facing {@code yaw}, taken away when the test ends. A creature made of
     * parts lays them out only as it lives (the ender dragon, with no AI, never does): it lives a few ticks first, then
     * is stilled, so its parts are where its body is.
     */
    private static Mob put(GameTestHelper helper, MinecraftServer server, EntityType<? extends Mob> type, BlockPos rel,
                           float yaw) throws Exception {
        Mob m = onServer(server, () -> {
            Mob e = type.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            BlockPos at = helper.absolutePos(rel);
            e.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, 0f);
            e.setYBodyRot(yaw);
            e.setYHeadRot(yaw);
            e.setNoAi(!e.isMultipartEntity());
            e.setNoGravity(true);
            e.setPermanentlyInvulnerable(true);
            e.setPersistenceRequired();
            if (!helper.getLevel().addFreshEntity(e)) {
                return null;
            }
            return e;
        });
        if (m == null) {
            throw new IllegalStateException(type.toShortString() + " could not be put in the world");
        }
        MockPlayerNetwork.afterTest(helper, () -> server.execute(m::discard));
        if (m.isMultipartEntity()) {
            long until = System.currentTimeMillis() + 20_000;
            while (onServer(server, () -> java.util.Arrays.stream(m.getParts()).anyMatch(x -> x.distanceTo(m) > 32))) {
                if (System.currentTimeMillis() > until) {
                    throw new IllegalStateException(type.toShortString() + " never laid its parts out");
                }
                Thread.sleep(20);
            }
            onServer(server, () -> {
                m.setNoAi(true);
                m.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                return null;
            });
        }
        return m;
    }

    private static boolean make(MinecraftServer server, ServerPlayer p, BuilderSpec spec, BuilderAllowlist allow,
                                List<String> wrong) throws Exception {
        BuilderMake.Result r = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p),
                spec, allow, BuilderAbilityGameTest.protocol(), false, false))
                .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
        LOGGER.info("go-to creature GT make: {} {} {}", r.outcome(), r.detail(), r.calls());
        if (r.outcome() != BuilderMake.Outcome.MADE) {
            wrong.add(spec.from() + " was not made: " + r.outcome() + " " + r.detail() + " " + r.calls());
            return false;
        }
        return true;
    }

    /**
     * Where he landed beside {@code m}, judged: outside its bounds (never inside, never under), in front of it, near
     * enough, facing it, at its height; on a glass pad when it flies, on the ground when it does not. Returns one line
     * of the size table.
     */
    private static String check(MinecraftServer server, ServerPlayer p, Mob m, boolean flies, List<String> wrong)
            throws Exception {
        return check(server, p, m, flies, Double.NaN, Double.NaN, wrong);   // single-body creatures: from is unused
    }

    private static String check(MinecraftServer server, ServerPlayer p, Mob m, boolean flies, double fromX,
                                double fromZ, List<String> wrong) throws Exception {
        return onServer(server, () -> {
            var level = p.level();
            String kind = EntityType.getKey(m.getType()).getPath();
            var b = com.moddingfromamod.wish.WishGo.creatureBox(m);
            double x = p.getX();
            double z = p.getZ();
            BlockPos feet = p.blockPosition();
            boolean pad = level.getBlockState(feet.below()).is(Blocks.GLASS);
            double dist = CreatureLanding.distance(x, z, b);
            String line = String.format(java.util.Locale.ROOT,
                    "%s bounds %.1fx%.1fx%.1f feet y %.1f | he stands %.1f,%.1f,%.1f | %.1f blocks from its middle | %s",
                    kind, b.width(), b.height(), b.depth(), b.minY(), x, p.getY(), z, dist, pad ? "pad" : "ground");
            if (level != m.level()) {
                wrong.add(kind + ": he is in another dimension");
                return line;
            }
            var him = new CreatureLanding.Box(x - 0.3, p.getY(), z - 0.3, x + 0.3, p.getY() + 1.8, z + 0.3);
            if (b.overOrUnder(him.minX(), him.minZ()) || b.overOrUnder(him.maxX(), him.maxZ())
                    || b.overOrUnder(him.minX(), him.maxZ()) || b.overOrUnder(him.maxX(), him.minZ())) {
                wrong.add(kind + ": he is inside or under it: " + line);
            }
            double edge = Math.hypot(Math.max(0, Math.max(b.minX() - x, x - b.maxX())),
                    Math.max(0, Math.max(b.minZ() - z, z - b.maxZ())));
            if (edge > CreatureLanding.MAX_GAP + 1.5) {
                wrong.add(kind + ": he is " + (int) edge + " blocks from its edge, too far to look related: " + line);
            }
            // a creature of parts (the dragon) has no front that means much, so he lands on the side he came from
            double fx = m.isMultipartEntity() ? fromX - b.centreX() : -Math.sin(Math.toRadians(m.getYRot()));
            double fz = m.isMultipartEntity() ? fromZ - b.centreZ() : Math.cos(Math.toRadians(m.getYRot()));
            if ((x - b.centreX()) * fx + (z - b.centreZ()) * fz <= 0) {
                wrong.add(kind + (m.isMultipartEntity() ? ": he is on the far side from where he came: "
                        : ": he is behind it, not in front: ") + line);
            }
            float want = com.moddingfromamod.marshal.Landing.yawTowards(x, z, b.centreX(), b.centreZ());
            float off = Math.abs(net.minecraft.util.Mth.wrapDegrees(p.getYRot() - want));
            if (off > 10) {
                wrong.add(kind + ": he faces " + (int) off + " degrees away from it: " + line);
            }
            if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    || !level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) {
                wrong.add(kind + ": he stands inside a block: " + line);
            }
            if (flies) {
                if (!pad || Math.abs(p.getY() - Math.floor(b.minY())) > 0.01) {
                    wrong.add(kind + ": flying, he is not on a pad at its height: " + line);
                }
            } else if (pad || Math.abs(p.getY() - b.minY()) > 1.01
                    || level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()) {
                wrong.add(kind + ": on the ground, he is not on the ground beside it: " + line);
            }
            return line;
        });
    }
}
