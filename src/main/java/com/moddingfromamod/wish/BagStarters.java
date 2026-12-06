package com.moddingfromamod.wish;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.bag.BagStarterSeed;
import com.moddingfromamod.bag.WishBagService;
import com.moddingfromamod.library.WishLibrary;
import com.moddingfromamod.marshal.WatchPanel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Every Wish Bag starts with the built-in wishes</b> (#360): at a join, the built-in wishes his bag on this world was
 * never given go in at its end, in the library's order, as the same wish {@link WishHotbar#pinToBag} puts in after a
 * make, so using one replays the starter's recipe ({@link WishCommands#again}) like any bag wish. What goes in, and
 * what is only recorded, is {@link BagStarterSeed}'s rule; the record is in his bag's file, so a binned one stays gone.
 * A wish this world hides or locks is not put in. Silent: nothing is said.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class BagStarters {

    private static final Logger LOGGER = LoggerFactory.getLogger("mfam-wish-bag");

    private BagStarters() {
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            try {
                seed(sp);
            } catch (RuntimeException e) {
                // a join is never refused for this; the next join tries again
                LOGGER.warn("could not put the built-in wishes in {}'s Wish Bag: {}", sp.getGameProfile().getName(),
                        e.toString());
            }
        }
    }

    /**
     * Put the built-in wishes his bag was never given in it. Server thread.
     *
     * @return the recipes that went in
     */
    public static List<String> seed(ServerPlayer sp) {
        if (sp == null || sp.level().getServer() == null || !WatchPinService.bagApplies(sp)
                || !WishBagService.starterSeedable(sp.level().getServer(), sp.getUUID())) {
            return List.of();
        }
        Map<String, WishCatalog.Preset> starters = new LinkedHashMap<>();
        for (WishCatalog.Preset p : WishLibrary.asPresets()) {
            if (p.templateId() != null && p.templateId().startsWith("starter_")) {
                starters.putIfAbsent(p.templateId(), p);
            }
        }
        if (starters.isEmpty()) {
            return List.of();   // no library yet: nothing recorded, the next join tries again
        }
        Set<String> inBag = new HashSet<>();
        for (ItemStack e : WishBagService.contents(sp.level().getServer(), sp.getUUID())) {
            String r = WishHotbar.recipeOf(e);
            if (r != null) {
                inBag.add(r);
            }
        }
        BagStarterSeed.Plan plan = BagStarterSeed.plan(new ArrayList<>(starters.keySet()),
                WishBagService.seededStarters(sp.level().getServer(), sp.getUUID()), inBag,
                WatchHides.hiddenFor(sp.getStringUUID()), id -> NextIdeas.starterMadeHere(sp, id));
        if (plan.isEmpty()) {
            return List.of();
        }
        Map<String, ItemStack> add = new LinkedHashMap<>();
        for (String id : plan.add()) {
            add.put(id, proxyOf(starters.get(id), sp));
        }
        List<String> in = WishBagService.seedStarters(sp.level().getServer(), sp.getUUID(), add, plan.record());
        if (!in.isEmpty()) {
            LOGGER.info("put {} built-in wish(es) in {}'s Wish Bag: {}", in.size(), sp.getGameProfile().getName(), in);
        }
        return in;
    }

    /** The bag wish for a starter: the proxy "Add to hotbar" and a make's pin put in. */
    static ItemStack proxyOf(WishCatalog.Preset p, ServerPlayer sp) {
        String icon = com.moddingfromamod.marshal.WatchIcons.isUnset(p.icon())
                ? PresetIcons.forRecipe(p.templateId(), p.wishText()) : p.icon();
        WatchPanel.Cell cell = new WatchPanel.Cell(0, WatchPanel.Family.CREATION, WatchPanel.Action.WISH, p.label(), "",
                p.templateId(), "", icon == null ? "" : icon, List.of());
        return WishHotbar.proxy(cell, sp.getUUID());
    }
}
