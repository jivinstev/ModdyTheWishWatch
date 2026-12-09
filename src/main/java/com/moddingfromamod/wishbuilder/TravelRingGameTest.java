package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.reveal.Fx;
import com.moddingfromamod.wish.reveal.TravelPlan;
import com.moddingfromamod.wish.reveal.TravelRing;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * <b>Gate B for the Go somewhere ring</b> ({@link TravelRing}): what a headless server can check. Each end is drawn in
 * its own dimension and both are gone after; he lands where he was aimed, beside a target that moved, in the nearest safe
 * spot to an unsafe one or not at all, and in a far, unloaded place once it has loaded; a trip called off (the server
 * stopping) moves nobody and leaves nothing; and with the kill switch off he goes at once, as before, with no ring.
 * How it looks is Gate C's. Every count is of this test's own trip's tag.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class TravelRingGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private static final String BATCH = "travelRing";

    private TravelRingGameTest() {
    }

    /** This trip's displays left in both its levels. */
    private static int left(TravelRing.Trip t) {
        return Fx.count(t.departureLevel(), t.tag()) + Fx.count(t.arrivalLevel(), t.tag());
    }

    /**
     * The video's trip, through the real Builder make and {@code take_me_to}: the Overworld to the End and back. Each
     * end is drawn whole in its own dimension (the departure ring where he stood, the arrival ring at the landing), he
     * stands on the End's platform, and both rings are gone after each trip.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 60000)
    public static void toTheEndAndBackEachEndIsWholeInItsOwnDimension(GameTestHelper helper) {
        BuilderAllowlist allow = BuilderAllowlist.REVIEWED;
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtring");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, p);
        var server = helper.getLevel().getServer();
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            long rise = BuilderMake.riseMillis;
            BuilderMake.riseMillis = 0;
            try {
                BuilderSpec end = BuilderSpec.read(com.google.gson.JsonParser.parseString(
                        "{\"builder\":1,\"kind\":\"go_to\",\"from\":\"dimension:minecraft:the_end\"}").getAsJsonObject());
                if (!make(server, p, end, allow, wrong)) {
                    return;
                }
                check(server, p, Level.OVERWORLD, Level.END, wrong);
                if (!wrong.isEmpty()) {
                    return;
                }
                BuilderSpec home = BuilderSpec.read(com.google.gson.JsonParser.parseString(
                        "{\"builder\":1,\"kind\":\"go_to\",\"from\":\"dimension:minecraft:overworld\"}").getAsJsonObject());
                if (!make(server, p, home, allow, wrong)) {
                    return;
                }
                check(server, p, Level.END, Level.OVERWORLD, wrong);
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                BuilderMake.riseMillis = rise;
                LOGGER.info("travel ring GT: {}", wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "travel-ring-gt");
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

    /** One trip's ends, and that both are gone soon after he landed. Off the server thread. */
    private static void check(net.minecraft.server.MinecraftServer server, ServerPlayer p,
                              net.minecraft.resources.ResourceKey<Level> from,
                              net.minecraft.resources.ResourceKey<Level> to, List<String> wrong) throws Exception {
        TravelRing.Trip trip = BuilderAbilityGameTest.onServer(server, () -> TravelRing.lastTrip(p.getUUID()))
                .get(10, TimeUnit.SECONDS);
        if (trip == null) {
            wrong.add("no trip was made to " + to.location());
            return;
        }
        if (trip.outcome() != TravelRing.Outcome.WENT) {
            wrong.add("the trip to " + to.location() + " ended " + trip.outcome() + ": " + trip.why());
            return;
        }
        if (trip.departureLevel().dimension() != from || trip.arrivalLevel().dimension() != to) {
            wrong.add("the rings were in " + trip.departureLevel().dimension().location() + " and "
                    + trip.arrivalLevel().dimension().location() + ", not " + from.location() + " and " + to.location());
        }
        if (trip.departureDrawn() != TravelPlan.RING_SEGMENTS || trip.arrivalDrawn() != TravelPlan.RING_SEGMENTS) {
            wrong.add("a ring was not drawn whole: departure " + trip.departureDrawn() + ", arrival "
                    + trip.arrivalDrawn() + " of " + TravelPlan.RING_SEGMENTS);
        }
        String feet = BuilderAbilityGameTest.onServer(server, () -> {
            if (p.level().dimension() != to) {
                return "he is in " + p.level().dimension().location() + ", not " + to.location();
            }
            BlockPos f = p.blockPosition();
            var level = p.level();
            if (!level.getBlockState(f).getCollisionShape(level, f).isEmpty()
                    || !level.getBlockState(f.above()).getCollisionShape(level, f.above()).isEmpty()) {
                return "he stands inside a block at " + f.toShortString();
            }
            return null;
        }).get(10, TimeUnit.SECONDS);
        if (feet != null) {
            wrong.add(feet);
        }
        long until = System.currentTimeMillis() + 15_000;
        while (!trip.over() && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }
        int left = BuilderAbilityGameTest.onServer(server, () -> left(trip)).get(10, TimeUnit.SECONDS);
        if (!trip.over() || left != 0) {
            wrong.add("the rings of the trip to " + to.location() + " outlived it: over=" + trip.over() + ", " + left
                    + " display(s) left");
        }
    }

    private static boolean make(net.minecraft.server.MinecraftServer server, ServerPlayer p, BuilderSpec spec,
                                BuilderAllowlist allow, List<String> wrong) throws Exception {
        BuilderMake.Result r = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p),
                spec, allow, BuilderAbilityGameTest.protocol(), false, false))
                .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
        if (r.outcome() != BuilderMake.Outcome.MADE) {
            wrong.add(spec.from() + " was not made: " + r.outcome() + " " + r.detail() + " " + r.calls());
            return false;
        }
        return true;
    }

    /** Going to someone who walks off mid-trip: he lands beside where they are when he lands, not where they were. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aFriendWhoMovesIsLandedBeside(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer ava = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtringava");
        ServerPlayer sam = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtringsam");
        BlockPos a = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos s = helper.absolutePos(new BlockPos(7, 2, 1));
        ava.teleportTo(a.getX() + 0.5, a.getY(), a.getZ() + 0.5);
        sam.teleportTo(s.getX() + 0.5, s.getY(), s.getZ() + 0.5);
        TravelRing.Trip[] trip = new TravelRing.Trip[1];
        helper.startSequence()
                .thenExecute(() -> trip[0] = TravelRing.go(ava, level, sam.getX(), sam.getY(), sam.getZ() - 1,
                        0f, 0f, sam, null))
                .thenExecuteAfter(3, () -> sam.teleportTo(s.getX() + 0.5, s.getY(), s.getZ() + 6.5))
                .thenWaitUntil(() -> helper.assertTrue(trip[0].outcome() != TravelRing.Outcome.TRAVELLING,
                        Component.literal("still travelling")))
                .thenExecute(() -> {
                    helper.assertTrue(trip[0].outcome() == TravelRing.Outcome.WENT,
                            Component.literal("the trip ended " + trip[0].outcome() + ": " + trip[0].why()));
                    double near = ava.distanceTo(sam);
                    helper.assertTrue(near <= 3, Component.literal("she landed " + (int) near
                            + " blocks from him: aimed where he was, not where he is"));
                })
                .thenWaitUntil(() -> helper.assertTrue(trip[0].over() && left(trip[0]) == 0,
                        Component.literal("the rings outlived the trip: " + left(trip[0]) + " left")))
                .thenSucceed();
    }

    /**
     * A landing inside a wall is moved to the nearest safe spot; one where nothing within reach is safe (the whole plot
     * filled with stone) does not move him at all, says so, and leaves nothing behind.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void anUnsafeLandingIsMovedToSafetyOrNotTakenAtAll(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtringwall");
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 7));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        BlockPos wall = helper.absolutePos(new BlockPos(4, 2, 2));
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(wall.above(), Blocks.STONE.defaultBlockState());
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () -> {
            level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(wall.above(), Blocks.AIR.defaultBlockState());
        });
        TravelRing.Trip[] trip = new TravelRing.Trip[2];
        BlockPos[] box = new BlockPos[2];
        helper.startSequence()
                .thenExecute(() -> trip[0] = TravelRing.go(p, level, wall.getX() + 0.5, wall.getY(), wall.getZ() + 0.5,
                        0f, 0f))
                .thenWaitUntil(() -> helper.assertTrue(trip[0].outcome() != TravelRing.Outcome.TRAVELLING,
                        Component.literal("still travelling")))
                .thenExecute(() -> {
                    helper.assertTrue(trip[0].outcome() == TravelRing.Outcome.WENT,
                            Component.literal("a wall with open ground beside it: " + trip[0].outcome() + " " + trip[0].why()));
                    BlockPos f = p.blockPosition();
                    helper.assertTrue(level.getBlockState(f).getCollisionShape(level, f).isEmpty()
                                    && level.getBlockState(f.above()).getCollisionShape(level, f.above()).isEmpty(),
                            Component.literal("he was put inside a block at " + f.toShortString()));
                    helper.assertTrue(f.distManhattan(wall) <= 3 * TravelPlan.SEARCH_RADIUS,
                            Component.literal("he was put far from where he was aimed: " + f.toShortString()));
                })
                // nowhere within reach is safe: fill a box of stone the search cannot get out of
                .thenExecute(() -> {
                    BlockPos c = helper.absolutePos(new BlockPos(4, 4, 4)).offset(0, 40, 0);
                    box[0] = c.offset(-TravelPlan.SEARCH_RADIUS, -TravelPlan.SEARCH_RADIUS, -TravelPlan.SEARCH_RADIUS);
                    box[1] = c.offset(TravelPlan.SEARCH_RADIUS, TravelPlan.SEARCH_RADIUS + 1, TravelPlan.SEARCH_RADIUS);
                    BlockPos.betweenClosed(box[0], box[1]).forEach(b ->
                            level.setBlock(b, Blocks.STONE.defaultBlockState(), 2));
                    com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () ->
                            BlockPos.betweenClosed(box[0], box[1]).forEach(b ->
                                    level.setBlock(b, Blocks.AIR.defaultBlockState(), 2)));
                    p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
                    trip[1] = TravelRing.go(p, level, c.getX() + 0.5, c.getY(), c.getZ() + 0.5, 0f, 0f);
                })
                .thenWaitUntil(() -> helper.assertTrue(trip[1].outcome() != TravelRing.Outcome.TRAVELLING,
                        Component.literal("still travelling")))
                .thenExecute(() -> {
                    helper.assertTrue(trip[1].outcome() == TravelRing.Outcome.STAYED_UNSAFE,
                            Component.literal("inside solid stone: " + trip[1].outcome()));
                    helper.assertTrue(p.blockPosition().equals(start),
                            Component.literal("he was moved though nowhere was safe: " + p.blockPosition().toShortString()));
                })
                .thenWaitUntil(() -> helper.assertTrue(trip[1].over() && left(trip[1]) == 0 && left(trip[0]) == 0,
                        Component.literal("the rings outlived the trips")))
                .thenSucceed();
    }

    /** A landing far off in chunks nobody has loaded: he waits in the closed ring, then lands there. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 1200)
    public static void aFarUnloadedLandingLoadsThenHeLands(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtringfar");
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        BlockPos far = start.offset(0, 0, 30_000);
        TravelRing.Trip[] trip = new TravelRing.Trip[1];
        boolean[] wasUnloaded = new boolean[1];
        helper.startSequence()
                .thenExecute(() -> {
                    wasUnloaded[0] = !level.isPositionEntityTicking(far);
                    // ground to land on, whatever this world generates there (loads the chunk, but nothing ticks it)
                    level.setBlockAndUpdate(far.below(), Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(far, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(far.above(), Blocks.AIR.defaultBlockState());
                    com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                            () -> level.setBlockAndUpdate(far.below(), Blocks.AIR.defaultBlockState()));
                    trip[0] = TravelRing.go(p, level, far.getX() + 0.5, far.getY(), far.getZ() + 0.5, 0f, 0f);
                })
                .thenWaitUntil(() -> helper.assertTrue(trip[0].outcome() != TravelRing.Outcome.TRAVELLING,
                        Component.literal("still travelling (ready at " + trip[0].readyAt() + ")")))
                .thenExecute(() -> {
                    helper.assertTrue(wasUnloaded[0], Component.literal("premise: the far landing was already loaded"));
                    helper.assertTrue(trip[0].outcome() == TravelRing.Outcome.WENT,
                            Component.literal("the far trip ended " + trip[0].outcome() + ": " + trip[0].why()));
                    helper.assertTrue(trip[0].goTick() >= TravelPlan.GO && trip[0].readyAt() >= 0,
                            Component.literal("he went before the landing was ready: go " + trip[0].goTick()
                                    + ", ready " + trip[0].readyAt()));
                    helper.assertTrue(Math.abs(p.getZ() - (far.getZ() + 0.5)) < 6,
                            Component.literal("he is not at the far landing: z " + (int) p.getZ()));
                    helper.assertTrue(trip[0].departureDrawn() == TravelPlan.RING_SEGMENTS,
                            Component.literal("no closed ring held him while it loaded"));
                })
                .thenWaitUntil(() -> helper.assertTrue(trip[0].over() && left(trip[0]) == 0,
                        Component.literal("the rings outlived the trip")))
                .thenExecute(() -> p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5))
                .thenSucceed();
    }

    /** The server stopping mid-trip calls it off: he is not moved and nothing of either ring is left. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void aTripCalledOffMovesNobodyAndLeavesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtringstop");
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos to = helper.absolutePos(new BlockPos(7, 2, 7));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        TravelRing.Trip[] trip = new TravelRing.Trip[1];
        helper.startSequence()
                .thenExecute(() -> trip[0] = TravelRing.go(p, level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 0f, 0f))
                .thenExecuteAfter(TravelPlan.ARRIVAL_SHOW + 2, () -> {
                    helper.assertTrue(left(trip[0]) > 0, Component.literal("premise: no ring was up mid-trip"));
                    // what the server stopping runs, for this trip alone (others in the batch keep theirs)
                    TravelRing.callOffForTest(trip[0]);
                })
                .thenExecute(() -> {
                    helper.assertTrue(trip[0].outcome() == TravelRing.Outcome.CALLED_OFF,
                            Component.literal("the trip was not called off: " + trip[0].outcome()));
                    helper.assertTrue(p.blockPosition().equals(start), Component.literal("he was moved anyway"));
                    helper.assertTrue(left(trip[0]) == 0, Component.literal(left(trip[0]) + " ring display(s) left"));
                })
                .thenSucceed();
    }

    /** The kill switch: off, he goes at once, as before, with no ring and no wait. Its own batch: the switch is shared. */
    @GameTest(template = "empty_test", batch = "travelRingOff", timeoutTicks = 100)
    public static void withTheSwitchOffHeGoesAtOnceWithNoRing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtringoff");
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos to = helper.absolutePos(new BlockPos(7, 2, 7));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        TravelRing.onForTest(false);
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, TravelRing::resetForTest);
        TravelRing.Trip trip = TravelRing.go(p, level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 0f, 0f);
        helper.assertTrue(trip.outcome() == TravelRing.Outcome.WENT && p.blockPosition().equals(to),
                Component.literal("off: he did not go at once (" + trip.outcome() + ", at "
                        + p.blockPosition().toShortString() + ")"));
        helper.assertTrue(!trip.drawn() && !TravelRing.travelling(p.getUUID()),
                Component.literal("off: a ring was drawn or a trip is still under way"));
        helper.runAfterDelay(TravelPlan.GO + 2, () -> {
            helper.assertTrue(Fx.count(level, trip.tag()) == 0, Component.literal("off: a ring display appeared"));
            helper.succeed();
        });
    }
}
