package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.builder.BuildPlan;
import com.moddingfromamod.builder.BuildRegistry;
import com.moddingfromamod.builder.BuildShape;
import com.moddingfromamod.marshal.Landing;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.marshal.Spot;
import com.moddingfromamod.marshal.WishRun;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Every trip Moddy takes a player on rides the Go somewhere ring</b>, not only a wish's {@code take_me_to}
 * ({@code TravelRingGameTest} has those): "take me to my wish" and "take me back" ({@code WishGo}), the Go Home item
 * ({@code item/GoHome}), and a ready-made Go somewhere (a served {@code wishvisit}), which folds its own pillar; a
 * {@code wishvisit} typed by hand is {@code WishVisitGameTest}'s, and Moddy's automatic save (instant, no ring)
 * {@code RespawnGuardGameTest}'s.
 * Each one sets off rather than jumping, both rings are drawn in his own {@link PillarPalette} colour, with no wish's
 * pillar folded unless it is a wish's own trip (even with a wish of his live), he lands where he was going, and
 * what followed the teleport (the "here it is", the way home) waits for the landing. With the kill switch off every one
 * of them goes at once, as before. Which files may still move a player at once is {@code TravelEntryTest}'s (Gate A).
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class TravelEverywhereGameTest {

    private static final String BATCH = "travelEverywhere";

    private TravelEverywhereGameTest() {
    }

    // ---- the ring on --------------------------------------------------------------------------------------------

    /**
     * "Take me to my wish", then "take me back": two trips through the ring. A wish of his is live (it is where he is
     * going), and its pillar is NOT folded into the ring: the trip is his, from a button, not the wish's own tool.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void takeMeToMyWishAndBackRideTheRing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtgoring");
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        // the wish stands in the air over this plot, so the landing needs (and gets) WishGo's glass pad
        BlockPos anchor = helper.absolutePos(new BlockPos(4, 12, 8));
        WishRun run = liveWish(helper, p, "a castle in the sky", anchor);
        var landing = Landing.standOff(anchor.getX(), anchor.getY(), anchor.getZ(), p.getX(), p.getZ());
        Vec3 there = new Vec3(landing.x(), landing.y(), landing.z());
        BlockPos pad = BlockPos.containing(landing.x(), landing.y(), landing.z()).below();
        MockPlayerNetwork.afterTest(helper, () -> {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setBlockAndUpdate(pad.offset(dx, 0, dz), Blocks.AIR.defaultBlockState());
                }
            }
            p.setPermanentlyInvulnerable(false);
            MockPlayerNetwork.remove(p);
        });
        TravelRing.Trip[] trip = new TravelRing.Trip[2];
        helper.startSequence()
                .thenExecute(() -> {
                    var r = com.moddingfromamod.wish.WishGo.go(p, run.shortId());
                    helper.assertTrue(r == com.moddingfromamod.wish.WishGo.Result.WENT,
                            Component.literal("take me to my wish: " + r));
                    trip[0] = setOff(helper, p, start, "take me to my wish");
                    helper.assertFalse(told(p, "Here it is"),
                            Component.literal("'Here it is!' was said before he got there"));
                })
                .thenWaitUntil(() -> landed(helper, trip[0]))
                .thenExecute(() -> {
                    wentWithBothRings(helper, p, trip[0], there, "take me to my wish");
                    helper.assertTrue(told(p, "Here it is"), Component.literal("he landed and was not told 'Here it is!': "
                            + MockPlayerNetwork.chat(p)));
                })
                .thenWaitUntil(() -> over(helper, trip[0]))
                .thenExecute(() -> {
                    helper.assertTrue(com.moddingfromamod.wish.WishGo.back(p),
                            Component.literal("take me back refused: " + MockPlayerNetwork.chat(p)));
                    trip[1] = setOff(helper, p, BlockPos.containing(p.position()), "take me back");
                })
                .thenWaitUntil(() -> landed(helper, trip[1]))
                .thenExecute(() -> {
                    wentWithBothRings(helper, p, trip[1], Vec3.atBottomCenterOf(start), "take me back");
                    helper.assertTrue(told(p, "Back where you were"),
                            Component.literal("he was not told he is back: " + MockPlayerNetwork.chat(p)));
                })
                .thenWaitUntil(() -> over(helper, trip[1]))
                .thenSucceed();
    }

    /** The Go Home item's trip (what a thrown home pearl or a clicked home button runs): home, through the ring. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 300)
    public static void theGoHomeItemRidesTheRing(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gthomering");
        MockPlayerNetwork.afterTest(helper, () -> MockPlayerNetwork.remove(p));
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos home = helper.absolutePos(new BlockPos(7, 2, 1));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        com.moddingfromamod.compat.Respawn.set(p, helper.getLevel().dimension(), home, 0.0F, true, false);
        TravelRing.Trip[] trip = new TravelRing.Trip[1];
        helper.startSequence()
                .thenExecute(() -> {
                    com.moddingfromamod.item.GoHome.sendHome(p);
                    trip[0] = setOff(helper, p, start, "go home");
                })
                .thenWaitUntil(() -> landed(helper, trip[0]))
                .thenExecute(() -> wentWithBothRings(helper, p, trip[0], Vec3.atBottomCenterOf(home), "go home"))
                .thenWaitUntil(() -> over(helper, trip[0]))
                .thenSucceed();
    }

    /**
     * <b>A ready-made Go somewhere folds its own pillar into the ring</b>, as a typed take-me-to does: a served plan
     * (a watch button, a saved or cached wish) that goes somewhere ({@code wishvisit}) runs while its pillar still
     * stands, and the trip takes that pillar. He lands beside the build, where his typed take-me-to lands.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aServedGoSomewhereFoldsItsPillarIntoTheRing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "gtservedgo");
        MockPlayerNetwork.afterTest(helper, () -> MockPlayerNetwork.remove(p));
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        String build = TestIds.id("gt_served_go_");
        BuildRegistry.putInMemoryForProbe(new BuildPlan(build, "Served Go Hut", List.of(
                new BuildShape(BuildShape.Kind.BOX, 0, 0, 0, 1, 1, 1, "minecraft:stone", false))));
        BlockPos hut = helper.absolutePos(new BlockPos(7, 2, 6));
        BuildRegistry.rememberAnchor(build, hut.asLong(), level.dimension());
        var w = com.moddingfromamod.wish.Wish.create("take me to my hut", com.moddingfromamod.wish.WishSource.PRESET,
                System.currentTimeMillis(), p.getUUID(), p.getGameProfile().name(),
                level.dimension().identifier().toString(), p.getX(), p.getY(), p.getZ());
        TravelRing.Trip before = TravelRing.lastTrip(p.getUUID());
        TravelRing.Trip[] trip = new TravelRing.Trip[1];
        // where his typed "take me to my hut" lands from here (its front): the ready-made one lands there too
        var typed = com.moddingfromamod.wish.WishGo.thingLanding(p, build).orElseThrow();
        Vec3 front = new Vec3(typed.x(), typed.y(), typed.z());
        helper.startSequence()
                .thenExecute(() -> com.moddingfromamod.wish.WishExecutor.submit(p, w,
                        new com.moddingfromamod.wish.CommandPlan(List.of(
                                com.moddingfromamod.agent.tools.TakeMeToTool.VISIT + " " + build), "Off you go!", 1)))
                .thenWaitUntil(() -> {
                    TravelRing.Trip t = TravelRing.lastTrip(p.getUUID());
                    helper.assertTrue(t != null && t != before, Component.literal("the served Go somewhere has not set off"));
                    trip[0] = t;
                })
                .thenExecute(() -> helper.assertTrue(trip[0].ringed() && trip[0].foldedAPillar(),
                        Component.literal("a served Go somewhere did not fold its pillar into the ring (ringed "
                                + trip[0].ringed() + ", folded " + trip[0].foldedAPillar() + ")")))
                .thenWaitUntil(() -> landed(helper, trip[0]))
                .thenExecute(() -> wentWithBothRings(helper, p, trip[0], front, "served go", true))
                .thenWaitUntil(() -> over(helper, trip[0]))
                .thenSucceed();
    }

    // ---- the kill switch ----------------------------------------------------------------------------------------

    /**
     * {@code reveal.travelRing off}: every path goes at once, exactly as before, with no ring and no wait. Its own batch:
     * the switch is shared by every test running beside it.
     */
    @GameTest(template = "empty_test", batch = "travelEverywhereOff", timeoutTicks = 200)
    public static void withTheSwitchOffEveryPathGoesAtOnce(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TravelRing.onForTest(false);
        MockPlayerNetwork.afterTest(helper, TravelRing::resetForTest);
        ServerPlayer p = MockPlayerNetwork.asSurvival(MockPlayerNetwork.inLevel(helper, "gtringoffall"));
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos anchor = helper.absolutePos(new BlockPos(4, 12, 8));
        WishRun run = liveWish(helper, p, "a tower in the sky", anchor);
        String build = TestIds.id("gt_ring_off_visit_");
        BuildRegistry.putInMemoryForProbe(new BuildPlan(build, "Ring Off Hut", List.of(
                new BuildShape(BuildShape.Kind.BOX, 0, 0, 0, 1, 1, 1, "minecraft:stone", false))));
        BlockPos hut = helper.absolutePos(new BlockPos(7, 2, 4));
        BuildRegistry.rememberAnchor(build, hut.asLong(), level.dimension());
        var landing = Landing.standOff(anchor.getX(), anchor.getY(), anchor.getZ(), start.getX() + 0.5,
                start.getZ() + 0.5);
        BlockPos pad = BlockPos.containing(landing.x(), landing.y(), landing.z()).below();
        MockPlayerNetwork.afterTest(helper, () -> {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setBlockAndUpdate(pad.offset(dx, 0, dz), Blocks.AIR.defaultBlockState());
                }
            }
            p.setPermanentlyInvulnerable(false);
            MockPlayerNetwork.remove(p);
        });
        List<String> wrong = new ArrayList<>();

        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        com.moddingfromamod.wish.WishGo.go(p, run.shortId());
        atOnce(p, new Vec3(landing.x(), landing.y(), landing.z()), "take me to my wish", wrong);
        if (!told(p, "Here it is")) {
            wrong.add("take me to my wish: not told 'Here it is!' at once");
        }

        com.moddingfromamod.wish.WishGo.back(p);
        atOnce(p, Vec3.atBottomCenterOf(start), "take me back", wrong);

        BlockPos home = helper.absolutePos(new BlockPos(7, 2, 1));
        com.moddingfromamod.compat.Respawn.set(p, level.dimension(), home, 0.0F, true, false);
        com.moddingfromamod.item.GoHome.sendHome(p);
        atOnce(p, Vec3.atBottomCenterOf(home), "go home", wrong);

        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        var typed = com.moddingfromamod.wish.WishGo.thingLanding(p, build).orElseThrow();   // the typed take-me-to's spot
        level.getServer().getCommands().performPrefixedCommand(
                p.createCommandSourceStack().withPermission(net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER).withSuppressedOutput(), "wishvisit " + build);
        atOnce(p, new Vec3(typed.x(), typed.y(), typed.z()), "wishvisit", wrong);

        helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        helper.succeed();
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    /** A live wish of his, aimed at {@code anchor}; finished when the test ends. */
    private static WishRun liveWish(GameTestHelper helper, ServerPlayer p, String text, BlockPos anchor) {
        UUID id = UUID.randomUUID();
        Marshal.global().submit(id, p.getUUID(), text);
        WishRun run = Marshal.global().assign(TestIds.id("gt-travel-everywhere-"), id);
        run.lockAnchor(new Spot(helper.getLevel().dimension().identifier().toString(), anchor.getX(), anchor.getY(),
                anchor.getZ()));
        MockPlayerNetwork.afterTest(helper, () -> Marshal.global().finish(id));
        return run;
    }

    /** The trip just started: a ring trip under way, and he has not moved yet. */
    private static TravelRing.Trip setOff(GameTestHelper helper, ServerPlayer p, BlockPos from, String what) {
        TravelRing.Trip t = TravelRing.lastTrip(p.getUUID());
        helper.assertTrue(t != null && t.ringed() && t.outcome() == TravelRing.Outcome.TRAVELLING,
                Component.literal(what + ": no ring trip set off (" + (t == null ? "none" : t.outcome() + ", ringed "
                        + t.ringed()) + ")"));
        helper.assertTrue(p.blockPosition().equals(from),
                Component.literal(what + ": he jumped at once to " + p.blockPosition().toShortString()));
        return t;
    }

    private static void landed(GameTestHelper helper, TravelRing.Trip t) {
        helper.assertTrue(t.outcome() != TravelRing.Outcome.TRAVELLING, Component.literal("still travelling"));
    }

    private static void over(GameTestHelper helper, TravelRing.Trip t) {
        helper.assertTrue(t.over() && Fx.count(t.departureLevel(), t.tag()) + Fx.count(t.arrivalLevel(), t.tag()) == 0,
                Component.literal("the rings outlived the trip"));
    }

    /** He went, both rings were drawn whole in his own colour with no pillar folded, and he is where he was going. */
    private static void wentWithBothRings(GameTestHelper helper, ServerPlayer p, TravelRing.Trip t, Vec3 where,
                                          String what) {
        wentWithBothRings(helper, p, t, where, what, false);
    }

    /** As above; {@code folded}: a wish's pillar folded into the departure ring (a served Go somewhere's). */
    private static void wentWithBothRings(GameTestHelper helper, ServerPlayer p, TravelRing.Trip t, Vec3 where,
                                          String what, boolean folded) {
        helper.assertTrue(t.outcome() == TravelRing.Outcome.WENT,
                Component.literal(what + ": the trip ended " + t.outcome() + ": " + t.why()));
        helper.assertTrue(t.drawn() && t.departureDrawn() == TravelPlan.RING_SEGMENTS
                        && t.arrivalDrawn() == TravelPlan.RING_SEGMENTS,
                Component.literal(what + ": both rings were not drawn whole: departure " + t.departureDrawn()
                        + ", arrival " + t.arrivalDrawn() + " of " + TravelPlan.RING_SEGMENTS));
        helper.assertTrue(t.palette() == WishOrbs.paletteOf(p.getUUID()),
                Component.literal(what + ": the ring is " + t.palette().name() + ", not his own "
                        + WishOrbs.paletteOf(p.getUUID()).name()));
        helper.assertTrue(t.foldedAPillar() == folded, Component.literal(what + (folded
                ? ": the wish's pillar was not folded into its ring"
                : ": a wish's pillar was folded into a trip that is not the wish's own")));
        double d = p.position().distanceTo(where);
        helper.assertTrue(d <= 1.2, Component.literal(what + ": he is at " + p.position() + ", " + d + " from " + where));
    }

    /** Off: he is there already, and no ring trip is under way. */
    private static void atOnce(ServerPlayer p, Vec3 where, String what, List<String> wrong) {
        double d = p.position().distanceTo(where);
        if (d > 1.2) {
            wrong.add(what + ": not there at once (" + p.position() + ", " + d + " from " + where + ")");
        }
        TravelRing.Trip t = TravelRing.lastTrip(p.getUUID());
        if (TravelRing.travelling(p.getUUID()) || t == null || t.ringed() || t.drawn()) {
            wrong.add(what + ": a ring trip was made with the switch off");
        }
    }

    private static boolean told(ServerPlayer p, String words) {
        return MockPlayerNetwork.chat(p).stream().anyMatch(l -> l.contains(words));
    }
}
