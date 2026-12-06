package com.moddingfromamod.bag;

import com.moddingfromamod.testing.TestIds;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.rules.WorldRule;
import com.moddingfromamod.rules.WorldRules;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.NextWish;
import com.moddingfromamod.wish.RuleSwitch;
import com.moddingfromamod.wish.RuleSwitchPlan;
import com.moddingfromamod.wish.WishHotbar;
import com.moddingfromamod.wish.WishService;
import java.util.List;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/**
 * #203 step 4: <b>a world rule as an on/off wish</b>, where it runs. A rule he made puts ONE lamp in his Wish Bag; a
 * number key takes it to his hotbar and the cell keeps it; using it switches the rule off and on, never spends it, and
 * its name and picture follow in his hand and in his bag; somebody else's use switches nothing; the bin switches the
 * rule off, keeps it, and forgets the lamp.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class RuleSwitchGameTest {

    private static List<ItemStack> lamps(ServerPlayer p, String recipe) {
        return WishBagGameTest.bag(p).stream().filter(s -> recipe.equals(WishHotbar.recipeOf(s))).toList();
    }

    private static boolean shows(ItemStack s, boolean on) {
        String icon = WishHotbar.iconOf(s);
        return s.getHoverName().getString().equals(RuleSwitchPlan.name("Cookie cloud", on))
                && icon != null && icon.contains(RuleSwitchPlan.icon(on));
    }

    private static void rest(ServerPlayer p, ItemStack s) {
        p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(s));
    }

    @GameTest(template = "empty_test", batch = "ruleSwitch", timeoutTicks = 300)
    public static void aRulesLampSwitchesItOffAndOnAndTheBinTurnsItOff(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = WishBagGameTest.child(helper, "mfam-rule-lamp", true);
        ServerPlayer other = WishBagGameTest.child(helper, "mfam-rule-other", true);
        NextWish.quietForTest(p.getUUID());
        var server = p.level().getServer();
        String rule = TestIds.id("gt_lamp_");
        String recipe = RuleSwitchPlan.recipe(rule);
        int bin = WishBagPages.BIN_SLOT;
        try {
            WorldRules.put(server, WorldRule.parse(JsonParser.parseString("{\"name\":\"" + rule
                    + "\",\"when\":\"sunrise\",\"do\":[\"time query daytime\"]}").getAsJsonObject()));
            helper.assertTrue(RuleSwitch.pin(server, p.getUUID(), rule, "Cookie cloud"), Component.literal("control: the lamp was pinned"));
            helper.assertFalse(RuleSwitch.pin(server, p.getUUID(), rule, "Cookie cloud"), Component.literal("one lamp, never a second"));
            List<ItemStack> inBag = lamps(p, recipe);
            helper.assertTrue(inBag.size() == 1 && inBag.get(0).getCount() == 1 && shows(inBag.get(0), true),
                    Component.literal("one lit lamp in his bag: " + inBag));

            // a number key takes it to the hotbar; the cell keeps its one
            helper.assertTrue(WishBagMenu.open(p) && p.containerMenu instanceof WishBagMenu, Component.literal("the bag opened"));
            var menu = p.containerMenu;
            menu.clicked(0, 4, ContainerInput.SWAP, p);
            ItemStack held = p.getInventory().getItem(4);
            helper.assertTrue(recipe.equals(WishHotbar.recipeOf(held)) && held.getCount() == 1,
                    Component.literal("a lamp of one in hotbar slot 5: " + held));
            helper.assertTrue(lamps(p, recipe).size() == 1 && lamps(p, recipe).get(0).getCount() == 1,
                    Component.literal("the bag still holds its one: " + WishBagGameTest.bag(p)));
            p.closeContainer();

            // use it: off, in his hand and in his bag, and nothing spent
            WishHotbar.Use use = WishHotbar.use(p, held);
            helper.assertTrue(use.used() == WishHotbar.Used.SWITCHED, Component.literal("switched: " + use));
            helper.assertFalse(WorldRules.isOn(server, rule), Component.literal("the rule is off"));
            helper.assertTrue(WorldRules.has(server, rule), Component.literal("and kept"));
            ItemStack now = p.getInventory().getItem(4);
            helper.assertTrue(now.getCount() == 1 && shows(now, false), Component.literal("his hand shows off: " + now.getHoverName().getString()));
            helper.assertTrue(shows(lamps(p, recipe).get(0), false), Component.literal("his bag shows off"));
            helper.assertTrue(WishHotbar.use(p, now).used() == WishHotbar.Used.RESTING,
                    Component.literal("a second press inside the rest switches nothing"));
            helper.assertFalse(WorldRules.isOn(server, rule), Component.literal("still off"));

            // again: on
            rest(p, now);
            helper.assertTrue(WishHotbar.use(p, now).used() == WishHotbar.Used.SWITCHED && WorldRules.isOn(server, rule),
                    Component.literal("used again: on"));
            helper.assertTrue(shows(p.getInventory().getItem(4), true) && shows(lamps(p, recipe).get(0), true),
                    Component.literal("lit again, hand and bag"));

            // somebody else's use switches nothing, and the lamp stays its maker's
            ItemStack given = p.getInventory().getItem(4).copy();
            other.getInventory().setItem(3, given);
            helper.assertTrue(WishHotbar.use(other, other.getInventory().getItem(3)).used() == WishHotbar.Used.NOT_YOURS,
                    Component.literal("another player cannot switch it"));
            helper.assertTrue(WorldRules.isOn(server, rule), Component.literal("still on"));
            helper.assertTrue(p.getStringUUID().equals(WishHotbar.ownerOf(other.getInventory().getItem(3))),
                    Component.literal("still its maker's"));

            // the bin: off, kept, the lamp forgotten from his bag; the one in his hand shows off
            helper.assertTrue(WishBagMenu.open(p) && p.containerMenu instanceof WishBagMenu, Component.literal("the bag opened again"));
            menu = p.containerMenu;
            menu.clicked(0, 0, ContainerInput.PICKUP, p);
            menu.clicked(bin, 0, ContainerInput.PICKUP, p);
            helper.assertTrue(lamps(p, recipe).isEmpty(), Component.literal("binned, out of his bag: " + WishBagGameTest.bag(p)));
            helper.assertTrue(WorldRules.has(server, rule) && !WorldRules.isOn(server, rule),
                    Component.literal("the bin switched the rule off and kept it"));
            helper.assertTrue(shows(p.getInventory().getItem(4), false), Component.literal("the held lamp shows off"));
            p.closeContainer();

            // made again (set_rule again): on, and a fresh lamp in his bag
            WorldRules.put(server, WorldRules.all(server).stream().filter(r -> r.name().equals(rule)).findFirst().orElseThrow());
            helper.assertTrue(WorldRules.isOn(server, rule), Component.literal("set again: on"));
            RuleSwitch.pin(server, p.getUUID(), rule, "Cookie cloud");   // what set_rule does after it
            helper.assertTrue(shows(p.getInventory().getItem(4), true), Component.literal("the held lamp is lit again"));
        } finally {
            WorldRules.remove(server, rule);
            WishBagService.clearForTest(server, p.getUUID());
            WishBagService.clearForTest(server, other.getUUID());
            WishService.forget(p);
            WishBagGameTest.done(p);
            WishBagGameTest.done(other);
        }
        helper.succeed();
    }
}
