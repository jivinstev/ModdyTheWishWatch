package com.moddingfromamod.wishbuilder;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import java.util.Locale;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;

/**
 * <b>The game's items reach {@link ItemBases} once a server has started</b> (#288). {@link ItemBaseRegistry} loads on
 * {@code ServerAboutToStartEvent}, not at common setup, because on 26.x an item's components are bound only with a
 * server's data. This proves the list is filled by the time a test runs (a server is running), with each item's real
 * rarity and the operators' items left out, so the Builder's "Any Minecraft item" pages are not empty.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class ItemBaseRegistryGameTest {

    private ItemBaseRegistryGameTest() {
    }

    @GameTest(template = "empty_test", batch = "itemBaseRegistry")
    public static void theGamesItemsAreHandedOverOnceTheServerHasStarted(GameTestHelper helper) {
        helper.assertTrue(!ItemBases.all().isEmpty(),
                Component.literal("no Minecraft items were handed over by the time the server was running"));
        helper.assertTrue(ItemBases.of("minecraft:goat_horn") != null,
                Component.literal("a goat horn is not offered: " + ItemBases.all().size() + " items were"));
        helper.assertTrue(ItemBases.of("minecraft:command_block") == null,
                Component.literal("an operator's command block is offered"));
        helper.assertTrue(ItemBases.of("minecraft:bedrock") == null,
                Component.literal("unbreakable bedrock is offered"));
        // the rarity is the live item's own, read off its (bound) components
        String live = Items.TOTEM_OF_UNDYING.components().getOrDefault(DataComponents.RARITY, Rarity.COMMON)
                .name().toLowerCase(Locale.ROOT);
        String handed = ItemBases.rarity("minecraft:totem_of_undying");
        helper.assertTrue(live.equals(handed) && !ItemBases.COMMON.equals(handed),
                Component.literal("the totem's rarity was handed over as " + handed + ", the game says " + live));
        helper.succeed();
    }
}
