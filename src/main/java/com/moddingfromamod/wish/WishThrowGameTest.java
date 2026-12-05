package com.moddingfromamod.wish;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.marshal.WatchIcons;
import com.moddingfromamod.marshal.WatchPanel;
import com.moddingfromamod.safety.SafetyGrader;
import com.moddingfromamod.safety.SafetyVerdict;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;

/**
 * <b>Throwing a held wish</b> (#203 step 4, {@link WishThrow}), through the real entry points: a throw flies wearing the
 * wish's picture, is made where it lands (the aim rules a look uses), a lost throw gives a library stack its use back,
 * a wish he was handed is thrown as his own, and a use on a block (the spawn-egg form) is made at that face.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class WishThrowGameTest {

    private WishThrowGameTest() {
    }

    private static void check(GameTestHelper helper, boolean ok, String why) {
        helper.assertTrue(ok, Component.literal(why));
    }

    @GameTest(template = "empty_test", batch = "wishThrow", timeoutTicks = 200)   // a setting seam: its own batch
    public static void aHeldWishIsThrownAndMadeWhereItLands(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        var server = helper.getLevel().getServer();
        SafetyGrader.forTest(t -> SafetyVerdict.fine(SafetyVerdict.Provenance.HAIKU));
        WishThrow.onForTest(null);
        check(helper, WishThrow.on(), "throwing is on unless set off");
        WishThrow.onForTest(true);

        String tag = UUID.randomUUID().toString().substring(0, 6);
        String recipe = "gt203_throw_" + tag;
        List<String> had = LearnedTemplates.savedJsonForTest();
        List<String> with = new ArrayList<>(had);
        with.add("{\"id\":\"" + recipe + "\",\"all\":[\"gt203throw" + tag + "\"],\"ownerId\":\""
                + p.getStringUUID() + "\",\"commands\":[\"say a thrown wish\"]}");
        LearnedTemplates.restoreForTest(with, server);
        helper.testInfo.addListener(new GameTestListener() {
            @Override public void testStructureLoaded(GameTestInfo info) {
            }

            @Override public void testPassed(GameTestInfo info, GameTestRunner runner) {
                end();
            }

            @Override public void testFailed(GameTestInfo info, GameTestRunner runner) {
                end();
            }

            @Override public void testAddedForRerun(GameTestInfo a, GameTestInfo b, GameTestRunner r) {
                end();
            }

            private void end() {
                WishThrow.onForTest(null);
                SafetyGrader.forTest(null);
                LearnedTemplates.restoreForTest(had, server);
                MockPlayerNetwork.remove(p);
            }
        });

        MockPlayerNetwork.withoutChannels(p, () -> {
            WatchPanel.Cell thing = new WatchPanel.Cell(0, WatchPanel.Family.CREATION, WatchPanel.Action.CARD,
                    "Throw " + tag, "Throw " + tag, recipe, "Throw " + tag, WatchIcons.UNKNOWN, List.of());
            var inv = p.getInventory();
            inv.clearContent();
            ItemStack proxy = WishHotbar.proxy(thing, p.getUUID());
            inv.setItem(0, proxy);
            ItemStack held = inv.getItem(0);

            // THROWN: it flies wearing the wish's own picture, and a plain held wish stays in his hand
            WishThrow.Thrown t = WishThrow.toss(p, held);
            check(helper, t.used() == WishHotbar.Used.WISHED && t.wish() instanceof Snowball,
                    "a use in the air throws the wish: " + t);
            Snowball ball = (Snowball) t.wish();
            check(helper, recipe.equals(WishHotbar.recipeOf(ball.getItem())) && WishHotbar.badged(ball.getItem()),
                    "in flight it wears the wish's picture with the badge: " + ball.getItem());
            check(helper, WishThrow.inFlight(ball), "the throw is in flight");
            check(helper, held.getCount() == 1, "a plain held wish is not used up by a throw: " + held.getCount());
            check(helper, WishThrow.toss(p, held).used() == WishHotbar.Used.RESTING, "a resting wish is not thrown again");

            // LANDED: made there, through the aim rules a look uses, and the landing never aims a later wish
            helper.setBlock(new BlockPos(3, 1, 3), net.minecraft.world.level.block.Blocks.STONE);   // something to land on
            helper.setBlock(new BlockPos(3, 2, 3), net.minecraft.world.level.block.Blocks.AIR);
            helper.setBlock(new BlockPos(3, 3, 3), net.minecraft.world.level.block.Blocks.AIR);
            BlockPos floor = helper.absolutePos(new BlockPos(3, 1, 3));
            WishService.Outcome o = WishThrow.land(ball, WishThrowPlan.onBlock(floor.getX(), floor.getY(), floor.getZ(),
                    0, 1, 0));
            check(helper, o == WishService.Outcome.FULFILLING, "it is made where it landed: " + o);
            check(helper, !WishThrow.inFlight(ball) && ball.isRemoved(), "the thrown wish is gone once it has landed");
            check(helper, !WishAimer.hasLanding(p.getUUID()), "the landing is spent by the wish it aimed");
            check(helper, WishThrow.land(ball, WishThrowPlan.onBlock(0, 0, 0, 0, 1, 0)) == null,
                    "a throw lands once: a second landing makes nothing");

            // THE AIM: a landing locks the spot a look at that face would (the air in front, settled)
            WishAimer.landNext(p, WishThrowPlan.onBlock(floor.getX(), floor.getY(), floor.getZ(), 0, 1, 0));
            BlockPos locked = WishAimer.lockAtWishTime(p, null, "gt203");
            check(helper, locked.equals(floor.above()), "a landing on the floor locks the block above it: " + locked
                    + " for " + floor);

            // A LIBRARY STACK spends its use at the throw, and a throw that never lands gives it back, said
            ItemStack library = WishHotbar.libraryStack(proxy);
            library.setCount(16);
            inv.setItem(1, library);
            p.getCooldowns().removeCooldown(WishHotbar.group(recipe));
            WishThrow.Thrown lost = WishThrow.toss(p, inv.getItem(1));
            check(helper, lost.wish() != null && inv.getItem(1).getCount() == 15, "the throw took one of 16: "
                    + inv.getItem(1).getCount());
            check(helper, WishThrow.lost(lost.wish()), "a throw out of reach is lost");
            int back = 0;
            for (int i = 0; i < inv.getContainerSize(); i++) {
                if (recipe.equals(WishHotbar.recipeOf(inv.getItem(i))) && WishHotbar.fromLibrary(inv.getItem(i))) {
                    back += inv.getItem(i).getCount();
                }
            }
            check(helper, back == 16, "the lost throw's use came back: " + back);
            lost.wish().discard();

            // A WISH HE WAS HANDED is his: thrown like his own, and marked his (#203: giving is handing it over)
            p.getCooldowns().removeCooldown(WishHotbar.group(recipe));   // the same recipe rests as one
            ItemStack theirs = WishHotbar.proxy(thing, UUID.randomUUID());
            WishThrow.Thrown handed = WishThrow.toss(p, theirs);
            check(helper, handed.wish() != null && p.getStringUUID().equals(WishHotbar.ownerOf(theirs)),
                    "a wish he was handed is thrown as his: " + handed);
            if (handed.wish() != null) {
                handed.wish().discard();
            }

            // THE SPAWN-EGG FORM: a use on a block makes it at that face
            p.getCooldowns().removeCooldown(WishHotbar.group(recipe));
            WishService.forget(p);   // ten seconds have passed for the world: the limiter's double-click guard is not under test
            WishHotbar.Use placed = WishHotbar.use(p, held, WishThrowPlan.onBlock(floor.getX(), floor.getY(),
                    floor.getZ(), 0, 1, 0));
            check(helper, placed.outcome() == WishService.Outcome.FULFILLING, "a use on a block makes it there: " + placed);
            check(helper, !WishAimer.hasLanding(p.getUUID()), "and leaves no landing behind");
        });
        helper.succeed();
    }

    /** The real flight: thrown straight down onto a block, the impact event lands it there (no direct call). */
    @GameTest(template = "empty_test", batch = "wishThrowFlight", timeoutTicks = 100)
    public static void aThrownWishReallyFliesAndLands(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper);
        helper.setBlock(new BlockPos(1, 1, 1), net.minecraft.world.level.block.Blocks.STONE);
        BlockPos stone = helper.absolutePos(new BlockPos(1, 1, 1));
        p.setPos(stone.getX() + 0.5, stone.getY() + 1, stone.getZ() + 0.5);
        p.setXRot(90f);   // straight down
        WishThrow.onForTest(true);
        WishThrow.LAST_LANDING.remove(p.getUUID());
        helper.testInfo.addListener(new GameTestListener() {
            @Override public void testStructureLoaded(GameTestInfo info) {
            }

            @Override public void testPassed(GameTestInfo info, GameTestRunner runner) {
                end();
            }

            @Override public void testFailed(GameTestInfo info, GameTestRunner runner) {
                end();
            }

            @Override public void testAddedForRerun(GameTestInfo a, GameTestInfo b, GameTestRunner r) {
                end();
            }

            private void end() {
                WishThrow.onForTest(null);
                MockPlayerNetwork.remove(p);
            }
        });
        WatchPanel.Cell thing = new WatchPanel.Cell(0, WatchPanel.Family.CREATION, WatchPanel.Action.CARD,
                "Flight", "Flight", "gt203_flight_" + UUID.randomUUID().toString().substring(0, 6), "Flight",
                WatchIcons.UNKNOWN, List.of());
        WishThrow.Thrown t = WishThrow.toss(p, WishHotbar.proxy(thing, p.getUUID()));
        check(helper, t.wish() != null, "it was thrown: " + t);
        helper.succeedWhen(() -> {
            WishAim.Hit h = WishThrow.LAST_LANDING.get(p.getUUID());
            check(helper, h != null, "the thrown wish has not landed yet");
            check(helper, h.x() == stone.getX() && h.y() == stone.getY() && h.z() == stone.getZ() && h.ny() == 1,
                    "it landed on the top of the stone under him: " + h);
            check(helper, t.wish().isRemoved() && !WishThrow.inFlight(t.wish()), "and is gone, landed once");
        });
    }
}
