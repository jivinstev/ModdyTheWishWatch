package com.moddingfromamod.bag;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.library.WishLibrary;
import com.moddingfromamod.marshal.WatchPanel;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.NextWish;
import com.moddingfromamod.wish.WatchHides;
import com.moddingfromamod.wish.WatchPinService;
import com.moddingfromamod.wish.WishHotbar;
import com.moddingfromamod.wish.WishService;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/**
 * #360: <b>every Wish Bag starts with the built-in wishes</b>, where it runs: a real join ({@code placeNewPlayer}, the
 * login event every child's join posts), the real bag file, the real bin, a real use. A fresh child gets every one in
 * the library's order; a child whose bag predates the change gets them after his own things, once; a binned one stays
 * gone across a join; and using a seeded wish makes it.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class BagStartersGameTest {

    /** A cheap, real make (an item), so a use really makes something. */
    private static final String MAKE = "starter_jump_boots";

    /** The built-in wishes, in the library's order. */
    private static List<String> library() {
        List<String> out = new ArrayList<>();
        for (var p : WishLibrary.asPresets()) {
            if (p.templateId().startsWith("starter_") && !out.contains(p.templateId())) {
                out.add(p.templateId());
            }
        }
        return out;
    }

    /** Join (again) as the bag-pinned child with this id: the real login. */
    private static ServerPlayer join(GameTestHelper helper, String name, UUID id) {
        WatchPinService.pinBagMockForTest(id);   // before the join, as every real child is
        return MockPlayerNetwork.inLevel(helper, name, id);
    }

    /** Leave: the real logout, which writes his bag. */
    private static void leave(ServerPlayer p) {
        if (p.containerMenu instanceof WishBagMenu) {
            p.closeContainer();
        }
        MockPlayerNetwork.remove(p);
    }

    private static List<String> recipes(ServerPlayer p) {
        List<String> out = new ArrayList<>();
        for (ItemStack s : WishBagService.contents(p.level().getServer(), p.getUUID())) {
            out.add(String.valueOf(WishHotbar.recipeOf(s)));
        }
        return out;
    }

    @GameTest(template = "empty_test", batch = "bagStarters", timeoutTicks = 400)
    public static void aNewChildsBagHoldsEveryBuiltInWishOnceAndABinnedOneStaysGone(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        UUID id = UUID.randomUUID();
        List<String> library = library();
        helper.assertTrue(library.size() == 12, Component.literal("control: the library ships 12 built-in wishes: " + library));
        ServerPlayer p = join(helper, "mfam-bag-new", id);
        NextWish.quietForTest(id);
        ServerPlayer again = null;
        try {
            // a fresh child: every built-in wish, in the library's order, and recorded
            helper.assertValueEqual(recipes(p), library, Component.literal("a new child's bag at his first join"));
            helper.assertValueEqual(WishBagService.seededStarters(p.level().getServer(), id).size(), 12,
                    Component.literal("built-in wishes recorded as given"));

            // bin the first one, the way a click lands
            String binned = library.get(0);
            helper.assertTrue(WishBagMenu.open(p) && p.containerMenu instanceof WishBagMenu, Component.literal("the bag opened"));
            var menu = p.containerMenu;
            menu.clicked(0, 0, ContainerInput.PICKUP, p);
            helper.assertValueEqual(WishHotbar.recipeOf(menu.getCarried()), binned, Component.literal("carrying the first wish"));
            menu.clicked(WishBagPages.BIN_SLOT, 0, ContainerInput.PICKUP, p);
            p.closeContainer();
            helper.assertFalse(recipes(p).contains(binned), Component.literal("binned, and still in the bag: " + recipes(p)));

            // leave and join again: nothing comes back, nothing doubles
            leave(p);
            again = join(helper, "mfam-bag-new", id);
            helper.assertValueEqual(recipes(again), library.subList(1, library.size()),
                    Component.literal("his bag after binning one and joining again"));

            // the same, with his watch's hide cleared: the bag's own record keeps it out
            WatchHides.unhide(com.moddingfromamod.runtime.RuntimeConfig.playersDir(), id.toString(), binned);
            leave(again);
            again = join(helper, "mfam-bag-new", id);
            helper.assertFalse(recipes(again).contains(binned),
                    Component.literal("a binned built-in wish came back from the bag's record: " + recipes(again)));

            // using a seeded wish makes it
            int at = recipes(again).indexOf(MAKE);
            helper.assertTrue(at >= 0 && at < WishBagPages.PER_PAGE, Component.literal(MAKE + " is on page 1: " + at));
            helper.assertTrue(WishBagMenu.open(again), Component.literal("the bag opened again"));
            again.containerMenu.clicked(at, 4, ContainerInput.SWAP, again);
            ItemStack inHand = again.getInventory().getItem(4);
            again.closeContainer();
            helper.assertValueEqual(WishHotbar.recipeOf(inHand), MAKE, Component.literal("took the seeded wish to the hotbar"));
            WishHotbar.Use use = WishHotbar.use(again, inHand);
            helper.assertTrue(use.used() == WishHotbar.Used.WISHED
                            && (use.outcome() == WishService.Outcome.FULFILLING
                                    || use.outcome() == WishService.Outcome.PENDING_ESCALATION),
                    Component.literal("using a seeded wish made it: " + use));
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        } finally {
            ServerPlayer last = again != null ? again : p;
            try {
                WatchHides.unhide(com.moddingfromamod.runtime.RuntimeConfig.playersDir(), id.toString(), library.get(0));
            } catch (java.io.IOException ignored) {
                // a fresh id next run
            }
            if (!last.isRemoved()) {
                WishService.forget(last);
                WatchPinService.unpinMockForTest(last);
                leave(last);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty_test", batch = "bagStarters", timeoutTicks = 200)
    public static void aBagFromBeforeGetsTheBuiltInWishesAfterHisOwnThingsOnce(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        UUID id = UUID.randomUUID();
        List<String> library = library();
        var server = helper.getLevel().getServer();
        // his bag as a Moddy from before this wrote it: his own things, no record of built-in wishes
        WishBagStore old = new WishBagStore(com.moddingfromamod.runtime.RuntimeConfig.playersDir(), id.toString(),
                WishBagService.worldKey(server));
        ItemStack coffee = WishBagGameTest.wished("Hot Coffee");
        ItemStack boots = WishHotbar.proxy(new WatchPanel.Cell(0, WatchPanel.Family.CREATION, WatchPanel.Action.WISH,
                "Jump boots", "", MAKE, "", "minecraft:leather_boots", List.of()), id);
        helper.assertTrue(old.load(server.registryAccess()).isEmpty() && old.save(List.of(coffee, boots), server.registryAccess()),
                Component.literal("control: an old bag was written"));
        ServerPlayer p = join(helper, "mfam-bag-old", id);
        ServerPlayer again = null;
        try {
            List<String> want = new ArrayList<>(List.of("null", MAKE));   // his own, newest first, as they were
            for (String s : library) {
                if (!s.equals(MAKE)) {
                    want.add(s);   // then the built-in wishes in the library's order; one he holds is not doubled
                }
            }
            helper.assertValueEqual(recipes(p), want, Component.literal("an old bag after the next join"));
            helper.assertTrue(WishBagService.contents(server, id).get(0).getHoverName().getString().equals("Hot Coffee"),
                    Component.literal("his own thing is still first"));
            leave(p);
            again = join(helper, "mfam-bag-old", id);
            helper.assertValueEqual(recipes(again), want, Component.literal("the same after a second join: given once"));
        } finally {
            ServerPlayer last = again != null ? again : p;
            if (!last.isRemoved()) {
                WatchPinService.unpinMockForTest(last);
                leave(last);
            }
        }
        helper.succeed();
    }
}
