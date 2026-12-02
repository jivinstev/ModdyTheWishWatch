package com.moddingfromamod.datapack;

import java.lang.reflect.Method;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.datapack.ItemActionAudit.Signal;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/**
 * <b>Every vanilla item that does something of its own on a right-click is in the trigger table</b> (#240). Walks the
 * live item registry, so every version on the ladder runs it against its own items; the decision is
 * {@link ItemActionAudit}'s. Only {@code minecraft:} items: the table and the Builder's any-item pages know vanilla's
 * actions, not another mod's.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class ItemActionAuditGameTest {

    @GameTest(template = "empty_test")
    public static void everyItemWithAClickOfItsOwnIsInTheTriggerTable(GameTestHelper helper) {
        Map<String, Set<Signal>> signals = new LinkedHashMap<>();
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        int vanilla = 0;
        for (Identifier key : BuiltInRegistries.ITEM.keySet()) {
            if (!"minecraft".equals(key.getNamespace())) {
                continue;
            }
            vanilla++;
            Set<Signal> s = signalsOf(BuiltInRegistries.ITEM.getValue(key), player);
            if (!s.isEmpty()) {
                signals.put(key.toString(), s);
            }
        }
        // a walk that found nothing is not a pass
        helper.assertTrue(vanilla > 1000 && signals.size() > 50, Component.literal(
                "the audit saw " + vanilla + " vanilla items and " + signals.size() + " with a signal: the walk is broken"));
        List<String> missing = ItemActionAudit.missing(signals, ItemTriggers::actionOf);
        helper.assertTrue(missing.isEmpty(), Component.literal(ItemActionAudit.report(missing)));
        helper.succeed();
    }

    static Set<Signal> signalsOf(Item item, Player player) {
        Set<Signal> s = EnumSet.noneOf(Signal.class);
        try {
            Method use = item.getClass().getMethod("use", Level.class, Player.class, InteractionHand.class);
            if (use.getDeclaringClass() != Item.class) {
                s.add(Signal.OWN_USE);
            }
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Item.use(Level, Player, InteractionHand) is gone: update the audit", e);
        }
        var c = item.components();
        if (c.has(DataComponents.CONSUMABLE)) {
            s.add(Signal.CONSUMABLE);
        }
        Equippable eq = c.get(DataComponents.EQUIPPABLE);
        // vanilla's own test (Equippable.swapWithEquipmentSlot): a click puts it on only where the PLAYER can wear it,
        // so a horse's armour, a llama's carpet or a happy ghast's harness does nothing on his click
        if (eq != null && eq.swappable() && player.canUseSlot(eq.slot()) && eq.canBeEquippedBy(EntityType.PLAYER)) {
            s.add(Signal.SWAPPABLE_EQUIP);
        }
        if (c.has(DataComponents.BLOCKS_ATTACKS)) {
            s.add(Signal.BLOCKS_ATTACKS);
        }
        // 1.21.11: the base Item.use starts using an item that carries a kinetic weapon (the spears' charge)
        if (c.has(DataComponents.KINETIC_WEAPON)) {
            s.add(Signal.KINETIC_WEAPON);
        }
        return s;
    }
}
