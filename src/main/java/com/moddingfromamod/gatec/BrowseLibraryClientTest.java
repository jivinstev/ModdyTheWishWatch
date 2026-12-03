package com.moddingfromamod.gatec;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.bag.WishBagLibrary;
import com.moddingfromamod.bag.WishBagMenu;
import com.moddingfromamod.safety.SafetyGrader;
import com.moddingfromamod.safety.SafetyVerdict;
import com.moddingfromamod.wish.WatchHome;
import com.moddingfromamod.wish.WishHotbar;
import com.moddingfromamod.wish.WishService;
import com.moddingfromamod.wish.WishSource;
import com.moddingfromamod.wishbuilder.ApprenticeWords;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * <b>Gate C for #203 steps 2 and 3, on a real client</b>: what the client itself is sent and shows, and what its own
 * clicks (real click packets, predicted by the client) do.
 *
 * <ol>
 *   <li>The watch opens on the wish box, with ✦ Browse among its buttons (photographed).</li>
 *   <li>A typed wish opens the Apprentice's page; its last tile is ✦ Browse; the client clicks it and the Builder's
 *       first page is what the client then shows.</li>
 *   <li>With {@code bag.library} on, the Wish Bag shows a wish as a stack of 16; the client picks it up and, after the
 *       server's answer, the cell the client predicted empty is full again and the cursor holds 16; put back, it is
 *       one cell; a number key takes a stack to the hotbar; using it makes the wish and the client sees 15.</li>
 * </ol>
 *
 * <pre>xvfb-run -a ./gradlew runClient -Pstore_jar=false -Ptestprops="testmode=browselib,home=/tmp/moddy-dev,sigdir=/tmp/browselib"</pre>
 */
@EventBusSubscriber(value = Dist.CLIENT)
public final class BrowseLibraryClientTest {

    private BrowseLibraryClientTest() {
    }

    private static final String P = ModdingFromAModMod.MODID + ".";
    private static final boolean ENABLED = "browselib".equalsIgnoreCase(System.getProperty(P + "testmode", ""));
    private static final Path SIG = Path.of(System.getProperty(P + "sigdir", "/tmp/moddingfromamod-browselib"));

    /** A starter: a cheap, real make (an item). */
    private static final String RECIPE = "starter_jump_boots";
    /** The hotbar slot a number key takes the stack to. */
    private static final int HOTBAR = 4;

    private enum Phase { WAIT_TITLE, WAIT_INGAME, WATCH, APPRENTICE, BROWSE, BAG, TAKE, PUT_BACK, KEY, FIRE, DONE }

