package com.moddingfromamod.item;

import java.util.ArrayList;
import java.util.List;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.bag.WishBagService;
import com.moddingfromamod.item.delivery.DeliveryPlan.Kind;
import com.moddingfromamod.item.delivery.WishDelivery;
import com.moddingfromamod.item.delivery.WishGiveKindGameTest;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.WishExecutor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * <b>No stack Moddy hands out can disconnect a stock client</b> ({@link StockClientStacks}).
 *
 * <p>On 2026-12-09 the Magician's "magic wand that shoots sparkly fireworks and glows blue" disconnected all three
 * stock 1.21.8 clients on the server ("No value with id 1419"), and its holder could not rejoin while it was in his
 * inventory. Each test sends the stack through the network codec a stock client's inventory packet uses and reads it
 * back, and holds every item id and component type to Minecraft's own: a stock client's registries hold nothing else.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class StockClientStacksGameTest {

    private static final String BATCH = "stockclientstacks";

    /** The wand's give line, exactly as the Magician's pack wrote it (agent-actions.jsonl, wish ef87c82f). */
    static final String WAND_GIVE = "give @s moddingfromamod:wish_item[minecraft:custom_model_data={floats:[10f]},"
            + "minecraft:dyed_color=3842815,minecraft:enchantment_glint_override=true,"
            + "minecraft:custom_name={\"text\":\"Sparkly Blue Wand\",\"color\":\"aqua\",\"italic\":false},"
            + "minecraft:custom_data={WishOnUse:\"sparkle_wand:zap\"}] 1";

    /** The same wand as a Java stack on the mod's own item: what the give line made before the fix. */
    static ItemStack rawWand() {
        ItemStack s = new ItemStack(ModItems.WISH_ITEM.get());
        com.moddingfromamod.compat.ModelData.stamp(s, 10);
        s.set(DataComponents.DYED_COLOR, new DyedItemColor(3842815));
        s.set(DataComponents.CUSTOM_NAME, Component.literal("Sparkly Blue Wand"));
        CompoundTag tag = new CompoundTag();
        tag.putString("WishOnUse", "sparkle_wand:zap");
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }

    /** What a stock client would fail to read in this stack after the codec's round trip, or empty. */
    static List<String> unreadable(GameTestHelper helper, ItemStack stack) {
        var registries = helper.getLevel().registryAccess();
        List<String> out = new ArrayList<>(StockClientStacks.problems(stack, registries));
        ItemStack back = StockClientStacks.roundTrip(stack, registries);
        if (!ItemStack.isSameItemSameComponents(back, stack) || back.getCount() != stack.getCount()) {
            out.add("the round trip changed it: " + stack + " came back as " + back);
        }
        out.addAll(StockClientStacks.problems(back, registries));
        return out;
    }

    /** Every stack he has, the Wish Bag's included. */
    static List<ItemStack> everything(ServerPlayer p) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            out.add(p.getInventory().getItem(i));
        }
        for (int i = 0; i < p.getEnderChestInventory().getContainerSize(); i++) {
            out.add(p.getEnderChestInventory().getItem(i));
        }
        out.addAll(WishBagService.contents(p.level().getServer(), p.getUUID()));
        return out;
    }

    static ItemStack named(ServerPlayer p, String name) {
        for (ItemStack s : everything(p)) {
            if (!s.isEmpty() && s.getHoverName().getString().equals(name)) {
                return s;
            }
        }
        return ItemStack.EMPTY;
    }

    /** The check is not vacuous: the wand as it was handed out is caught, by the codec's own round trip too. */
    @GameTest(template = "empty_test", batch = BATCH)
    public static void theRawWandIsCaught(GameTestHelper helper) {
        List<String> why = StockClientStacks.problems(rawWand(), helper.getLevel().registryAccess());
        helper.assertTrue(why.stream().anyMatch(w -> w.contains("moddingfromamod:wish_item")),
                Component.literal("the wand on the mod's own item passed the stock-client check: " + why));
        ItemStack inBox = new ItemStack(Items.SHULKER_BOX);
        inBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(ItemStack.EMPTY, rawWand())));
        helper.assertFalse(StockClientStacks.problems(inBox, helper.getLevel().registryAccess()).isEmpty(),
                Component.literal("a mod item inside a shulker box passed the check"));
        helper.assertTrue(unreadable(helper, new ItemStack(Items.DIAMOND_SWORD)).isEmpty(),
                Component.literal("a plain diamond sword failed the check"));
        helper.succeed();
    }

    /** The Magician's own give line, through the agent's run_command: he gets the carrier, behaviour and look kept. */
    @GameTest(template = "empty_test", batch = BATCH)
    public static void theMagiciansWandGiveLineHandsOutTheCarrier(GameTestHelper helper) {
        ServerPlayer p = WishGiveKindGameTest.child(helper, "mfam-stock-wand", 3, false);
        MockPlayerNetwork.afterTest(helper, () -> WishGiveKindGameTest.done(p));
        var r = WishExecutor.runOne(p.level().getServer(), p.level(), p.position(), p, WAND_GIVE);
        helper.assertTrue(r.success(), Component.literal("the wand's give failed: " + r.joined()));
        ItemStack wand = named(p, "Sparkly Blue Wand");
        helper.assertFalse(wand.isEmpty(), Component.literal("no wand reached him: " + everything(p)));
        helper.assertTrue(wand.is(Items.LEATHER_HORSE_ARMOR),
                Component.literal("the wand is not on the carrier: " + wand));
        List<String> why = unreadable(helper, wand);
        helper.assertTrue(why.isEmpty(), Component.literal("a stock client could not read the wand: " + why));
        CustomData data = wand.get(DataComponents.CUSTOM_DATA);
        helper.assertTrue(data != null && "sparkle_wand:zap".equals(data.copyTag().getStringOr("WishOnUse", "")),
                Component.literal("the wand lost what it does on use: " + data));
        DyedItemColor colour = wand.get(DataComponents.DYED_COLOR);
        helper.assertTrue(colour != null && colour.rgb() == 3842815,
                Component.literal("the wand lost its blue: " + colour));
        helper.assertTrue(VanillaCarrierAbilities.isCarrier(wand),
                Component.literal("the wand is on the carrier without its mark, so right-click ignores it: " + data));
        helper.succeed();
    }

    /**
     * The guard on the stack, whatever the text said: a mod item handed to a stock client directly (the mod's wish
     * item as a Java stack, and a creature's egg, which the text correction never sees) lands as something it can
     * read. The carrier switch is left as it is: tests in a batch run at once and share it.
     */
    @GameTest(template = "empty_test", batch = BATCH)
    public static void aModItemHandedToAStockClientLandsReadable(GameTestHelper helper) {
        ServerPlayer p = WishGiveKindGameTest.child(helper, "mfam-stock-direct", 3, false);
        MockPlayerNetwork.afterTest(helper, () -> WishGiveKindGameTest.done(p));
        ItemStack egg = new ItemStack(ModItems.WISH_EGG.get());
        egg.set(DataComponents.CUSTOM_NAME, Component.literal("Gt Stock Egg"));
        MockPlayerNetwork.withoutChannels(p, () -> {
            helper.assertTrue(StockClientStacks.isStockClient(p),
                    Component.literal("a player with no channels does not read as a stock client"));
            WishDelivery.give(p, rawWand(), "", Kind.HANDOVER, false);
            WishDelivery.give(p, egg, "", Kind.HANDOVER, false);
        });
        for (String name : List.of("Sparkly Blue Wand", "Gt Stock Egg")) {
            ItemStack got = named(p, name);
            helper.assertFalse(got.isEmpty(), Component.literal(name + " never landed: " + everything(p)));
            List<String> why = unreadable(helper, got);
            helper.assertTrue(why.isEmpty(), Component.literal("a stock client could not read " + name + ": " + why));
        }
        helper.assertTrue(VanillaCarrierAbilities.isCarrier(named(p, "Sparkly Blue Wand")),
                Component.literal("the wand moved onto the carrier without its mark, so right-click ignores it"));
        helper.succeed();
    }

    /** A player already stuck with one: his join cleans his inventory, ender chest and bag before they are sent. */
    @GameTest(template = "empty_test", batch = BATCH)
    public static void aStuckPlayerIsCleanedOnJoin(GameTestHelper helper) {
        ServerPlayer p = WishGiveKindGameTest.child(helper, "mfam-stock-stuck", 3, false);
        MockPlayerNetwork.afterTest(helper, () -> WishGiveKindGameTest.done(p));
        p.getInventory().setItem(4, rawWand());
        p.getEnderChestInventory().setItem(0, new ItemStack(ModItems.WISH_EGG.get()));
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(rawWand())));
        p.getInventory().setItem(5, box);
        int[] changed = new int[1];
        MockPlayerNetwork.withoutChannels(p, () -> changed[0] = StockClientStacks.cleanPlayer(p,
                StockClientStacks.isStockClient(p)));
        helper.assertTrue(changed[0] >= 3, Component.literal("only " + changed[0] + " stacks were cleaned of 3"));
        for (ItemStack s : everything(p)) {
            List<String> why = unreadable(helper, s);
            helper.assertTrue(why.isEmpty(), Component.literal("after his join a stock client still could not read "
                    + s + ": " + why));
        }
        helper.assertTrue(p.getInventory().getItem(4).is(Items.LEATHER_HORSE_ARMOR)
                        && "Sparkly Blue Wand".equals(p.getInventory().getItem(4).getHoverName().getString()),
                Component.literal("the wand was not kept, on the carrier, in its slot: " + p.getInventory().getItem(4)));
        helper.succeed();
    }
}
