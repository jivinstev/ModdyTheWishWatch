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
import net.neoforged.neoforge.event.DefaultDataComponentsBoundEvent;

/**
 * <b>Hands the game's items to {@link ItemBases}</b> (#234), once the items' default components are bound. On 26.1 they
 * are bound when the server loads its data, not at common setup ({@code Components not bound yet} there), so this
 * listens on {@code NeoForge.EVENT_BUS} for {@link DefaultDataComponentsBoundEvent}. The Minecraft-facing half:
 * which items exist, and each one's rarity. It leaves out only what the game itself keeps for operators: an item that
 * places a game-master block (command, structure, jigsaw, test blocks), the debug stick, and a block nobody can break
 * (bedrock, barriers, light blocks), whose wand would put down blocks no player could take away again. Every other
 * rule is {@link ItemBases}'s, where a test can reach it.
 */
public final class ItemBaseRegistry {

    private ItemBaseRegistry() {
    }

    public static void onComponentsBound(DefaultDataComponentsBoundEvent event) {
        if (event.shouldUpdateStaticData()) {
            load();
        }
    }

    static void load() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR || item instanceof GameMasterBlockItem || item instanceof DebugStickItem) {
                continue;
            }
            if (item instanceof BlockItem b && b.getBlock().defaultDestroyTime() < 0) {
                continue;
            }
            Rarity r = item.components().getOrDefault(DataComponents.RARITY, Rarity.COMMON);
            out.put(BuiltInRegistries.ITEM.getKey(item).toString(), r.name().toLowerCase(Locale.ROOT));
        }
        ItemBases.setRegistry(out);
    }
}
