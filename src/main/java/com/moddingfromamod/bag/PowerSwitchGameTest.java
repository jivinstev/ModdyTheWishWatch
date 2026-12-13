package com.moddingfromamod.bag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.google.gson.JsonObject;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.AgentContext;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.tools.ModifyPlayerTool;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.player.PlayerPowers;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.NextWish;
import com.moddingfromamod.wish.PowerSwitchPlan;
import com.moddingfromamod.wish.RuleSwitchPlan;
import com.moddingfromamod.wish.WishHotbar;
import com.moddingfromamod.wish.WishService;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;

/**
 * <b>A power on himself as an on/off wish</b>, where it runs. "I don't take fall damage" is not a world rule: the
 * Magician grants it with {@code modify_player}, and it used to leave nothing in his bag to switch. Each power given
 * forever now puts its own lamp in his Wish Bag (two wishes, two lamps, each named for its power); using one takes
 * that power away and gives it back without touching the other; a power that replaces another (tiny after giant)
 * shows the other's lamp off; somebody else's use switches nothing; the bin takes the power away and forgets the lamp.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class PowerSwitchGameTest {

    private static final String FALL = "no_fall_damage";

    private static List<ItemStack> lamps(ServerPlayer p, String power) {
        String recipe = PowerSwitchPlan.recipe(power);
        return WishBagGameTest.bag(p).stream().filter(s -> recipe.equals(WishHotbar.recipeOf(s))).toList();
    }

    private static boolean shows(ItemStack s, String power, PlayerPowers.Level level, boolean on) {
        String icon = WishHotbar.iconOf(s);
        return s.getHoverName().getString().equals(PowerSwitchPlan.name(PlayerPowers.find(power), level, on))
                && icon != null && icon.contains(RuleSwitchPlan.icon(on));
    }

    private static boolean shows(ItemStack s, String power, boolean on) {
        return shows(s, power, PlayerPowers.Level.NORMAL, on);
    }

    private static void rest(ServerPlayer p, ItemStack s) {
        p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(s));
    }

    private static JsonObject powers(String power, String level) {
        JsonObject o = new JsonObject();
        o.addProperty("powers", power);
        if (level != null) {
            o.addProperty("level", level);
        }
        return o;
    }

    /** Run {@code body} as a wish of {@code child}'s, off the server thread (the tools hop onto it). */
    private static void asWish(ServerPlayer child, Runnable body, AtomicReference<Throwable> err, AtomicBoolean done) {
        UUID wish = UUID.randomUUID();
        String worker = "gt-powerswitch-" + wish;
        Marshal.global().submit(wish, child.getUUID(), "gt power switch");
        Marshal.global().assign(worker, wish);
        Thread t = new Thread(() -> {
            AgentContext.bind(worker);
            try {
                body.run();
            } catch (Throwable e) {
                err.set(e);
            } finally {
                AgentContext.unbind();
                Marshal.global().finish(wish);
                done.set(true);
            }
        }, "gametest-powerswitch");
        t.setDaemon(true);
        t.start();
    }

    @GameTest(template = "empty_test", batch = "powerSwitch", timeoutTicks = 1200)
    public static void eachPowerGivenForeverIsItsOwnLampThatSwitchesIt(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = WishBagGameTest.child(helper, "mfam-power-lamp", true);
        ServerPlayer other = WishBagGameTest.child(helper, "mfam-power-other", true);
        NextWish.quietForTest(p.getUUID());
        Map<String, ToolResult> out = new LinkedHashMap<>();
        AtomicReference<Throwable> err = new AtomicReference<>();
        AtomicBoolean done = new AtomicBoolean();
        AtomicBoolean ran = new AtomicBoolean();
        AtomicReference<String> failed = new AtomicReference<>();
        ModifyPlayerTool tool = new ModifyPlayerTool();
        asWish(p, () -> {
            out.put("jump", tool.call(powers("jump", "super")));       // "I jump super high"
            out.put(FALL, tool.call(powers(FALL, null)));              // "I don't take fall damage"
            out.put("giant", tool.call(powers("giant", null)));
            out.put("tiny", tool.call(powers("tiny", null)));          // replaces giant
            JsonObject timed = powers("glow", null);
            timed.addProperty("seconds", 30);
            out.put("timed", tool.call(timed));
        }, err, done);
        helper.succeedWhen(() -> {
            helper.assertTrue(done.get(), Component.literal("granting"));
            if (ran.compareAndSet(false, true)) {
                try {
                    check(helper, p, other, out, err);
                } catch (RuntimeException e) {
                    failed.set(String.valueOf(e.getMessage()));
                } finally {
                    List<String> did = new ArrayList<>();
                    for (String id : PlayerPowers.names()) {
                        ModifyPlayerTool.applyOne(p, PlayerPowers.find(id), true, PlayerPowers.INFINITE,
                                PlayerPowers.Level.NORMAL, did);
                    }
                    WishBagService.clearForTest(p.level().getServer(), p.getUUID());
                    WishBagService.clearForTest(p.level().getServer(), other.getUUID());
                    WishService.forget(p);
                    WishBagGameTest.done(p);
                    WishBagGameTest.done(other);
                }
            }
            helper.assertTrue(failed.get() == null, Component.literal(String.valueOf(failed.get())));
        });
    }

    private static void check(GameTestHelper helper, ServerPlayer p, ServerPlayer other, Map<String, ToolResult> out,
                              AtomicReference<Throwable> err) {
        helper.assertTrue(err.get() == null, Component.literal("a tool threw: " + err.get()));
        for (Map.Entry<String, ToolResult> e : out.entrySet()) {
            helper.assertTrue(e.getValue() != null && !e.getValue().isError(),
                    Component.literal("modify_player " + e.getKey() + ": " + e.getValue()));
        }

        // two wishes, two lamps, each its own
        helper.assertTrue(lamps(p, "jump").size() == 1 && shows(lamps(p, "jump").get(0), "jump", PlayerPowers.Level.SUPER, true),
                Component.literal("a lit 'Super jump' lamp: " + WishBagGameTest.bag(p)));
        helper.assertTrue(lamps(p, FALL).size() == 1 && shows(lamps(p, FALL).get(0), FALL, true),
                Component.literal("a lit 'No fall damage' lamp beside it: " + WishBagGameTest.bag(p)));
        helper.assertTrue(p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER) == 0.0, Component.literal("falling hurts"));
        // tiny replaced giant: both have lamps, giant's shows off
        helper.assertTrue(lamps(p, "giant").size() == 1 && shows(lamps(p, "giant").get(0), "giant", false),
                Component.literal("giant's lamp shows off once tiny replaced it: " + WishBagGameTest.bag(p)));
        helper.assertTrue(lamps(p, "tiny").size() == 1 && shows(lamps(p, "tiny").get(0), "tiny", true),
                Component.literal("tiny's lamp is lit"));
        helper.assertTrue(lamps(p, "glow").isEmpty(), Component.literal("a timed power runs out by itself: no lamp"));

        // a number key takes the fall lamp to the hotbar
        List<ItemStack> bag = WishBagGameTest.bag(p);
        int at = -1;
        for (int i = 0; i < bag.size(); i++) {
            if (PowerSwitchPlan.recipe(FALL).equals(WishHotbar.recipeOf(bag.get(i)))) {
                at = i;
            }
        }
        helper.assertTrue(WishBagMenu.open(p) && p.containerMenu instanceof WishBagMenu, Component.literal("the bag opened"));
        p.containerMenu.clicked(at, 4, ContainerInput.SWAP, p);
        ItemStack held = p.getInventory().getItem(4);
        helper.assertTrue(PowerSwitchPlan.recipe(FALL).equals(WishHotbar.recipeOf(held)) && held.getCount() == 1,
                Component.literal("the lamp in hotbar slot 5: " + held));
        p.closeContainer();

        // use it: the fall power goes, the jump stays, and nothing is spent
        WishHotbar.Use use = WishHotbar.use(p, held);
        helper.assertTrue(use.used() == WishHotbar.Used.SWITCHED, Component.literal("switched: " + use));
        helper.assertTrue(p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER) == 1.0, Component.literal("falling hurts again"));
        helper.assertTrue(p.getEffect(MobEffects.JUMP_BOOST) != null, Component.literal("the other power is untouched"));
        ItemStack now = p.getInventory().getItem(4);
        helper.assertTrue(now.getCount() == 1 && shows(now, FALL, false), Component.literal("his hand shows off: " + now.getHoverName().getString()));
        helper.assertTrue(shows(lamps(p, FALL).get(0), FALL, false), Component.literal("his bag shows off"));
        helper.assertTrue(shows(lamps(p, "jump").get(0), "jump", PlayerPowers.Level.SUPER, true), Component.literal("the jump lamp is still lit"));
        helper.assertTrue(WishHotbar.use(p, now).used() == WishHotbar.Used.RESTING,
                Component.literal("a second press inside the rest switches nothing"));

        // again: on
        rest(p, now);
        helper.assertTrue(WishHotbar.use(p, now).used() == WishHotbar.Used.SWITCHED
                && p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER) == 0.0, Component.literal("used again: on"));
        helper.assertTrue(shows(p.getInventory().getItem(4), FALL, true) && shows(lamps(p, FALL).get(0), FALL, true),
                Component.literal("lit again, hand and bag"));

        // somebody else's use switches nothing
        other.getInventory().setItem(3, p.getInventory().getItem(4).copy());
        helper.assertTrue(WishHotbar.use(other, other.getInventory().getItem(3)).used() == WishHotbar.Used.NOT_YOURS,
                Component.literal("another player cannot switch it"));
        helper.assertTrue(p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER) == 0.0, Component.literal("still on"));

        // the bin: the power is taken away and the lamp forgotten; the one in his hand shows off
        bag = WishBagGameTest.bag(p);
        for (int i = 0; i < bag.size(); i++) {
            if (PowerSwitchPlan.recipe(FALL).equals(WishHotbar.recipeOf(bag.get(i)))) {
                at = i;
            }
        }
        helper.assertTrue(WishBagMenu.open(p) && p.containerMenu instanceof WishBagMenu, Component.literal("the bag opened again"));
        p.containerMenu.clicked(at, 0, ContainerInput.PICKUP, p);
        p.containerMenu.clicked(WishBagPages.BIN_SLOT, 0, ContainerInput.PICKUP, p);
        helper.assertTrue(lamps(p, FALL).isEmpty(), Component.literal("binned, out of his bag: " + WishBagGameTest.bag(p)));
        helper.assertTrue(p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER) == 1.0,
                Component.literal("the bin took the power away"));
        helper.assertTrue(shows(p.getInventory().getItem(4), FALL, false), Component.literal("the held lamp shows off"));
        helper.assertTrue(lamps(p, "jump").size() == 1, Component.literal("the jump lamp is kept"));
        p.closeContainer();
    }
}
