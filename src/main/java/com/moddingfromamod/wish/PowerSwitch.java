package com.moddingfromamod.wish;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

import com.moddingfromamod.marshal.WatchIcons;
import com.moddingfromamod.marshal.WatchPanel;
import com.moddingfromamod.player.PlayerPowers;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/**
 * <b>A power on himself as an on/off wish</b>: every power he is given forever ({@code modify_player}: "I don't take
 * fall damage", "make me giant") puts a lamp in his Wish Bag, the same lamp a rule has ({@link RuleSwitch}). One of it,
 * never spent; using it takes the power away and gives it back, at the strength he asked for; its name and picture
 * follow, lit or dark, in his hand and in his bag. Putting it in the bag's bin takes the power away and forgets the
 * lamp. A power is his own, not the world's, so the lamp keeps whether it is on, and only he can switch it. Turning on a
 * power that sets what another sets (giant and tiny, no fall damage and heavy falls) shows the other's lamp off.
 * Server thread.
 */
public final class PowerSwitch {

    private PowerSwitch() {
    }

    /** Where a lamp keeps its state and how strong the power is. */
    static final String ON = "mfam_power_on";
    static final String LEVEL = "mfam_power_level";

    /** The lamp for this power, at this strength and in this state, owned by {@code owner}. */
    public static ItemStack stack(PlayerPowers.Spec spec, PlayerPowers.Level level, boolean on, UUID owner) {
        String title = PowerSwitchPlan.title(spec, level);
        String icon = WatchIcons.sprite(RuleSwitchPlan.icon(on), 0xFFFFFF);
        WatchPanel.Cell cell = new WatchPanel.Cell(0, WatchPanel.Family.CREATION, WatchPanel.Action.WISH,
                title, "", PowerSwitchPlan.recipe(spec.id()), "", icon, List.of());
        ItemStack s = WishHotbar.proxy(cell, owner);
        CustomData data = s.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        tag.putBoolean(ON, on);
        tag.putString(LEVEL, level.name());
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(PowerSwitchPlan.name(spec, level, on))
                .setStyle(Style.EMPTY.withColor(on ? ChatFormatting.YELLOW : ChatFormatting.GRAY).withItalic(false)));
        s.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal("Use it to switch this power " + (on ? "off." : "on."))
                        .setStyle(Style.EMPTY.withColor(ChatFormatting.GRAY).withItalic(false)),
                Component.literal("A power of yours, not a thing.")
                        .setStyle(Style.EMPTY.withColor(ChatFormatting.DARK_GRAY).withItalic(false)))));
        return s;
    }

    /** Is the power this lamp switches on, by the lamp? */
    static boolean isOn(ItemStack stack) {
        CustomData d = stack == null ? null : stack.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBooleanOr(ON, false);
    }

    /** The strength this lamp gives its power at. */
    static PlayerPowers.Level levelOf(ItemStack stack) {
        CustomData d = stack == null ? null : stack.get(DataComponents.CUSTOM_DATA);
        String l = d == null ? "" : d.copyTag().getStringOr(LEVEL, "");
        for (PlayerPowers.Level v : PlayerPowers.Level.values()) {
            if (v.name().equals(l)) {
                return v;
            }
        }
        return PlayerPowers.Level.NORMAL;
    }

    /** This lamp, made again for the state {@code on} (and {@code level}, when not null): same owner, count and mark. */
    static ItemStack restyled(ItemStack was, boolean on, PlayerPowers.Level level) {
        PlayerPowers.Spec spec = PlayerPowers.find(PowerSwitchPlan.powerOf(WishHotbar.recipeOf(was)));
        UUID owner;
        try {
            owner = UUID.fromString(WishHotbar.ownerOf(was));
        } catch (RuntimeException e) {
            return was;
        }
        if (spec == null) {
            return was;
        }
        ItemStack s = stack(spec, level != null ? level : levelOf(was), on, owner);
        if (WishHotbar.fromLibrary(was)) {
            CustomData data = s.get(DataComponents.CUSTOM_DATA);
            CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
            tag.putBoolean(WishHotbar.LIBRARY, true);
            s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        s.setCount(Math.max(1, Math.min(was.getCount(), s.getMaxStackSize())));
        return s;
    }

    /**
     * He was just given {@code spec} forever: its lamp goes in his bag, lit, and every lamp of a power it replaces shows
     * off. When he already has its lamp, every copy is lit at the new strength and nothing is added. Nothing for a
     * reset ("back to your own size", which only darkens the sizes) or when the bag does not apply to him.
     *
     * @return true when a lamp was put in his bag
     */
    public static boolean pin(ServerPlayer sp, PlayerPowers.Spec spec, PlayerPowers.Level level) {
        MinecraftServer server = sp == null ? null : sp.level().getServer();
        if (server == null || spec == null || !WatchPinService.bagApplies(sp)) {
            return false;
        }
        darkenOthers(sp, spec);
        if (!PowerSwitchPlan.hasLamp(spec)) {
            return false;
        }
        String recipe = PowerSwitchPlan.recipe(spec.id());
        if (WishHotbar.inBag(sp, recipe) || WishHotbar.has(sp, recipe)) {
            show(sp, spec.id(), true, level);   // given again: lit, at the strength he asked for now
            return false;
        }
        if (com.moddingfromamod.bag.WishBagService.add(server, sp.getUUID(), stack(spec, level, true, sp.getUUID())) <= 0) {
            return false;
        }
        String line = PowerSwitchPlan.pinned(PowerSwitchPlan.title(spec, level));
        sp.sendSystemMessage(Component.literal(WishFeedback.sweeps(line, "") ? line : PowerSwitchPlan.pinned("Your power")));
        return true;
    }

    /** {@code spec} was taken away from him (not by its lamp): its lamps show off, and are kept. */
    public static void taken(ServerPlayer sp, PlayerPowers.Spec spec) {
        if (sp != null && spec != null && WatchPinService.bagApplies(sp)) {
            show(sp, spec.id(), false, null);
        }
    }

    /** He used a lamp: switch its power. Never spends the lamp. */
    static WishHotbar.Use use(ServerPlayer player, ItemStack stack) {
        if (player.getCooldowns().isOnCooldown(stack)) {
            return new WishHotbar.Use(WishHotbar.Used.RESTING, null);
        }
        player.getCooldowns().addCooldown(stack, WishHotbar.REST_TICKS);   // one switch per press
        if (!player.getStringUUID().equals(WishHotbar.ownerOf(stack))) {
            player.sendSystemMessage(Component.literal(PowerSwitchPlan.NOT_YOURS));
            return new WishHotbar.Use(WishHotbar.Used.NOT_YOURS, null);
        }
        PlayerPowers.Spec spec = PlayerPowers.find(PowerSwitchPlan.powerOf(WishHotbar.recipeOf(stack)));
        if (spec == null) {
            player.sendSystemMessage(Component.literal(PowerSwitchPlan.GONE));
            return new WishHotbar.Use(WishHotbar.Used.SWITCHED, null);
        }
        boolean on = !isOn(stack);
        PlayerPowers.Level level = levelOf(stack);
        apply(player, spec, on, level);
        if (on) {
            darkenOthers(player, spec);
        }
        show(player, spec.id(), on, null);
        if (stack.getCount() > 0 && PowerSwitchPlan.is(WishHotbar.recipeOf(stack))) {
            // the stack in his hand, wherever the event holds it from: the same lamp, lit or dark
            stack.applyComponents(restyled(stack, on, null).getComponentsPatch());
        }
        String line = PowerSwitchPlan.switched(PowerSwitchPlan.title(spec, level), on);
        player.sendSystemMessage(Component.literal(WishFeedback.sweeps(line, "") ? line : (on ? "💡 On." : "💡 Off.")));
        return new WishHotbar.Use(WishHotbar.Used.SWITCHED, null);
    }

    /**
     * It is going in the bin: the power is taken away and every copy he still holds shows it. The words he reads for the
     * power, for what Moddy says.
     */
    static String binned(ServerPlayer player, String recipe) {
        PlayerPowers.Spec spec = PlayerPowers.find(PowerSwitchPlan.powerOf(recipe));
        if (spec == null) {
            return "Your power";
        }
        PlayerPowers.Level level = PlayerPowers.Level.NORMAL;
        boolean on = false;
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            for (ItemStack s : com.moddingfromamod.bag.WishBagService.contents(server, player.getUUID())) {
                if (recipe.equals(WishHotbar.recipeOf(s))) {
                    level = levelOf(s);
                    on = isOn(s);
                }
            }
        }
        if (on) {
            apply(player, spec, false, level);
        }
        show(player, spec.id(), false, null);
        return PowerSwitchPlan.title(spec, level);
    }

    /** Give him the power forever, or take it away: the same change {@code modify_player} makes. */
    private static void apply(ServerPlayer player, PlayerPowers.Spec spec, boolean on, PlayerPowers.Level level) {
        com.moddingfromamod.agent.tools.ModifyPlayerTool.applyOne(player, spec, !on, PlayerPowers.INFINITE, level,
                new ArrayList<>());
        com.moddingfromamod.player.PowerTimers.cancel(player, spec.id());   // switched by hand: it never runs out
    }

    /** Every lamp of a power that sets what {@code spec} sets shows off: {@code spec} replaced it. */
    private static void darkenOthers(ServerPlayer sp, PlayerPowers.Spec spec) {
        for (String id : PlayerPowers.names()) {
            if (PowerSwitchPlan.conflicts(spec, PlayerPowers.find(id))) {
                show(sp, id, false, null);
            }
        }
    }

    /** Every lamp of this power in his inventory, cursor and bag shows {@code on} (at {@code level}, when not null). */
    static int show(ServerPlayer p, String power, boolean on, PlayerPowers.Level level) {
        String recipe = PowerSwitchPlan.recipe(power);
        UnaryOperator<ItemStack> lit = s -> recipe.equals(WishHotbar.recipeOf(s)) ? restyled(s, on, level) : s;
        int n = 0;
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (recipe.equals(WishHotbar.recipeOf(s))) {
                inv.setItem(i, lit.apply(s));
                n++;
            }
        }
        ItemStack carried = p.containerMenu.getCarried();
        if (recipe.equals(WishHotbar.recipeOf(carried))) {
            p.containerMenu.setCarried(lit.apply(carried));
            n++;
        }
        if (p.level().getServer() != null) {
            n += com.moddingfromamod.bag.WishBagService.restyle(p.level().getServer(), p.getUUID(), lit::apply);
        }
        p.containerMenu.broadcastChanges();
        return n;
    }
}