    private static Phase phase = Phase.WAIT_TITLE;
    private static int ticks;
    private static final List<String> NOTES = new ArrayList<>();
    private static final List<String> FAILS = new ArrayList<>();
    private static volatile String fired = "";

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED || phase == Phase.DONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        try {
            switch (phase) {
                case WAIT_TITLE -> {
                    if (ticks > ClientHarness.TITLE_SETTLE) {
                        go(Phase.WAIT_INGAME);
                    }
                }
                case WAIT_INGAME -> {
                    if (ClientHarness.bootstrapWorld(mc, "browse-library", ticks, true)) {
                        go(Phase.WATCH);
                    }
                }
                case WATCH -> {
                    if (ticks == ClientHarness.INGAME_SETTLE) {
                        mc.options.hideGui = false;
                        server(mc, sp -> {
                            SafetyGrader.forTest(t -> SafetyVerdict.fine(SafetyVerdict.Provenance.HAIKU));
                            List<String> labels = WatchHome.acts(WatchHome.facts(sp)).stream().map(WatchHome.Act::label).toList();
                            NOTES.add("watch buttons: " + labels);
                            check(labels.contains(WatchHome.BROWSE), "the watch has ✦ Browse");
                            WatchHome.openWatch(sp);
                        });
                    } else if (ticks == ClientHarness.INGAME_SETTLE + 100) {
                        NOTES.add("watch screen: " + screenName(mc));
                        shot(mc, "1-watch.png");
                        mc.setScreen(null);
                        go(Phase.APPRENTICE);
                    }
                }
                case APPRENTICE -> {
                    if (ticks == 10) {
                        server(mc, sp -> {
                            // the Apprentice's page is a page of a player the Magician does not answer: Magician off
                            com.moddingfromamod.plugin.Plugins.shared().replaceForTest(
                                    com.moddingfromamod.config.SettingsOverride.class, MAGICIAN_OFF);
                            NOTES.add("Magician on: " + com.moddingfromamod.config.Magician.enabled());
                            NOTES.add("typed 'a lion': " + WishService.submit(sp, "a lion", WishSource.TYPED));
                        });
                    } else if (ticks == 50) {
                        int at = slotLabelled(mc, ApprenticeWords.BROWSE_LABEL);
                        NOTES.add("apprentice page: " + screenName(mc) + ", Browse at slot " + at);
                        check(at >= 0, "the Apprentice page, on the client, ends in ✦ Browse");
                        shot(mc, "2-apprentice.png");
                        if (at >= 0) {
                            click(mc, at, 0, ClickType.PICKUP);
                        }
                        go(Phase.BROWSE);
                    }
                }
                case BROWSE -> {
                    if (ticks == 30) {
                        String title = screenName(mc);
                        NOTES.add("after the press: " + title);
                        check(title.contains("Wish Builder"), "the press opened the Builder on the client");
                        shot(mc, "3-browse.png");
                        mc.setScreen(null);
                        server(mc, sp -> {
                            sp.closeContainer();
                            WishBagLibrary.onForTest(true);
                            NOTES.add("pinned: " + WishHotbar.pinToBag(sp.getServer(), sp.getUUID(), RECIPE, "Jump boots",
                                    "minecraft:leather_boots"));
                            WishBagMenu.open(sp);
                        });
                        go(Phase.BAG);
                    }
                }
                case BAG -> {
                    if (ticks == 30) {
                        int n = cell(mc, 0).getCount();
                        NOTES.add("bag cell 0: " + cell(mc, 0) + " (" + screenName(mc) + ")");
                        check(n == WishBagLibrary.STACK, "the wish is a stack of 16 on the client");
                        shot(mc, "4-bag.png");
                        click(mc, 0, 0, ClickType.PICKUP);
                        go(Phase.TAKE);
                    }
                }
                case TAKE -> {
                    if (ticks == 20) {
                        ItemStack carried = menu(mc).getCarried();
                        NOTES.add("taken: cursor " + carried + ", cell 0 " + cell(mc, 0));
                        check(carried.getCount() == WishBagLibrary.STACK, "the cursor holds 16");
                        check(cell(mc, 0).getCount() == WishBagLibrary.STACK, "the cell the client predicted empty is full again");
                        shot(mc, "5-taken.png");
                        click(mc, 5, 0, ClickType.PICKUP);
                        go(Phase.PUT_BACK);
                    }
                }
                case PUT_BACK -> {
                    if (ticks == 20) {
                        NOTES.add("put back: cursor " + menu(mc).getCarried() + ", cell 5 " + cell(mc, 5) + ", cell 0 " + cell(mc, 0));
                        check(menu(mc).getCarried().isEmpty() && cell(mc, 5).isEmpty() && cell(mc, 0).getCount() == WishBagLibrary.STACK,
                                "put back, it joined its own: one cell, full, nothing on the cursor");
                        click(mc, 0, HOTBAR, ClickType.SWAP);
                        go(Phase.KEY);
                    }
                }
                case KEY -> {
                    if (ticks == 20) {
                        ItemStack held = mc.player.getInventory().getItem(HOTBAR);
                        NOTES.add("number key: hotbar " + (HOTBAR + 1) + " " + held + ", cell 0 " + cell(mc, 0));
                        check(held.getCount() == WishBagLibrary.STACK && cell(mc, 0).getCount() == WishBagLibrary.STACK,
                                "a number key took a stack and the cell stayed full");
                        mc.player.closeContainer();
                        mc.player.getInventory().setSelectedSlot(HOTBAR);
                        server(mc, sp -> fired = String.valueOf(WishHotbar.use(sp, sp.getInventory().getItem(HOTBAR))));
                        go(Phase.FIRE);
                    }
                }
                case FIRE -> {
                    if (ticks == 60) {
                        ItemStack held = mc.player.getInventory().getItem(HOTBAR);
                        NOTES.add("fired: " + fired + "; the client's hotbar " + (HOTBAR + 1) + ": " + held);
                        check(held.getCount() == WishBagLibrary.STACK - 1, "the client sees one spent (15)");
                        shot(mc, "6-hotbar.png");
                        finish();
                    }
                }
                default -> { }
            }
        } catch (Exception e) {
            FAILS.add("threw " + e);
            finish();
        }
    }

    /** Magician mode locked off, as a server's override does. */
    private static final com.moddingfromamod.config.SettingsOverride MAGICIAN_OFF = new com.moddingfromamod.config.SettingsOverride() {
        @Override
        public java.util.Set<String> keys() {
            return java.util.Set.of(com.moddingfromamod.config.SettingsCatalog.MAGICIAN);
        }

        @Override
        public java.util.Optional<String> value(String key) {
            return java.util.Optional.of("off");
        }
    };

    private interface OnServer {
        void run(ServerPlayer sp);
    }

    private static void server(Minecraft mc, OnServer job) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> job.run(server.getPlayerList().getPlayers().get(0)));
    }

    private static AbstractContainerMenu menu(Minecraft mc) {
        return mc.player.containerMenu;
    }

    private static ItemStack cell(Minecraft mc, int slot) {
        return menu(mc).getSlot(slot).getItem();
    }

    /** A real click packet, predicted by the client as a player's click is. */
    private static void click(Minecraft mc, int slot, int button, ClickType type) {
        mc.gameMode.handleInventoryMouseClick(menu(mc).containerId, slot, button, type, mc.player);
    }

    private static int slotLabelled(Minecraft mc, String label) {
        AbstractContainerMenu m = menu(mc);
        for (int i = 0; i < m.slots.size(); i++) {
            if (m.getSlot(i).getItem().getHoverName().getString().equals(label)) {
                return i;
            }
        }
        return -1;
    }

    private static String screenName(Minecraft mc) {
        var s = mc.screen;
        if (s == null) {
            return "(no screen)";
        }
        return s.getClass().getSimpleName() + (s instanceof AbstractContainerScreen<?> c ? " \"" + c.getTitle().getString() + "\""
                : " \"" + s.getTitle().getString() + "\"");
    }

    private static void check(boolean ok, String what) {
        NOTES.add((ok ? "  ok   " : "  FAIL ") + what);
        if (!ok) {
            FAILS.add(what);
        }
    }

    private static void shot(Minecraft mc, String name) {
        String problem = ClientHarness.snap(mc, SIG, name, true);
        if (problem != null) {
            FAILS.add(name + ": " + problem);
        }
    }

    private static void go(Phase next) {
        phase = next;
        ticks = 0;
    }

    private static void finish() {
        boolean pass = FAILS.isEmpty();
        ClientHarness.verdict(SIG, pass, (pass ? "PASS — Browse and the library, on a real client" : "FAIL — " + FAILS)
                + "\n" + String.join("\n", NOTES));
        phase = Phase.DONE;
        WishBagLibrary.onForTest(null);
        Minecraft.getInstance().stop();
    }
}
