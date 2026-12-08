package com.moddingfromamod.wish;

import java.util.List;
import java.util.UUID;

import com.moddingfromamod.marshal.WatchIcons;
import com.moddingfromamod.marshal.WatchPanel;
import com.moddingfromamod.rules.WorldRules;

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
 * <b>A world rule as an on/off wish</b> (#203 step 4): every rule he makes (a Builder rule, or one the Magician set with
 * {@code set_rule}) puts a lamp in his Wish Bag, our own lamp picture on the usual paper stand-in with the Moddy badge.
 * There is one of it and it is never spent; he moves it to his hotbar with the game's own moves. Using it (an item
 * use, never a click in a chest) switches the rule off, and on again; the lamp's name and picture follow, lit or dark,
 * in his hand and in his bag. Putting it in the bag's bin switches the rule off and forgets the lamp: the rule is kept,
 * off, so wishing for it again brings it back. Only the player it was made for can switch it. Server thread.
 */
public final class RuleSwitch {

    private RuleSwitch() {
    }

    /** Is this stack a rule's lamp? */
    public static boolean is(ItemStack stack) {
        return RuleSwitchPlan.is(WishHotbar.recipeOf(stack));
    }

    /** Where a lamp keeps the words he reads for its rule (a Builder rule's name is an id, never words). */
    static final String LABEL = "mfam_rule_label";

    /** The words every Builder rule's lamp was given before rules were named by what they do. */
    static final String SHARED_LABEL = "new rule";

