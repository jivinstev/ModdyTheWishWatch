package com.moddingfromamod.wish;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.config.SettingsOverride;
import com.moddingfromamod.plugin.Plugins;
import com.moddingfromamod.safety.SafetyGrader;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.ui.MenuKit;
import com.moddingfromamod.wishbuilder.ApprenticeWords;
import com.moddingfromamod.wishbuilder.BuilderSettings;
import com.moddingfromamod.world.WorldCrafters;
import java.util.List;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * #203 step 2: the Builder is <b>✦ Browse</b>. One tile on the watch, and the way out of an Apprentice page that was not
 * quite right; a world's {@code "browse": false} hides both, and the Apprentice still makes with the Builder.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class BrowseGameTest {

    private static List<String> since(ServerPlayer p, int mark) {
        List<String> all = MockPlayerNetwork.chat(p);
        return all.subList(Math.min(mark, all.size()), all.size());
    }

    private static boolean hasBrowse(ServerPlayer p) {
        return WatchHome.acts(WatchHome.facts(p)).stream().anyMatch(a -> a.label().equals(WatchHome.BROWSE));
    }

    private static String tilesOf(ServerPlayer p) {
        return p.containerMenu instanceof MenuKit.PickMenu m ? m.page().tiles().toString() : "";
    }

    @GameTest(template = "empty_test", batch = "browse", timeoutTicks = 400)   // system properties: its own batch
    public static void browseIsOneTileAndTheWayOutOfAPageAndAWorldCanHideIt(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "browse");
        NextWish.quietForTest(p.getUUID());
        WishService.forget(p);
        CrafterService.forgetForTest(p.getUUID());
        ApprenticeService.forget(p.getUUID());
        SafetyGrader.transportForTest((prompt, text, schema, timeout) -> null);
        com.moddingfromamod.apprentice.LayerHost.useForTest(null, 0);   // the keyword page, answered at once
        Plugins.shared().hideForTest(SettingsOverride.class, true);
        try {
            System.setProperty(WorldCrafters.OPEN_PROPERTY, "false");
            System.setProperty(BuilderSettings.ENABLED_PROPERTY, "true");
            helper.assertFalse(MagicianDoor.offered(p), Component.literal("control: no Magician to offer"));

            // ── shown (the default) ──────────────────────────────────────────────────────────────
            System.clearProperty(BuilderSettings.BROWSE_PROPERTY);
            helper.assertTrue(hasBrowse(p), Component.literal("the watch has ✦ Browse: " + WatchHome.acts(WatchHome.facts(p))));
            p.closeContainer();
            WishService.submit(p, "a lion", WishSource.TYPED);
            helper.assertTrue(tilesOf(p).contains(ApprenticeWords.BROWSE_LABEL),
                    Component.literal("the page ends in ✦ Browse: " + tilesOf(p)));
            int mark = MockPlayerNetwork.chat(p).size();
            ApprenticeService.pressForTest(p, ApprenticeWords.NONE);
            helper.assertTrue(since(p, mark).stream().anyMatch(l -> l.contains(ApprenticeWords.BROWSE_SAID)),
                    Component.literal("pressed, it says so: " + since(p, mark)));
            helper.assertTrue(p.containerMenu instanceof MenuKit.PickMenu m && m.page().title().contains("Wish Builder"),
                    Component.literal("and the Builder's first page is open: " + tilesOf(p)));
            helper.assertValueEqual(ApprenticeService.pendingOffers(p.getUUID()), -1,
                    Component.literal("not the same page again"));

            // ── hidden by the world ──────────────────────────────────────────────────────────────
            System.setProperty(BuilderSettings.BROWSE_PROPERTY, "false");
            helper.assertTrue(BuilderSettings.forPlayer(p.getUUID()).enabled(), Component.literal("control: the Builder is on"));
            helper.assertFalse(hasBrowse(p), Component.literal("no ✦ Browse on the watch"));
            p.closeContainer();
            WishService.submit(p, "a lion", WishSource.TYPED);
            String tiles = tilesOf(p);
            helper.assertTrue(ApprenticeService.pendingOffers(p.getUUID()) >= 1 && tiles.contains(ApprenticeWords.NONE_LABEL)
                            && !tiles.contains("Browse"),
                    Component.literal("the Apprentice still offers makes, and ends in \"None of these\": " + tiles));
            mark = MockPlayerNetwork.chat(p).size();
            ApprenticeService.pressForTest(p, ApprenticeWords.NONE);
            List<String> said = since(p, mark);
            helper.assertTrue(said.stream().anyMatch(l -> l.contains(ApprenticeWords.NONE_SAID))
                            && said.stream().noneMatch(l -> l.contains("Browse")),
                    Component.literal("pressed, other words, never a Browse that is not there: " + said));
            helper.assertFalse(p.containerMenu instanceof MenuKit.PickMenu, Component.literal("and nothing opened"));
        } finally {
            p.closeContainer();
            Plugins.shared().hideForTest(SettingsOverride.class, false);
            System.clearProperty(BuilderSettings.BROWSE_PROPERTY);
            System.clearProperty(WorldCrafters.OPEN_PROPERTY);
            System.clearProperty(BuilderSettings.ENABLED_PROPERTY);
            SafetyGrader.transportForTest(null); // flake-hygiene: ok TODO(flake-hygiene) null resets the seam; give it a named resetForTest()
            ApprenticeService.forget(p.getUUID());
            CrafterService.forgetForTest(p.getUUID());
            WishService.forget(p);
            MockPlayerNetwork.remove(p);
        }
        helper.succeed();
    }
}
