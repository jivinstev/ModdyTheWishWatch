package com.moddingfromamod.wish;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.marshal.CancelMode;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.plugin.Plugins;
import com.moddingfromamod.safety.SafetyGrader;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.ui.AskDialog;
import com.moddingfromamod.ui.MenuKit;
import com.moddingfromamod.ui.PickPage;
import com.moddingfromamod.wishbuilder.ApprenticeWords;
import com.moddingfromamod.wishbuilder.BuilderMenus;
import com.moddingfromamod.wishbuilder.BuilderSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>A server's own {@link MagicianPolicy}, driven from every door a wish comes through.</b> A player it does not allow
 * sees the whole choice, and no way of typing a wish reaches the Magician until the policy says so: picking a choice that
 * may use AI hands the words to the policy, {@code /wish} and the Apprentice's page go to the Apprentice. Allowed, the
 * words it held go on with the choice he made. And "Apprentice only" holds for a player who IS allowed.
 *
 * <p>The policy is the process's one registry, so each test has its own batch.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class MagicianPolicyGameTest {

    private MagicianPolicyGameTest() {
    }

    /** A policy over one player, with everything it was told. */
    private static final class Asked implements MagicianPolicy {
        private final UUID who;
        volatile Access access = Access.NOT_ALLOWED;
        volatile boolean screen;
        volatile boolean takes = true;
        final List<String> chose = new ArrayList<>();

        Asked(UUID who) {
            this.who = who;
        }

        @Override
        public Access access(MinecraftServer server, UUID player) {
            return who.equals(player) ? access : Access.NO_OPINION;
        }

        @Override
        public boolean opensBeforeWatch(ServerPlayer player) {
            return screen && who.equals(player.getUUID());
        }

        @Override
        public boolean choseAi(ServerPlayer player, WishMagic chosen, String words) {
            chose.add(chosen.wire() + "|" + words);
            return takes;
        }
    }

    private static void run(ServerPlayer p, String command) {
        p.getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), command);
    }

    private static boolean inTheBook(ServerPlayer p, String words) {
        return WishBook.get(p.getServer()).recent(60).stream()
                .anyMatch(w -> p.getUUID().equals(w.playerId()) && w.text().equals(words));
    }

    private static ServerPlayer player(GameTestHelper helper, String name) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, name);
        MockPlayerNetwork.afterTest(helper, () -> putBack(p));
        NextWish.quietForTest(p.getUUID());
        WishService.forget(p);
        CrafterService.forgetForTest(p.getUUID());
        ApprenticeService.forget(p.getUUID());
        SafetyGrader.transportForTest((prompt, text, schema, timeout) -> null);
        com.moddingfromamod.apprentice.LayerHost.useForTest(null, 0);
        System.setProperty(BuilderSettings.ENABLED_PROPERTY, "true");
        ApprenticeService.choose(p, WishMagic.MAGICIAN);   // an earlier run's shelf row
        return p;
    }

    private static void putBack(ServerPlayer p) {
        Plugins.shared().replaceForTest(MagicianPolicy.class, null);
        try {
            ApprenticeService.choose(p, WishMagic.MAGICIAN);
        } catch (RuntimeException ignored) {
            // nothing to put back
        }
        System.clearProperty(BuilderSettings.ENABLED_PROPERTY);
        SafetyGrader.transportForTest(null); // flake-hygiene: ok null resets the seam
        for (Wish w : WishBook.get(p.getServer()).recent(60)) {
            if (p.getUUID().equals(w.playerId())) {
                try {
                    Marshal.global().cancel(w.id(), CancelMode.STOP, "", "");
                } catch (RuntimeException ignored) {
                    // already over
                }
                WishProgress.clearWishBar(w.id());
            }
        }
        com.moddingfromamod.agent.WishQueue.global().clear();
        BuilderMenus.forget(p.getUUID());
        ApprenticeService.forget(p.getUUID());
        CrafterService.forgetForTest(p.getUUID());
        MockPlayerNetwork.remove(p);
    }

    @GameTest(template = "empty_test", batch = "magician_policy", timeoutTicks = 400)
    public static void noWishReachesTheMagicianUntilThePolicyAllowsIt(GameTestHelper helper) {
        ServerPlayer p = player(helper, "policy_kid");
        String tag = TestIds.id("t");
        Asked policy = new Asked(p.getUUID());
        helper.assertTrue(MagicianDoor.offered(p), Component.literal("control: with no policy he is a Magician"));
        Plugins.shared().replaceForTest(MagicianPolicy.class, policy);
        helper.assertTrue(CrafterService.isCrafter(p) && !MagicianDoor.offered(p), Component.literal("not allowed: a Crafter"));
        helper.assertFalse(MagicianDoor.makesMayUseAi(p.getServer(), p.getUUID()), Component.literal("and no make of his calls a model"));

        // the box: the whole choice, on the one he has now
        var box = WishCompose.boxFor(p, "");
        var magic = (com.moddingfromamod.ui.TuneDialog.Choice) box.inputs().get(0);
        helper.assertValueEqual(magic.options().size(), 3, Component.literal("all three choices are on his box"));
        helper.assertValueEqual(magic.initial(), WishMagic.APPRENTICE_ONLY.wire(), Component.literal("on what answers him now"));

        // a choice that may use AI: the policy has the words, as typed, and nothing was made
        for (WishMagic m : List.of(WishMagic.MAGICIAN, WishMagic.APPRENTICE_FIRST)) {
            String words = "a \"blue\" castle " + tag;
            run(p, "moddy wishbox magic " + m.wire() + " |" + words);
            helper.assertValueEqual(policy.chose.removeLast(), m.wire() + "|" + words, Component.literal("the policy was asked"));
            helper.assertFalse(inTheBook(p, words), Component.literal("and no wish was made"));
            helper.assertValueEqual(ApprenticeService.pendingOffers(p.getUUID()), -1, Component.literal("nor a page opened"));
        }
        // blank: a cancel, nobody is asked
        run(p, "moddy wishbox magic magician |");
        helper.assertTrue(policy.chose.isEmpty(), Component.literal("a blank box asks nothing"));
        // it declines to take over: the Apprentice answers now
        policy.takes = false;
        run(p, "moddy wishbox magic magician |a castle");
        helper.assertTrue(ApprenticeService.pendingOffers(p.getUUID()) >= 1, Component.literal("the Apprentice's page"));
        p.closeContainer();
        policy.chose.clear();
        // the choice that never uses AI, /wish, a question and a hand-off: never the policy, never the Magician
        policy.takes = true;
        WishService.forget(p);
        run(p, "moddy wishbox magic apprentice_only |a lion");
        helper.assertTrue(ApprenticeService.pendingOffers(p.getUUID()) >= 1, Component.literal("Apprentice only: its page"));
        p.closeContainer();
        for (String words : List.of("a robot dog " + tag, "how do I tame a wolf " + tag + "?")) {
            WishService.forget(p);
            run(p, "wish " + words);
            WishService.forget(p);
            WishService.submit(p, words, WishSource.TYPED, WishRoute.Hint.MAGICIAN);
            helper.assertFalse(inTheBook(p, words), Component.literal("no agent wish: " + words));
        }
        helper.assertTrue(policy.chose.isEmpty(), Component.literal("none of those picked AI: " + policy.chose));

        // the watch: the policy's own screen first
        int opened = WishCompose.openedCount(p.getUUID());
        policy.screen = true;
        helper.assertTrue(WatchHome.openWatch(p), Component.literal("opened"));
        helper.assertValueEqual(WishCompose.openedCount(p.getUUID()), opened, Component.literal("the watch stayed shut"));
        policy.screen = false;
        WatchHome.openWatch(p);
        helper.assertValueEqual(WishCompose.openedCount(p.getUUID()), opened + 1, Component.literal("and opens after it"));

        // allowed: the words it held go on, with the choice he made, kept
        policy.access = MagicianPolicy.Access.ALLOWED;
        CrafterService.accessChanged(p);
        int mark = MockPlayerNetwork.chat(p).size();
        CrafterService.check(p);
        helper.assertValueEqual(MockPlayerNetwork.chat(p).size(), mark, Component.literal("the policy said it; it is not said twice"));
        WishService.forget(p);
        String held = "a dragon made of glass " + tag;
        WishCompose.submitAs(p, WishMagic.MAGICIAN, held);
        helper.assertTrue(inTheBook(p, held), Component.literal("allowed: his words went to the Magician"));
        helper.succeed();
    }

    /** A player who IS allowed and chose "Apprentice only": no question, no hand-off, no tile, no detailed maker. */
    @GameTest(template = "empty_test", batch = "apprentice_only", timeoutTicks = 400)
    public static void apprenticeOnlyNeverReachesTheMagician(GameTestHelper helper) {
        ServerPlayer p = player(helper, "only_kid");
        String tag = TestIds.id("t");
        helper.assertTrue(MagicianDoor.offered(p), Component.literal("control: a Magician"));
        run(p, "moddy wishbox magic apprentice_only |a lion");
        helper.assertTrue(p.containerMenu instanceof MenuKit.PickMenu m && m.page().tiles().stream()
                        .map(PickPage.Tile::label).noneMatch(ApprenticeWords.MAGICIAN_INSTEAD_LABEL::equals),
                Component.literal("the page, with no ✪ tile"));
        p.closeContainer();
        ApprenticeService.forget(p.getUUID());
        helper.assertValueEqual(ApprenticeService.magic(p), WishMagic.APPRENTICE_ONLY, Component.literal("kept on his shelf"));
        helper.assertTrue(MagicianDoor.mayUse(p) && !MagicianDoor.offered(p), Component.literal("his to choose, and not offered"));
        helper.assertFalse(MagicianDoor.makesMayUseAi(p.getServer(), p.getUUID()), Component.literal("no detailed maker"));
        for (String words : List.of("a robot dog " + tag, "do my homework " + tag, "how do I tame a wolf " + tag + "?")) {
            WishService.forget(p);
            p.closeContainer();
            int mark = MockPlayerNetwork.chat(p).size();
            run(p, "wish " + words);
            helper.assertFalse(inTheBook(p, words), Component.literal("no agent wish: " + words));
            helper.assertTrue(MockPlayerNetwork.chat(p).stream().skip(mark).noneMatch(l -> l.contains(ApprenticeWords.TO_THE_MAGICIAN)),
                    Component.literal("and nothing handed on: " + words));
        }
        helper.assertTrue(WatchMenu.guideFor(p).cells().stream().anyMatch(c -> c.label().contains("Apprentice only ✨")),
                Component.literal("the 📖 page says so, and is the way back"));
        helper.assertValueEqual(ApprenticeService.toggle(p), WishMagic.MAGICIAN, Component.literal("one press: the Magician again"));
        helper.succeed();
    }

    /** The question form is one vanilla reads, and reaches the client. */
    @GameTest(template = "empty_test", batch = "magician_policy_form")
    public static void aQuestionReachesTheClient(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, "ask_kid");
        try {
            MenuKit.ask(p, new AskDialog("Before you start", List.of(new AskDialog.Line("Which one?"),
                    new AskDialog.Line("More at ", "example.com/more", "https://example.com/more")),
                    List.of(new AskDialog.Button("This one", "moddy now"), new AskDialog.Button("That one", "moddy library"))));
            var wire = (io.netty.channel.embedded.EmbeddedChannel) p.connection.getConnection().channel();
            int dialogs = 0;
            for (Object o = wire.readOutbound(); o != null; o = wire.readOutbound()) {
                dialogs += o instanceof ClientboundShowDialogPacket ? 1 : 0;
            }
            helper.assertValueEqual(dialogs, 1, Component.literal("one dialog sent"));
            helper.succeed();
        } finally {
            MockPlayerNetwork.remove(p);
        }
    }
}