    /**
     * The lamp for this rule, in this state, owned by {@code owner}: a hotbar proxy with the lamp's name and words.
     * {@code label} is what he reads for it; blank reads the rule's own name.
     */
    public static ItemStack stack(String rule, String label, boolean on, UUID owner) {
        String words = label == null || label.isBlank() ? rule : label;
        String recipe = RuleSwitchPlan.recipe(rule);
        String icon = WatchIcons.sprite(RuleSwitchPlan.icon(on), 0xFFFFFF);
        WatchPanel.Cell cell = new WatchPanel.Cell(0, WatchPanel.Family.CREATION, WatchPanel.Action.WISH,
                RuleSwitchPlan.title(words), "", recipe, "", icon, List.of());
        ItemStack s = WishHotbar.proxy(cell, owner);
        CustomData data = s.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        tag.putString(LABEL, words);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(RuleSwitchPlan.name(words, on))
                .setStyle(Style.EMPTY.withColor(on ? ChatFormatting.YELLOW : ChatFormatting.GRAY).withItalic(false)));
        s.set(DataComponents.LORE, new ItemLore(List.of(
                (Component) Component.literal("Use it to switch this rule " + (on ? "off." : "on."))
                        .setStyle(Style.EMPTY.withColor(ChatFormatting.GRAY).withItalic(false)),
                Component.literal("A rule of your world, not a thing.")
                        .setStyle(Style.EMPTY.withColor(ChatFormatting.DARK_GRAY).withItalic(false)))));
        return s;
    }

    /** This lamp, made again for the state {@code on}: the same owner, count and library mark. */
    static ItemStack restyled(ItemStack was, boolean on) {
        return restyled(was, on, null);
    }

    /** …and, when {@code relabel} is not blank, with those words for its rule. */
    static ItemStack restyled(ItemStack was, boolean on, String relabel) {
        String rule = RuleSwitchPlan.ruleOf(WishHotbar.recipeOf(was));
        UUID owner;
        try {
            owner = UUID.fromString(WishHotbar.ownerOf(was));
        } catch (RuntimeException e) {
            return was;
        }
        CustomData had = was.get(DataComponents.CUSTOM_DATA);
        String label = relabel != null && !relabel.isBlank() ? relabel
                : had == null ? "" : had.copyTag().getStringOr(LABEL, "");
        if (SHARED_LABEL.equals(label)) {
            // a lamp from before a Builder rule was named by what it does: every one read "new rule"
            String own = com.moddingfromamod.wishbuilder.BuilderMake.ruleLabelOf(owner, rule);
            label = own.isBlank() ? label : own;
        }
        ItemStack s = stack(rule, label, on, owner);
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
     * A new rule is on, and its lamp goes in his bag. When he already has one (the rule was set again) every copy is
     * lit, and nothing is added. Nothing when the bag does not apply to him (a camera, a mock).
     *
     * @return true when a lamp was put in his bag
     */
    public static boolean pin(MinecraftServer server, UUID who, String rule, String label) {
        ServerPlayer sp = server == null || who == null ? null : server.getPlayerList().getPlayer(who);
        if (sp == null || rule == null || rule.isBlank() || !WatchPinService.bagApplies(sp)) {
            return false;
        }
        String recipe = RuleSwitchPlan.recipe(rule);
        if (WishHotbar.inBag(sp, recipe) || WishHotbar.has(sp, recipe)) {
            show(server, rule, true, label);   // set again: lit, and named as this make names it
            return false;
        }
        if (com.moddingfromamod.bag.WishBagService.add(server, who, stack(rule, label, true, who)) <= 0) {
            return false;
        }
        String line = RuleSwitchPlan.pinned(label == null || label.isBlank() ? rule : label);
        sp.sendSystemMessage(Component.literal(WishFeedback.sweeps(line, "") ? line : RuleSwitchPlan.pinned("")));
        return true;
    }

    /** He used a lamp: switch its rule. Never spends the lamp. */
    static WishHotbar.Use use(ServerPlayer player, ItemStack stack) {
        if (player.getCooldowns().isOnCooldown(stack)) {
            return new WishHotbar.Use(WishHotbar.Used.RESTING, null);
        }
        player.getCooldowns().addCooldown(stack, WishHotbar.REST_TICKS);   // one switch per press
        String rule = RuleSwitchPlan.ruleOf(WishHotbar.recipeOf(stack));
        if (!player.getStringUUID().equals(WishHotbar.ownerOf(stack))) {
            player.sendSystemMessage(Component.literal(RuleSwitchPlan.NOT_YOURS));
            return new WishHotbar.Use(WishHotbar.Used.NOT_YOURS, null);
        }
        MinecraftServer server = player.level().getServer();
        if (!WorldRules.has(server, rule)) {
            player.sendSystemMessage(Component.literal(RuleSwitchPlan.GONE));
            return new WishHotbar.Use(WishHotbar.Used.SWITCHED, null);
        }
        boolean on = !WorldRules.isOn(server, rule);
        try {
            WorldRules.setOn(server, rule, on);
        } catch (IllegalStateException e) {
            player.sendSystemMessage(Component.literal("😕 I couldn't switch that rule just now."));
            return new WishHotbar.Use(WishHotbar.Used.SWITCHED, null);
        }
        show(server, rule, on);
        if (stack.getCount() > 0 && RuleSwitchPlan.is(WishHotbar.recipeOf(stack))) {
            // the stack in his hand, wherever the event holds it from: the same lamp, lit or dark
            stack.applyComponents(restyled(stack, on).getComponentsPatch());
        }
        String line = RuleSwitchPlan.switched(labelOf(stack, rule), on);
        player.sendSystemMessage(Component.literal(WishFeedback.sweeps(line, "") ? line : (on ? "💡 On." : "💡 Off.")));
        return new WishHotbar.Use(WishHotbar.Used.SWITCHED, null);
    }

    /** The words he reads for a lamp's rule: its label, else the rule's name. */
    static String labelOf(ItemStack stack, String rule) {
        CustomData d = stack == null ? null : stack.get(DataComponents.CUSTOM_DATA);
        String l = d == null ? "" : d.copyTag().getStringOr(LABEL, "");
        return l.isBlank() ? rule : l;
    }

    /**
     * It is going in the bin: the rule is switched off (and kept), and every copy he still holds shows it. The words
     * he reads for the rule, for what Moddy says.
     */
    static String binned(ServerPlayer player, String recipe) {
        String rule = RuleSwitchPlan.ruleOf(recipe);
        MinecraftServer server = player.level().getServer();
        String label = rule;
        if (server != null) {
            for (ItemStack s : com.moddingfromamod.bag.WishBagService.contents(server, player.getUUID())) {
                if (recipe.equals(WishHotbar.recipeOf(s))) {
                    label = labelOf(s, rule);
                }
            }
        }
        if (rule != null && server != null && WorldRules.has(server, rule)) {
            try {
                WorldRules.setOn(server, rule, false);
            } catch (IllegalStateException e) {
                // a refused store: nothing to switch, and the lamp is still forgotten
            }
            show(server, rule, false);
        }
        return label;
    }

    /** Every lamp for this rule, in every online player's inventory, cursor and bag, shows {@code on}. */
    static int show(MinecraftServer server, String rule, boolean on) {
        return show(server, rule, on, null);
    }

    /** …relabelled when {@code relabel} is not blank. */
    static int show(MinecraftServer server, String rule, boolean on, String relabel) {
        String recipe = RuleSwitchPlan.recipe(rule);
        int n = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Inventory inv = p.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (recipe.equals(WishHotbar.recipeOf(s))) {
                    inv.setItem(i, restyled(s, on, relabel));
                    n++;
                }
            }
            ItemStack carried = p.containerMenu.getCarried();
            if (recipe.equals(WishHotbar.recipeOf(carried))) {
                p.containerMenu.setCarried(restyled(carried, on, relabel));
                n++;
            }
            n += com.moddingfromamod.bag.WishBagService.restyle(server, p.getUUID(),
                    s -> recipe.equals(WishHotbar.recipeOf(s)) ? restyled(s, on, relabel) : s);
            p.containerMenu.broadcastChanges();
        }
        return n;
    }
}
