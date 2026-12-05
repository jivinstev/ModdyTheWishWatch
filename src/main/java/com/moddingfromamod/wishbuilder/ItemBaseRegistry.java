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
