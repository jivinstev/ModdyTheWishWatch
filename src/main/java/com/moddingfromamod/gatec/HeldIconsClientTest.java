package com.moddingfromamod.gatec;

import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.bag.WishBagMenu;
import com.moddingfromamod.bag.WishBagService;
import com.moddingfromamod.marshal.WatchIcons;
import com.moddingfromamod.wish.WishHotbar;
import com.moddingfromamod.wishbuilder.BuilderAllowlist;
import com.moddingfromamod.wishbuilder.BuilderExamples;
import com.moddingfromamod.wishbuilder.BuilderMake;
import com.moddingfromamod.wishbuilder.BuilderSpec;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * <b>Gate C for #311, on a real client</b>: a held wish in the Wish Bag wears the picture of the thing it makes, not
 * its kind's. An item, a creature and a building are made through the real Builder entry ({@code BuilderMake.make},
 * as the watch's Make button calls it); each pins a held wish into his bag. Every one must wear its own picture (an
 * item's own stack, a creature's egg, a building's main block), never the kind's (a diamond, a cow egg, the default
 * shard). Then the bag is opened and photographed, so a person sees what the client draws.
 *
 * <pre>xvfb-run -a ./gradlew runClient -Pstore_jar=false -Ptestprops="testmode=heldicons,home=/tmp/moddy-dev,sigdir=/tmp/heldicons"</pre>
 */
@EventBusSubscriber(value = Dist.CLIENT)
public final class HeldIconsClientTest {

    private HeldIconsClientTest() {
    }

    private static final String P = ModdingFromAModMod.MODID + ".";
    private static final boolean ENABLED = "heldicons".equalsIgnoreCase(System.getProperty(P + "testmode", ""));
    private static final Path SIG = Path.of(System.getProperty(P + "sigdir", "/tmp/moddingfromamod-heldicons"));
    /** The kinds made: one each, in the shipped examples' first spec of that kind. */
    private static final List<BuilderSpec.Kind> KINDS =
            List.of(BuilderSpec.Kind.ITEM, BuilderSpec.Kind.CREATURE, BuilderSpec.Kind.BUILDING);
    /** Ticks to wait for every make before giving up. */
    private static final int MAKE_TICKS = 20 * 240;

    private enum Phase { WAIT_TITLE, WAIT_INGAME, MAKE, WAIT_MADE, BAG, DONE }

    private static Phase phase = Phase.WAIT_TITLE;
    private static int ticks;
    private static final List<String> NOTES = new ArrayList<>();
    private static final List<String> FAILS = new ArrayList<>();
    private static final AtomicInteger MADE = new AtomicInteger();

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
                    if (ClientHarness.bootstrapWorld(mc, "held-icons", ticks, true)) {
                        go(Phase.MAKE);
                    }
                }
                case MAKE -> {
                    if (ticks == ClientHarness.INGAME_SETTLE) {
                        com.moddingfromamod.gatec.ClientHarness.setHudHidden(mc, false);
                        server(mc, HeldIconsClientTest::makeAll);
                        go(Phase.WAIT_MADE);
                    }
                }
                case WAIT_MADE -> {
                    if (MADE.get() >= KINDS.size()) {
                        server(mc, sp -> {
                            judge(sp);
                            WishBagMenu.open(sp);
                        });
                        go(Phase.BAG);
                    } else if (ticks > MAKE_TICKS) {
                        FAILS.add("only " + MADE.get() + " of " + KINDS.size() + " makes finished in " + MAKE_TICKS + " ticks");
                        finish();
                    }
                }
                case BAG -> {
                    if (ticks == 40) {
                        shot(mc, "bag.png");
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

    /** One make per kind, one after another, as a child presses Make three times. */
    private static void makeAll(ServerPlayer sp) {
        WishBagService.clearForTest(sp.level().getServer(), sp.getUUID());   // the built-in wishes (#360) are not this test's
        CompletableFuture<?> chain = CompletableFuture.completedFuture(null);
        for (BuilderSpec.Kind kind : KINDS) {
            BuilderSpec spec = specOf(kind);
            chain = chain.thenCompose(x -> {
                CompletableFuture<BuilderMake.Result> r = new CompletableFuture<>();
                sp.level().getServer().execute(() -> BuilderMake.make(sp, spec, BuilderAllowlist.REVIEWED).whenComplete((res, err) -> {
                    synchronized (NOTES) {
                        NOTES.add(kind + " → " + (err != null ? "threw " + err : res.outcome() + " " + res.madeId()));
                    }
                    MADE.incrementAndGet();
                    r.complete(res);
                }));
                return r;
            });
        }
    }

    private static BuilderSpec specOf(BuilderSpec.Kind kind) {
        for (String json : BuilderExamples.ONE_PER_KIND) {
            BuilderSpec spec = BuilderSpec.read(JsonParser.parseString(json).getAsJsonObject());
            if (spec.kind() == kind) {
                return spec;
            }
        }
        throw new IllegalStateException("no example of kind " + kind);
    }

    /** Every held wish in his bag wears its own picture: never a kind's. */
    private static void judge(ServerPlayer sp) {
        List<String> kindPictures = List.of(WatchIcons.forKind("item"), WatchIcons.forKind("creature"),
                WatchIcons.forKind("building"), WatchIcons.forKind("other"));
        int held = 0;
        for (ItemStack s : WishBagService.contents(sp.level().getServer(), sp.getUUID())) {
            String recipe = WishHotbar.recipeOf(s);
            if (recipe == null) {
                continue;
            }
            held++;
            String icon = WishHotbar.iconOf(s);
            NOTES.add("bag: " + s.getHoverName().getString() + " (" + recipe + ") wears " + icon);
            check(icon != null && !kindPictures.contains(icon),
                    s.getHoverName().getString() + " wears its own picture, not its kind's (" + icon + ")");
        }
        check(held == KINDS.size(), held + " held wishes in his bag, one per make");
    }

    private interface OnServer {
        void run(ServerPlayer sp);
    }

    private static void server(Minecraft mc, OnServer job) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> job.run(server.getPlayerList().getPlayers().get(0)));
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
        ClientHarness.verdict(SIG, pass, (pass ? "PASS — every held wish wears its own picture, on a real client"
                : "FAIL — " + FAILS) + "\n" + String.join("\n", NOTES));
        phase = Phase.DONE;
        Minecraft.getInstance().stop();
    }
}
