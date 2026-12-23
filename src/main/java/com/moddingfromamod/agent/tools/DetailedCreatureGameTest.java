package com.moddingfromamod.agent.tools;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.plugin.Plugins;
import com.moddingfromamod.runtime.ModelRepository;
import com.moddingfromamod.species.DetailedCreatures;
import com.moddingfromamod.wish.WishProgress;
import com.moddingfromamod.wishbuilder.BuilderMake;
import com.moddingfromamod.wishbuilder.BuilderSpec;
import net.minecraft.core.BlockPos;
import com.moddingfromamod.testing.gt.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import com.moddingfromamod.testing.gt.GameTestHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>A detailed creature, through the real Builder make and the real {@code sculpt_creature}.</b> "Extra detailed" on
 * a Builder cat lowers to {@code quality: "high"}; with a {@link DetailedCreatures} maker in place, the maker's own
 * steps are on the wish's bar while it works (read from the bar itself, from inside the maker, mid-make), and the
 * creature built is the maker's shape. With no maker, the same make is the ordinary fast creature.
 *
 * <p>Each test in its own batch: the maker is replaced process-wide, and the stand-in child is one global.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class DetailedCreatureGameTest {

    private DetailedCreatureGameTest() {
    }

    private static final String DETAILED_CAT = "{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:species/cat\","
            + "\"name\":\"Testy\",\"opts\":{\"detail\":\"high\"}}";

    /** The maker's shape: a small body with a part no cat has, so the built creature shows whose shape it is. */
    private static JsonObject shape() {
        return JsonParser.parseString("{\"parts\":["
                + "{\"name\":\"body\",\"from\":[-4,8,-6],\"to\":[4,16,6],\"colour\":\"#C07030\"},"
                + "{\"name\":\"head\",\"from\":[-3,16,-9],\"to\":[3,22,-3],\"colour\":\"#C07030\"},"
                + "{\"name\":\"legL\",\"from\":[-3,0,-2],\"to\":[-1,8,2],\"colour\":\"#C07030\"},"
                + "{\"name\":\"legR\",\"from\":[1,0,-2],\"to\":[3,8,2],\"colour\":\"#C07030\"},"
                + "{\"name\":\"detail_marker\",\"from\":[-1,22,-7],\"to\":[1,25,-5],\"colour\":\"#FFFFFF\",\"parent\":\"head\"}"
                + "]}").getAsJsonObject();
    }

    @GameTest(template = "empty_test", batch = "detailedCreature", timeoutTicks = 6000)
    public static void aMakersStepsAreOnTheBarAndItsShapeIsBuilt(GameTestHelper helper) {
        var child = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtdetailed");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        child.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, child);
        com.moddingfromamod.testing.NoRiseForTest.forPlayer(helper, child);
        var server = helper.getLevel().getServer();
        List<String> seen = java.util.Collections.synchronizedList(new ArrayList<>());
        List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());
        Plugins.shared().replaceForTest(DetailedCreatures.class, (ask, progress) -> {
            asked.add(ask.id() + "|" + ask.words());
            progress.step("Sculpting Testy in 3D...", 0.5);
            // read the bar on the server thread, after the step (both are posted there, in order)
            CompletableFuture<String> bar = new CompletableFuture<>();
            server.execute(() -> bar.complete(WishProgress.barWordsForTest(ask.wish()) + " / "
                    + WishProgress.currentStatus(ask.player())));
            try {
                seen.add(bar.get(20, TimeUnit.SECONDS));
            } catch (Exception e) {
                seen.add("no bar: " + e);
            }
            return DetailedCreatures.Answer.made(shape());
        });
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                () -> Plugins.shared().replaceForTest(DetailedCreatures.class, null));
        long localBefore = com.moddingfromamod.marshal.LocalOnly.refusedSoFar();
        AtomicReference<BuilderMake.Result> made = new AtomicReference<>();
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString(DETAILED_CAT).getAsJsonObject());
        server.execute(() -> BuilderMake.run(server, BuilderMake.Who.of(child), spec, null,
                BuilderMake.protocolForTest(), false, false).thenAcceptAsync(made::set));
        helper.succeedWhen(() -> {
            BuilderMake.Result r = made.get();
            helper.assertTrue(r != null, Component.literal("the make has not settled"));
            helper.assertTrue(r.outcome() == BuilderMake.Outcome.MADE, Component.literal("the make: " + r.outcome()
                    + " " + r.detail() + " " + r.calls()));
            helper.assertTrue(asked.size() == 1, Component.literal("the maker was asked " + asked));
            helper.assertTrue(seen.size() == 1 && seen.get(0).contains("Sculpting Testy in 3D..."),
                    Component.literal("the bar mid-make read: " + seen));
            var parts = ModelRepository.sculptedParts(ModelRepository.sanitizeKey(r.madeId()));
            helper.assertTrue(parts.stream().anyMatch(p -> p.name().equals("detail_marker")),
                    Component.literal("the creature built is not the maker's shape: " + parts.stream()
                            .map(p -> p.name()).toList()));
            helper.assertTrue(com.moddingfromamod.marshal.LocalOnly.refusedSoFar() == localBefore,
                    Component.literal("a local-only refusal during the make"));
        });
    }

    @GameTest(template = "empty_test", batch = "detailedCreatureNone", timeoutTicks = 6000)
    public static void withNoMakerTheMakeIsTheFastCreature(GameTestHelper helper) {
        var child = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtdetailednone");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        child.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, child);
        com.moddingfromamod.testing.NoRiseForTest.forPlayer(helper, child);
        Plugins.shared().hideForTest(DetailedCreatures.class, true);
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                () -> Plugins.shared().hideForTest(DetailedCreatures.class, false));
        var server = helper.getLevel().getServer();
        AtomicReference<BuilderMake.Result> made = new AtomicReference<>();
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString(DETAILED_CAT.replace("Testy", "Fasty"))
                .getAsJsonObject());
        server.execute(() -> BuilderMake.run(server, BuilderMake.Who.of(child), spec, null,
                BuilderMake.protocolForTest(), false, false).thenAcceptAsync(made::set));
        helper.succeedWhen(() -> {
            BuilderMake.Result r = made.get();
            helper.assertTrue(r != null, Component.literal("the make has not settled"));
            helper.assertTrue(r.outcome() == BuilderMake.Outcome.MADE, Component.literal("the make: " + r.outcome()
                    + " " + r.detail() + " " + r.calls()));
            var parts = ModelRepository.sculptedParts(ModelRepository.sanitizeKey(r.madeId()));
            helper.assertTrue(parts.size() > 0 && parts.stream().noneMatch(p -> p.name().equals("detail_marker")),
                    Component.literal("the fast cat: " + parts.size() + " parts"));
        });
    }

    /**
     * A detailed creature's reply asks for no second make. The boxes that move it are not what the player sees: a real
     * detailed wish was told its 7 bones were "97% blue, white MISSED", and made the whole creature again.
     */
    @GameTest(template = "empty_test", batch = "detailedCreatureReply", timeoutTicks = 6000)
    public static void aDetailedCreaturesReplyNeverAsksForAnotherMake(GameTestHelper helper) {
        Plugins.shared().replaceForTest(DetailedCreatures.class, (ask, progress) ->
                DetailedCreatures.Answer.made(shape()));
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                () -> Plugins.shared().replaceForTest(DetailedCreatures.class, null));
        JsonObject call = JsonParser.parseString("{\"id\":\"gt_detailed_reply\",\"name\":\"Reply\",\"spawn\":false,"
                + "\"note\":\"a test\",\"behaves_like\":\"wolf\","
                + "\"palette\":[{\"colour\":\"blue\",\"percent\":70},{\"colour\":\"yellow\",\"percent\":30}],"
                + "\"parts\":[{\"name\":\"body\",\"from\":[-4,0,-4],\"to\":[4,12,4],\"colour\":\"blue\"}]}")
                .getAsJsonObject();
        AtomicReference<String> detailed = new AtomicReference<>();
        AtomicReference<String> fast = new AtomicReference<>();
        Thread t = new Thread(() -> {
            try {
                JsonObject high = call.deepCopy();
                high.addProperty("quality", "high");
                detailed.set(new SculptCreatureTool().call(high).text());
                JsonObject plain = shape();   // the same boxes, sent by the agent itself: these ARE judged
                call.entrySet().forEach(e -> {
                    if (!e.getKey().equals("parts")) {
                        plain.add(e.getKey(), e.getValue());
                    }
                });
                plain.addProperty("id", "gt_detailed_reply_fast");
                fast.set(new SculptCreatureTool().call(plain).text());
            } catch (Throwable e) {
                detailed.compareAndSet(null, "threw " + e);
                fast.set("threw " + e);
            }
        }, "gt-detailed-reply");
        t.setDaemon(true);
        t.start();
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(fast.get() != null, Component.literal("still sculpting"));
            String d = detailed.get();
            helper.assertTrue(d.contains("Made in HIGH QUALITY") && d.contains("Sculpted 'gt_detailed_reply'"),
                    Component.literal("the detailed one: " + d));
            for (String judged : List.of("MISSED", "WHAT YOU ACTUALLY BUILT", "call sculpt_creature again")) {
                helper.assertFalse(d.contains(judged), Component.literal("it judges the bones (" + judged + "): " + d));
                helper.assertTrue(fast.get().contains(judged),
                        Component.literal("a fast one is still judged (" + judged + "): " + fast.get()));
            }
        });
    }
}
