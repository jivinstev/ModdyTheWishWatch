package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/**
 * #378, where it runs: another mod's item is offered as a base by what its OWN DATA says ({@link
 * ItemBaseRegistry#triggerOf}, {@link ItemBaseRegistry#placesBlockEntity}). A Gate B server has no other mod, so the
 * classifier is run over the real game's items, where the trigger table already knows the answer: it must agree on
 * every weapon, tool, piece of armour and food it names, and refuse every item that places a block entity.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class ItemBaseRegistryGameTest {

    private ItemBaseRegistryGameTest() {
    }

    @GameTest(template = "empty_test")
    public static void aModsItemIsReadFromItsOwnComponents(GameTestHelper helper) {
        List<String> wrong = new ArrayList<>();
        int compared = 0;
        for (Item item : BuiltInRegistries.ITEM) {
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            if (!id.startsWith("minecraft:")) {
                continue;
            }
            String said = ItemBaseRegistry.triggerOf(item);
            String table = ItemBases.triggerFor(id);
            boolean weaponOrTool = "on_hit".equals(table) || "on_mine".equals(table);
            if (weaponOrTool || (table != null && table.startsWith("worn_") && !id.endsWith("elytra"))) {
                compared++;
                if (!table.equals(said)) {
                    wrong.add(id + ": its data says '" + said + "', the table '" + table + "'");
                }
            }
        }
        for (String id : List.of("minecraft:chest", "minecraft:furnace", "minecraft:hopper", "minecraft:beacon")) {
            Item item = BuiltInRegistries.ITEM.getValue(ResourceLocation.parse(id));
            if (!ItemBaseRegistry.placesBlockEntity(item)) {
                wrong.add(id + " places a block entity and was not seen to");
            }
        }
        for (String id : List.of("minecraft:stick", "minecraft:diamond_sword", "minecraft:stone")) {
            if (ItemBaseRegistry.placesBlockEntity(BuiltInRegistries.ITEM.getValue(ResourceLocation.parse(id)))) {
                wrong.add(id + " was read as placing a block entity");
            }
        }
        helper.assertTrue("on_consume".equals(ItemBaseRegistry.triggerOf(BuiltInRegistries.ITEM.getValue(
                ResourceLocation.parse("minecraft:bread")))), Component.literal("bread is food by its components"));
        helper.assertTrue(compared >= 40, Component.literal("only " + compared + " weapons, tools and armour compared"));
        helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        helper.succeed();
    }
}
