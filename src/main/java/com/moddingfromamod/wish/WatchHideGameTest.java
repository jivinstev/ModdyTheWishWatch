package com.moddingfromamod.wish;

import net.minecraft.network.chat.Component;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.marshal.WatchPanel;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import com.moddingfromamod.testing.gt.GameTestHolder;

/**
 * <b>Hiding a tile off his watch: the shared fixtures.</b> Its one test checked that a thing's page offered "Hide from
 * my watch"; the page is gone (#203 step 4: hiding is {@code /moddy hide} and the Wish Bag's bin), and so is that test.
 * {@link #wand} and {@link #op} stay, for the operator path's test, which lives beside {@code /moddyop}.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class WatchHideGameTest {

    public static final String BATCH = "watch_hide";

    public static ItemStack wand(String name, String feature) {
        ItemStack made = new ItemStack(Items.STICK);
        made.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal(name));
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putString(com.moddingfromamod.item.WishItem.WISH_FEATURE, feature);
        made.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.of(tag));
        return made;
    }

    public static int op(MinecraftServer server, String line) {
        try {
            return server.getCommands().getDispatcher().execute(line, server.createCommandSourceStack());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalStateException("'" + line + "' did not parse: " + e.getMessage(), e);
        }
    }

    // The /moddyop hide path is WatchHideCommandGameTest: /moddyop is the private operator root.
}
