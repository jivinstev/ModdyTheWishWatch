package com.moddingfromamod.bag;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.NextWish;
import com.moddingfromamod.wish.WishHotbar;
import com.moddingfromamod.wish.WishService;
import java.util.List;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/**
 * #203 step 3: <b>the Wish Bag as the library</b>, where it runs: the real chest, clicked the way a click packet lands.
 * A wish in it is a full stack; taking from it leaves the cell full; putting it back joins its own; a stack taken out
 * spends one per wish made, and a fire that made nothing spends none. With the setting off, the bag is as it was.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class WishBagLibraryGameTest {

    /** A starter's recipe: a cheap, real make (an item), so a fire really makes something. */
    private static final String RECIPE = "starter_jump_boots";

    private static int slotOf(ServerPlayer p, int inventorySlot) {
        var menu = p.containerMenu;
        for (int i = 0; i < menu.slots.size(); i++) {
            if (menu.slots.get(i).container == p.getInventory() && menu.slots.get(i).getContainerSlot() == inventorySlot) {
                return i;
            }
        }
        return -1;
    }

    private static List<ItemStack> wishes(ServerPlayer p) {
        return WishBagGameTest.bag(p).stream().filter(s -> WishHotbar.recipeOf(s) != null).toList();
    }

    @GameTest(template = "empty_test", batch = "bagLibrary", timeoutTicks = 400)
    public static void aWishInTheLibraryIsEndlessAndAHeldStackSpendsOnePerWish(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = WishBagGameTest.child(helper, "mfam-bag-library", true);
        NextWish.quietForTest(p.getUUID());
        try {
            helper.assertTrue(WishHotbar.pinToBag(p.level().getServer(), p.getUUID(), RECIPE, "Jump boots", "minecraft:leather_boots"),
                    Component.literal("control: a wish is pinned in his bag"));

            // ── the library (always on) ─────────────────────────────────────────────────────────
            helper.assertTrue(WishBagMenu.open(p) && p.containerMenu instanceof WishBagMenu,
                    Component.literal("the bag opened"));
            var menu = p.containerMenu;
            helper.assertValueEqual(menu.getSlot(0).getItem().getCount(), WishBagLibrary.STACK,
                    Component.literal("the wish is a full stack: " + menu.getSlot(0).getItem()));

            // pick it up: a stack to hold, and the cell is full again
            menu.clicked(0, 0, ContainerInput.PICKUP, p);
            helper.assertTrue(WishHotbar.fromLibrary(menu.getCarried()) && menu.getCarried().getCount() == WishBagLibrary.STACK,
                    Component.literal("carrying a library stack: " + menu.getCarried()));
            helper.assertTrue(menu.getSlot(0).getItem().getCount() == WishBagLibrary.STACK && wishes(p).size() == 1,
                    Component.literal("the cell filled back up, one wish in the bag: " + WishBagGameTest.bag(p)));

            // put it back on another cell: it joins its own, never a second cell
            menu.clicked(5, 0, ContainerInput.PICKUP, p);
            helper.assertTrue(menu.getCarried().isEmpty() && wishes(p).size() == 1,
                    Component.literal("put back, it joined its own: " + WishBagGameTest.bag(p) + ", carrying " + menu.getCarried()));

            // shift-click it into his inventory: the cell stays full
            menu.clicked(0, 0, ContainerInput.QUICK_MOVE, p);
            int held = -1;
            for (int i = 0; i < 36; i++) {
                if (WishHotbar.fromLibrary(p.getInventory().getItem(i))) {
                    held = i;
                }
            }
            helper.assertTrue(held >= 0 && menu.getSlot(0).getItem().getCount() == WishBagLibrary.STACK,
                    Component.literal("shift-clicked out, and the cell is still full (held in slot " + held + ")"));

            // shift-click it back from his inventory: it leaves his hand and joins its own
            menu.clicked(slotOf(p, held), 0, ContainerInput.QUICK_MOVE, p);
            helper.assertTrue(p.getInventory().getItem(held).isEmpty() && wishes(p).size() == 1,
                    Component.literal("shift-clicked back in: " + p.getInventory().getItem(held) + " / " + WishBagGameTest.bag(p)));

            // a number key takes one to the hotbar; using it makes the thing and spends one
            menu.clicked(0, 4, ContainerInput.SWAP, p);
            ItemStack inHand = p.getInventory().getItem(4);
            helper.assertTrue(WishHotbar.fromLibrary(inHand) && menu.getSlot(0).getItem().getCount() == WishBagLibrary.STACK,
                    Component.literal("a number key took a stack, the cell stayed full: " + inHand));
            p.closeContainer();
            WishHotbar.Use use = WishHotbar.use(p, inHand);
            helper.assertTrue(use.used() == WishHotbar.Used.WISHED, Component.literal("the wish fired: " + use));
            boolean made = use.outcome() == WishService.Outcome.FULFILLING || use.outcome() == WishService.Outcome.PENDING_ESCALATION;
            helper.assertValueEqual(inHand.getCount(), made ? WishBagLibrary.STACK - 1 : WishBagLibrary.STACK,
                    Component.literal("one spent per wish made, none for a refusal (" + use.outcome() + ")"));
            helper.assertTrue(made, Component.literal("control: the starter was made (" + use.outcome() + ")"));
        } finally {
            WishBagService.clearForTest(p.level().getServer(), p.getUUID());
            WishService.forget(p);
            WishBagGameTest.done(p);
        }
        helper.succeed();
    }

    /** Hiding a wish from his watch takes it out of his Wish Bag too; the control is that it was there. */
    @GameTest(template = "empty_test", batch = "bagLibrary", timeoutTicks = 200)
    public static void hidingAWishTakesItOutOfTheBagToo(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = WishBagGameTest.child(helper, "mfam-bag-hide", true);
        NextWish.quietForTest(p.getUUID());
        java.nio.file.Path players = com.moddingfromamod.runtime.RuntimeConfig.playersDir();
        try {
            helper.assertTrue(WishHotbar.pinToBag(p.level().getServer(), p.getUUID(), RECIPE, "Jump boots", "minecraft:leather_boots")
                            && WishHotbar.inBag(p, RECIPE),
                    Component.literal("control: the wish is in his bag"));
            var hid = com.moddingfromamod.wish.WatchMenu.hide(p.level().getServer(), p.getStringUUID(), RECIPE);
            helper.assertTrue(hid == com.moddingfromamod.wish.WatchMenu.Hid.HIDDEN,
                    Component.literal("the starter's tile was hidden: " + hid));
            helper.assertFalse(WishHotbar.inBag(p, RECIPE),
                    Component.literal("hidden from the watch, and still in the bag: " + WishBagGameTest.bag(p)));
        } finally {
            try {
                com.moddingfromamod.wish.WatchHides.unhide(players, p.getStringUUID(), RECIPE);
            } catch (java.io.IOException ignored) {
                // a fresh mock next run: nothing to keep
            }
            WishBagService.clearForTest(p.level().getServer(), p.getUUID());
            WishService.forget(p);
            WishBagGameTest.done(p);
        }
        helper.succeed();
    }

    /**
     * The bin (bottom row): a wish dropped on it, by a click or a hotbar-key swap, is forgotten — off his watch and out
     * of his bag — and the cauldron the vanilla swap handed him is taken back, wherever it landed.
     */
    @GameTest(template = "empty_test", batch = "bagLibrary", timeoutTicks = 200)
    public static void aWishDroppedOnTheBinIsForgottenAndTheBinStays(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = WishBagGameTest.child(helper, "mfam-bag-bin", true);
        NextWish.quietForTest(p.getUUID());
        java.nio.file.Path players = com.moddingfromamod.runtime.RuntimeConfig.playersDir();
        int bin = WishBagPages.BIN_SLOT;
        try {
            helper.assertTrue(WishHotbar.pinToBag(p.level().getServer(), p.getUUID(), RECIPE, "Jump boots", "minecraft:leather_boots"),
                    Component.literal("control: a wish is pinned in his bag"));
            helper.assertTrue(WishBagMenu.open(p) && p.containerMenu instanceof WishBagMenu,
                    Component.literal("the bag opened"));
            var menu = p.containerMenu;
            helper.assertTrue(WishBagMenu.isBin(menu.getSlot(bin).getItem()),
                    Component.literal("the bin is in its cell: " + menu.getSlot(bin).getItem()));

            // a click: pick the wish up, put it on the bin
            menu.clicked(0, 0, ContainerInput.PICKUP, p);
            helper.assertTrue(WishHotbar.recipeOf(menu.getCarried()) != null, Component.literal("carrying the wish"));
            menu.clicked(bin, 0, ContainerInput.PICKUP, p);
            helper.assertTrue(menu.getCarried().isEmpty(),
                    Component.literal("the swap's cauldron was taken back off the cursor: " + menu.getCarried()));
            helper.assertTrue(WishBagMenu.isBin(menu.getSlot(bin).getItem()),
                    Component.literal("the bin is back in its cell: " + menu.getSlot(bin).getItem()));
            helper.assertFalse(WishHotbar.inBag(p, RECIPE), Component.literal("the wish is out of his bag: " + WishBagGameTest.bag(p)));
            helper.assertTrue(com.moddingfromamod.wish.WatchHides.hiddenFor(p.getStringUUID()).contains(RECIPE),
                    Component.literal("and off his watch"));

            // a hotbar-key swap: a held copy of the wish in hotbar slot 3, swapped onto the bin
            com.moddingfromamod.wish.WatchHides.unhide(players, p.getStringUUID(), RECIPE);
            helper.assertTrue(WishHotbar.pinToBag(p.level().getServer(), p.getUUID(), RECIPE, "Jump boots", "minecraft:leather_boots"),
                    Component.literal("control: pinned again"));
            menu.clicked(0, 0, ContainerInput.PICKUP, p);
            p.getInventory().setItem(3, menu.getCarried().copy());
            menu.setCarried(ItemStack.EMPTY);
            menu.clicked(bin, 3, ContainerInput.SWAP, p);
            helper.assertTrue(p.getInventory().getItem(3).isEmpty(),
                    Component.literal("the swap's cauldron was taken back out of hotbar slot 3: " + p.getInventory().getItem(3)));
            helper.assertTrue(WishBagMenu.isBin(menu.getSlot(bin).getItem()), Component.literal("the bin stays"));
            helper.assertFalse(WishHotbar.inBag(p, RECIPE), Component.literal("swapped in: out of his bag too"));

            // and nothing but a wish goes in: a plain item stays on the cursor
            menu.setCarried(new ItemStack(net.minecraft.world.item.Items.DIRT));
            menu.clicked(bin, 0, ContainerInput.PICKUP, p);
            helper.assertTrue(menu.getCarried().is(net.minecraft.world.item.Items.DIRT) && WishBagMenu.isBin(menu.getSlot(bin).getItem()),
                    Component.literal("dirt is refused by the bin: carried " + menu.getCarried()));
            menu.setCarried(ItemStack.EMPTY);
            p.closeContainer();
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                helper.assertFalse(WishBagMenu.isBin(p.getInventory().getItem(i)),
                        Component.literal("a bin cauldron left in his inventory at " + i));
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        } finally {
            try {
                com.moddingfromamod.wish.WatchHides.unhide(players, p.getStringUUID(), RECIPE);
            } catch (java.io.IOException ignored) {
                // a fresh mock next run
            }
            WishBagService.clearForTest(p.level().getServer(), p.getUUID());
            WishService.forget(p);
            WishBagGameTest.done(p);
        }
        helper.succeed();
    }
}
