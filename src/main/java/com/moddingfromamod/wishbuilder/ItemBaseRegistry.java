package com.moddingfromamod.wishbuilder;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DebugStickItem;
import net.minecraft.world.item.GameMasterBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/**
 * <b>Hands the game's items to {@link ItemBases}</b> (#234), as each server starts. The Minecraft-facing half:
 * which items exist, and each one's rarity. It leaves out only what the game itself keeps for operators: an item that
 * places a game-master block (command, structure, jigsaw, test blocks), the debug stick, and a block nobody can break
 * (bedrock, barriers, light blocks), whose wand would put down blocks no player could take away again. Every other
 * rule is {@link ItemBases}'s, where a test can reach it.
 *
 * <p><b>Why server start, not common setup</b> (#288): reading an item's rarity reads its default components. On
 * 1.21.x they are bound when the items register, but on 26.1 and later they are bound only when a server loads its
 * data, and before that {@code components()} throws {@code Components not bound yet}. {@link ServerAboutToStartEvent}
 * fires on every version after that data has loaded (the dedicated server and the integrated one both load it first),
 * and before {@code ServerStartedEvent}, where the Apprentice warms its trees from this list. Nothing reads
 * {@link ItemBases} before a server is running: every reader is a Builder or Apprentice page, a wish, or a GameTest.
 * A {@code /reload} needs no second read: the rarity is set in code ({@code Item.Properties.rarity}), not by data, so
 * a reload cannot change it. Each server start reads it again, which is the same answer in one game.
 */
public final class ItemBaseRegistry {

    private ItemBaseRegistry() {
    }

    /** On {@code NeoForge.EVENT_BUS}: the server's data is loaded, so every item's components are bound. */
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        load();
    }

    static void load() {
        Map<String, String> out = new LinkedHashMap<>();
        Map<String, String> mods = new LinkedHashMap<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR || item instanceof GameMasterBlockItem || item instanceof DebugStickItem) {
                continue;
            }
            if (item instanceof BlockItem b && b.getBlock().defaultDestroyTime() < 0) {
                continue;
            }
            Rarity r = item.components().getOrDefault(DataComponents.RARITY, Rarity.COMMON);
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            out.put(id, r.name().toLowerCase(Locale.ROOT));
            if (!id.startsWith("minecraft:") && !placesBlockEntity(item)) {
                mods.put(id, triggerOf(item));   // #378: another mod's item, offered by what its own data says
            }
        }
        ItemBases.setRegistry(out, mods);
    }

    /** #378: an item that places a block entity (a chest, a machine) carries no power: its block is its own. */
    static boolean placesBlockEntity(Item item) {
        return item instanceof BlockItem b && b.getBlock() instanceof net.minecraft.world.level.block.EntityBlock;
    }

    /**
     * #378: the trigger an item's own data says, for an item the trigger table does not know (a mod's): its tags (a
     * sword or an axe is hit with, a pickaxe, shovel or hoe mines, and the common {@code c:tools/...} tags a mod uses),
     * then its components (a weapon, a tool, armour in its slot, food); {@code ""} when they say none, and the name and
     * then "held" decide ({@link ItemBases#triggerFor}).
     */
    static String triggerOf(Item item) {
        // The item's tags first: every tool of 1.21.8 is also a weapon by its components, so only the tags (vanilla's,
        // and the common ones a mod puts its tools in) tell a pickaxe from a sword.
        var stack = new net.minecraft.world.item.ItemStack(item);
        if (stack.is(net.minecraft.tags.ItemTags.SWORDS) || stack.is(net.minecraft.tags.ItemTags.AXES)
                || stack.is(net.neoforged.neoforge.common.Tags.Items.MELEE_WEAPON_TOOLS)) {
            return "on_hit";
        }
        if (stack.is(net.minecraft.tags.ItemTags.PICKAXES) || stack.is(net.minecraft.tags.ItemTags.SHOVELS)
                || stack.is(net.minecraft.tags.ItemTags.HOES) || stack.is(net.neoforged.neoforge.common.Tags.Items.MINING_TOOL_TOOLS)) {
            return "on_mine";
        }
        var c = item.components();
        if (c.has(DataComponents.WEAPON)) {
            return "on_hit";
        }
        if (c.has(DataComponents.TOOL)) {
            return "on_mine";
        }
        var eq = c.get(DataComponents.EQUIPPABLE);
        if (eq != null) {
            return switch (eq.slot()) {
                case HEAD -> "worn_head";
                case CHEST -> "worn_chest";
                case LEGS -> "worn_legs";
                case FEET -> "worn_feet";
                default -> "";
            };
        }
        if (c.has(DataComponents.FOOD)) {
            return "on_consume";
        }
        return "";
    }
}
