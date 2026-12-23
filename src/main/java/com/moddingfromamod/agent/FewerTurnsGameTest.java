package com.moddingfromamod.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.tools.AddTemplateTool;
import com.moddingfromamod.agent.tools.FinishWishTool;
import com.moddingfromamod.agent.tools.SetStatusTool;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.marshal.WishRun;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestCompat;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.BuildGate;
import com.moddingfromamod.wish.CameraNeed;
import com.moddingfromamod.wish.LearnedTemplates;
import com.moddingfromamod.wish.Wish;
import com.moddingfromamod.wish.WishBook;
import com.moddingfromamod.wish.WishFeedback;
import com.moddingfromamod.wish.WishPlan;
import com.moddingfromamod.wish.WishProgress;
import com.moddingfromamod.wish.WishSource;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>Fewer turns per wish, through the real {@code tools/call}</b>: a making call's {@code step} moves the bar, and a
 * wish with nothing to photograph ends with {@code finish_wish} alone, its button in {@code finish_wish}'s
 * {@code template}. {@code PlanStepTest}, {@code FoldedCallsTest} and {@code FinishWishAloneTest} pin the rules; this
 * proves they are WIRED where the agent's calls run, with the real {@code finish_wish}, {@code add_template} and
 * {@code set_status} and a real mock player, one risk per test:
 * <ul>
 *   <li>a wrong, past-the-plan or backwards {@code step}, and the old {@code set_status} still moving the bar;</li>
 *   <li>a nothing-to-photograph wish ending in one call, told, with its button saved;</li>
 *   <li>a failed wish leaving no button, whether the agent said so or the mod coerced it;</li>
 *   <li>a button taught once, never twice;</li>
 *   <li>a wish with something to photograph still asked for {@code finish_building}.</li>
 * </ul>
 * Each in its own batch: they drive {@code Marshal.global()}, the wish bars and the learned templates, all
 * process-wide.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class FewerTurnsGameTest {

    private static final long DEADLINE_MS = 25_000L;

    // ── the rig: a real protocol over a session bound to a real wish of a mock player ──────────────────────────

    private record Rig(McpProtocol protocol, ToolRegistry tools, String session, Wish wish, WishRun run,
                       ServerPlayer child, List<String> ran) {
        /**
         * As plan_wish leaves a wish: planned (making calls run only after a plan), and, under the default tool text
         * (tooldesc=short), its plan has handed over the manuals of the tools it will use.
         */
        void planned() {
            run.markPlanned();
            ToolDescriptions.forPlan(wish.id().toString(), run.plannedKind(), List.of("build_structure"), tools);
        }

        JsonObject call(String tool, String args) {
            var reply = protocol.handlePost(headers(session),
                    "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\""
                            + tool + "\",\"arguments\":" + args + "}}", 0L);
            return JsonParser.parseString(reply.body()).getAsJsonObject().getAsJsonObject("result");
        }
    }

    private static McpProtocol.Headers headers(String session) {
        Map<String, String> m = new HashMap<>();
        m.put("Content-Type", "application/json");
        m.put("Accept", "application/json, text/event-stream");
        if (session != null) {
            m.put("Mcp-Session-Id", session);
        }
        return McpProtocol.Headers.of(m);
    }

    private static String text(JsonObject result) {
        StringBuilder sb = new StringBuilder();
        for (var el : result.getAsJsonArray("content")) {
            var o = el.getAsJsonObject();
            if (o.has("text")) {
                sb.append(o.get("text").getAsString());
            }
        }
        return sb.toString();
    }

    private static boolean ok(JsonObject result) {
        return !result.get("isError").getAsBoolean();
    }

    /** Records each call of a real tool, then runs it. */
    private static McpTool counting(McpTool real, List<String> ran) {
        return new McpTool() {
            @Override public String name() {
                return real.name();
            }

            @Override public String description() {
                return real.description();
            }

            @Override public JsonObject inputSchema() {
                return real.inputSchema();
            }

            @Override public ToolResult call(JsonObject args) {
                ran.add(real.name());
                return real.call(args);
            }
        };
    }

    /** Records that a making tool ran, and changes nothing. */
    private static McpTool maker(String name, List<String> ran) {
        return new McpTool() {
            @Override public String name() {
                return name;
            }

            @Override public String description() {
                return "a making tool that records it ran";
            }

            @Override public JsonObject inputSchema() {
                return Schemas.object();
            }

            @Override public ToolResult call(JsonObject args) {
                ran.add(name);
                return ToolResult.ok("made");
            }
        };
    }

    /**
     * A wish of a mock child, claimed by a fresh session, with {@code kind} declared as plan_wish declares it (null:
     * none) and the real finish_wish, add_template and set_status beside a recording build_structure.
     */
    private static Rig rig(GameTestHelper helper, String text, String kind) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        var server = helper.getLevel().getServer();
        List<String> ran = new ArrayList<>();
        ToolRegistry tools = new ToolRegistry();
        tools.add(counting(new FinishWishTool(), ran));
        tools.add(counting(new AddTemplateTool(), ran));
        tools.add(counting(new SetStatusTool(), ran));
        tools.add(maker("build_structure", ran));
        McpProtocol protocol = new McpProtocol(tools, new McpSessions(), Marshal.global(), () -> false);
        String session = protocol.handlePost(headers(null),
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}", 0L)
                .headers().get("Mcp-Session-Id");
        Wish wish = WishBook.get(server).add(Wish.create(text, WishSource.TYPED, System.currentTimeMillis(),
                child.getUUID(), "Steve", "minecraft:overworld", 0, 64, 0));
        Marshal.global().submit(wish.id(), child.getUUID(), wish.text());
        WishRun run = Marshal.global().assign(session, wish.id());
        BuildGate.startWish(wish.id());
        CameraNeed.shared().open(wish.id(), System.currentTimeMillis());
        if (kind != null) {
            run.planKind(kind);
            CameraNeed.shared().declared(wish.id(), kind, System.currentTimeMillis());
        }
        MockPlayerNetwork.afterTest(helper, () -> {
            Marshal.global().finish(wish.id());
            BuildGate.settle(wish.id());
            WishProgress.clearWishBar(wish.id());
            CameraNeed.shared().close(wish.id());
            ToolDescriptions.forget(wish.id().toString());
        });
        return new Rig(protocol, tools, session, wish, run, child, ran);
    }

    private static String template(String id) {
        return "{\"id\":\"" + id + "\",\"all\":[\"night\",\"vision\"],"
                + "\"commands\":[\"effect give @s minecraft:night_vision infinite 0 true\"],"
                + "\"say\":\"You can see in the dark now!\",\"note\":\"night vision for him\"}";
    }

    /** Run the calls off the server thread (every real tool hops onto it), then judge on the test thread. */
    private static void drive(GameTestHelper helper, String name, Runnable calls, Runnable judge) {
        AtomicBoolean done = new AtomicBoolean();
        AtomicReference<Throwable> died = new AtomicReference<>();
        Thread t = new Thread(() -> {
            try {
                calls.run();
            } catch (Throwable e) {
                died.set(e);
            } finally {
                done.set(true);
            }
        }, "fewer-turns-" + name);
        t.setDaemon(true);
        t.start();
        long started = System.currentTimeMillis();
        helper.succeedWhen(() -> {
            if (!done.get() && System.currentTimeMillis() - started > DEADLINE_MS) {
                helper.testInfo.fail(GameTestCompat.failure(GameTestCompat.assertion(
                        name + ": the calls did not complete in " + DEADLINE_MS / 1000 + " s of wall clock")));
                return;
            }
            helper.assertTrue(done.get(), Component.literal("waiting for the calls"));
            // once the calls are done the verdict is final: a failed check FAILS now, rather than being retried
            // every tick until the test's timeout (succeedWhen's way with an assertion), which reads as a hang
            try {
                if (died.get() != null) {
                    throw GameTestCompat.assertion("the driver thread died: " + died.get());
                }
                judge.run();
            } catch (RuntimeException e) {
                helper.testInfo.fail(GameTestCompat.failure(e));
            }
        });
    }

    // ── `step` ───────────────────────────────────────────────────────────────────────────────────────────────────

    @GameTest(template = "empty_test", batch = "fewerTurnsStep", timeoutTicks = 1000000)
    public static void aMakingCallsStepMovesTheBarAndAWrongOneSaysWhy(GameTestHelper helper) {
        Rig r = rig(helper, "make me a castle with a tower and a moat", "building");
        WishProgress.setPlan(r.child(), r.wish().id(), WishPlan.of(List.of("Walls", "Tower", "Moat")));
        r.planned();
        List<Integer> bar = new ArrayList<>();
        List<String> said = new ArrayList<>();
        drive(helper, "step", () -> {
            for (String args : List.of("{\"step\":2}", "{}", "{\"step\":1}", "{\"step\":\"two\"}", "{\"step\":9}")) {
                said.add(text(r.call("build_structure", args)));
                bar.add(WishProgress.planFor(r.wish().id()).current());
            }
        }, () -> {
            helper.assertTrue(bar.equals(List.of(2, 2, 2, 2, 3)), Component.literal(
                    "the bar after step 2 / none / 1 (backwards) / 'two' / 9 (past the plan): " + bar + " " + said));
            helper.assertTrue(!said.get(0).contains("step"), Component.literal("a right step is quiet: " + said.get(0)));
            helper.assertTrue(!said.get(1).contains("`step`"), Component.literal("no step, no note: " + said.get(1)));
            helper.assertTrue(said.get(2).contains("does not go back"), Component.literal(said.get(2)));
            helper.assertTrue(said.get(3).contains("did not move"), Component.literal(said.get(3)));
            helper.assertTrue(said.get(4).contains("3 steps") && said.get(4).contains("finish_building"),
                    Component.literal(said.get(4)));
            helper.assertTrue(!WishProgress.planFor(r.wish().id()).isComplete(),
                    Component.literal("a step past the plan must never fill the bar: only finish_building does"));
            helper.assertTrue(r.ran().equals(List.of("build_structure", "build_structure", "build_structure",
                    "build_structure", "build_structure")), Component.literal("a step never stops the work: " + r.ran()));
            helper.succeed();
        });
    }

    @GameTest(template = "empty_test", batch = "fewerTurnsSetStatus", timeoutTicks = 1000000)
    public static void setStatusStillMovesTheBarItsOwnWay(GameTestHelper helper) {
        Rig r = rig(helper, "make me a dragon with wings and fire", "creature");
        WishProgress.setPlan(r.child(), r.wish().id(), WishPlan.of(List.of("Body", "Wings", "Fire")));
        r.planned();
        List<Integer> bar = new ArrayList<>();
        AtomicReference<String> said = new AtomicReference<>("");
        drive(helper, "set_status", () -> {
            said.set(text(r.call("set_status", "{\"doing\":\"Giving your dragon wings\",\"step\":2}")));
            bar.add(WishProgress.planFor(r.wish().id()).current());
            r.call("set_status", "{\"doing\":\"Lighting his fire\",\"step\":3}");
            bar.add(WishProgress.planFor(r.wish().id()).current());
        }, () -> {
            helper.assertTrue(said.get().startsWith("Status bar now shows") && !said.get().contains("`step`"),
                    Component.literal("set_status answers as it always did, with no step note: " + said.get()));
            helper.assertTrue(bar.equals(List.of(2, 3)),
                    Component.literal("set_status's own step moves the bar, unchanged: " + bar));
            helper.succeed();
        });
    }

    // ── finish_wish alone ───────────────────────────────────────────────────────────────────────────────────────

    @GameTest(template = "empty_test", batch = "fewerTurnsAlone", timeoutTicks = 1000000)
    public static void aWishWithNothingToPhotographEndsInOneCallToldAndTaught(GameTestHelper helper) {
        Rig r = rig(helper, "give me night vision", "other");
        String tid = TestIds.id("gt_fewer_turns_night_");
        MockPlayerNetwork.afterTest(helper, () -> LearnedTemplates.forget(helper.getLevel().getServer(), tid));
        AtomicReference<JsonObject> out = new AtomicReference<>();
        drive(helper, "alone", () -> out.set(r.call("finish_wish", "{\"id\":\"" + r.wish().shortId()
                + "\",\"verdict\":\"done\",\"say\":\"You can see in the dark now!\",\"template\":"
                + template(tid) + "}")), () -> {
            String said = text(out.get());
            helper.assertTrue(ok(out.get()) && said.contains("ended as DONE"),
                    Component.literal("one call must end it, with no finish_building: " + said));
            helper.assertTrue(said.contains("`template` (add_template)"), Component.literal(said));
            helper.assertTrue(LearnedTemplates.isLearned(tid), Component.literal("the button was not saved"));
            helper.assertTrue(r.ran().equals(List.of("add_template", "finish_wish")),
                    Component.literal("the button is taught BEFORE the wish closes: " + r.ran()));
            String chat = String.join("\n", MockPlayerNetwork.chat(r.child()));
            helper.assertTrue(chat.contains(WishFeedback.REVEAL_SHORT) || chat.contains(WishFeedback.FINISHED_SHORT),
                    Component.literal("the child was never told it is here:\n" + chat));
            helper.assertTrue(!chat.contains(WishFeedback.CLOSER_LOOK),
                    Component.literal("no photograph is taken, so he is not told one is:\n" + chat));
            helper.succeed();
        });
    }

    @GameTest(template = "empty_test", batch = "fewerTurnsFailed", timeoutTicks = 1000000)
    public static void aFailedWishLeavesNoButton(GameTestHelper helper) {
        Rig r = rig(helper, "give me x-ray eyes", "other");
        String tid = TestIds.id("gt_fewer_turns_failed_");
        MockPlayerNetwork.afterTest(helper, () -> LearnedTemplates.forget(helper.getLevel().getServer(), tid));
        AtomicReference<JsonObject> out = new AtomicReference<>();
        drive(helper, "failed", () -> out.set(r.call("finish_wish", "{\"id\":\"" + r.wish().shortId()
                + "\",\"verdict\":\"failed\",\"note\":\"I couldn't give you x-ray eyes.\",\"template\":"
                + template(tid) + "}")), () -> {
            String said = text(out.get());
            helper.assertTrue(ok(out.get()) && said.contains("ended as FAILED"),
                    Component.literal("a failed wish with nothing to photograph closes in one call: " + said));
            helper.assertTrue(said.contains("NOT saved"), Component.literal(said));
            helper.assertTrue(!LearnedTemplates.isLearned(tid), Component.literal("a failed wish left a button"));
            helper.assertTrue(r.ran().equals(List.of("finish_wish")), Component.literal(String.valueOf(r.ran())));
            String chat = String.join("\n", MockPlayerNetwork.chat(r.child()));
            helper.assertTrue(!chat.contains(WishFeedback.REVEAL_SHORT),
                    Component.literal("a failed wish must not say \"it's here\":\n" + chat));
            helper.succeed();
        });
    }

    @GameTest(template = "empty_test", batch = "fewerTurnsCoerced", timeoutTicks = 1000000)
    public static void aVerdictTheModTurnsToFailedTakesTheButtonBack(GameTestHelper helper) {
        Rig r = rig(helper, "make me a sea leaper", "creature");
        String tid = TestIds.id("gt_fewer_turns_coerced_");
        String species = TestIds.id("gt_fewer_turns_nowhere_");
        MockPlayerNetwork.afterTest(helper, () -> LearnedTemplates.forget(helper.getLevel().getServer(), tid));
        // spawned, and standing nowhere: a `done` is coerced to FAILED (FinishWishTool.honestVerdict), after one
        // refusal that lets the agent put it there. finish_building ran, so only that rule is asked.
        r.run().creatureSpawned(species, null);
        BuildGate.forWish(r.wish().id()).markFinishBuildingCalled();
        String call = "{\"id\":\"" + r.wish().shortId() + "\",\"verdict\":\"done\",\"say\":\"Here he is!\",\"template\":"
                + template(tid) + "}";
        AtomicReference<JsonObject> first = new AtomicReference<>();
        AtomicReference<Boolean> learnedBetween = new AtomicReference<>(false);
        AtomicReference<JsonObject> second = new AtomicReference<>();
        drive(helper, "coerced", () -> {
            first.set(r.call("finish_wish", call));
            learnedBetween.set(LearnedTemplates.isLearned(tid));
            second.set(r.call("finish_wish", call));
        }, () -> {
            helper.assertTrue(!ok(first.get()) && text(first.get()).contains("standing anywhere"),
                    Component.literal("the first call is turned away once: " + text(first.get())));
            helper.assertTrue(learnedBetween.get(), Component.literal("the button is taught before the refusal"));
            String said = text(second.get());
            helper.assertTrue(said.contains("ended as FAILED"), Component.literal(said));
            helper.assertTrue(said.contains("not saved again"),
                    Component.literal("the retry's template is the same button, not a second one: " + said));
            helper.assertTrue(said.contains("taken back"), Component.literal(said));
            helper.assertTrue(!LearnedTemplates.isLearned(tid),
                    Component.literal("a wish the mod recorded FAILED left a button"));
            helper.assertTrue(r.ran().stream().filter("add_template"::equals).count() == 1,
                    Component.literal("add_template ran " + r.ran()));
            helper.succeed();
        });
    }

    @GameTest(template = "empty_test", batch = "fewerTurnsTwice", timeoutTicks = 1000000)
    public static void aButtonFinishBuildingTaughtIsNotSavedTwice(GameTestHelper helper) {
        Rig r = rig(helper, "give me night vision forever", "other");
        String tid = TestIds.id("gt_fewer_turns_twice_");
        MockPlayerNetwork.afterTest(helper, () -> LearnedTemplates.forget(helper.getLevel().getServer(), tid));
        AtomicReference<String> taught = new AtomicReference<>("");
        AtomicReference<JsonObject> out = new AtomicReference<>();
        drive(helper, "twice", () -> {
            // as finish_building's `template` does it: an add_template call through the same door
            taught.set(text(r.call("add_template", template(tid))));
            out.set(r.call("finish_wish", "{\"id\":\"" + r.wish().shortId()
                    + "\",\"verdict\":\"done\",\"say\":\"You can see in the dark!\",\"template\":" + template(tid) + "}"));
        }, () -> {
            helper.assertTrue(LearnedTemplates.isLearned(tid), Component.literal("the first teach failed: " + taught.get()));
            String said = text(out.get());
            helper.assertTrue(ok(out.get()) && said.contains("ended as DONE"), Component.literal(said));
            helper.assertTrue(said.contains("not saved again"), Component.literal(said));
            helper.assertTrue(r.ran().stream().filter("add_template"::equals).count() == 1,
                    Component.literal("the button was saved twice: " + r.ran()));
            helper.assertTrue(LearnedTemplates.isLearned(tid),
                    Component.literal("the button the wish taught must survive its finish"));
            helper.succeed();
        });
    }

    @GameTest(template = "empty_test", batch = "fewerTurnsPhoto", timeoutTicks = 1000000)
    public static void aWishWithSomethingToPhotographIsStillAskedForFinishBuilding(GameTestHelper helper) {
        Rig r = rig(helper, "make me a castle", "building");
        String tid = TestIds.id("gt_fewer_turns_castle_");
        MockPlayerNetwork.afterTest(helper, () -> LearnedTemplates.forget(helper.getLevel().getServer(), tid));
        AtomicReference<JsonObject> out = new AtomicReference<>();
        drive(helper, "photo", () -> out.set(r.call("finish_wish", "{\"id\":\"" + r.wish().shortId()
                + "\",\"verdict\":\"done\",\"say\":\"Your castle!\",\"template\":" + template(tid) + "}")), () -> {
            String said = text(out.get());
            helper.assertTrue(!ok(out.get()) && said.contains("finish_building"),
                    Component.literal("its verdict must read the photo, so it is sent to finish_building: " + said));
            helper.assertTrue(said.contains("NOT saved") && !LearnedTemplates.isLearned(tid),
                    Component.literal("its button waits for finish_building's `template`, after the photo: " + said));
            helper.assertTrue(r.ran().equals(List.of("finish_wish")), Component.literal(String.valueOf(r.ran())));
            helper.assertTrue(!BuildGate.forWish(r.wish().id()).wasFinishBuildingCalled(),
                    Component.literal("finish_wish must not do a photographed wish's end itself"));
            String chat = String.join("\n", MockPlayerNetwork.chat(r.child()));
            helper.assertTrue(!chat.contains(WishFeedback.REVEAL_SHORT),
                    Component.literal("he was told \"it's here\" before anyone looked:\n" + chat));
            helper.succeed();
        });
    }

    // ── plan_wish's reply fits what Muse Code shows ────────────────────────────────────────────────────────────

    /**
     * Every kind's first plan, with its lessons and a `find` lookup, through the REAL plan_wish: under
     * {@link com.moddingfromamod.agent.tools.PlanWishTool#REPLY_BYTES} (32,000 bytes; Muse Code passes a tool's output
     * whole only up to 32,768 bytes, measured 2026-12-19, and drops the rest), the lookup whole, and the lessons there
     * (cut, if they had to be, and said so).
     */
    @GameTest(template = "empty_test", batch = "fewerTurnsPlanSize", timeoutTicks = 1000000)
    public static void everyKindsPlanReplyFitsWhatMuseCodeShows(GameTestHelper helper) {
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        // PERMANENT CONTROL: a crowded world. 300 creatures of nobody's once made the creature plan 60 KB.
        List<com.moddingfromamod.species.Species> crowd = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            crowd.add(com.moddingfromamod.vanilla.SpeciesOnRigGameTest.plantedSpecies(TestIds.id("gt_plan_crowd_"),
                    "{\"powers\":[]}"));
        }
        MockPlayerNetwork.afterTest(helper, com.moddingfromamod.species.SpeciesRegistry.putForTest(crowd));
        List<String> kinds = List.of("creature", "building", "picture", "event", "item", "other");
        Map<String, String> replies = new java.util.LinkedHashMap<>();
        List<java.util.UUID> wishes = new ArrayList<>();
        MockPlayerNetwork.afterTest(helper, () -> {
            for (java.util.UUID w : wishes) {
                Marshal.global().finish(w);
                BuildGate.settle(w);
                WishProgress.clearWishBar(w);
            }
        });
        drive(helper, "plan-size", () -> {
            for (String kind : kinds) {
                java.util.UUID wish = java.util.UUID.randomUUID();
                wishes.add(wish);
                String worker = TestIds.id("gt-fewer-plan-" + kind + "-");
                Marshal.global().submit(wish, child.getUUID(), "a big " + kind + " with a dragon on it");
                Marshal.global().assign(worker, wish);
                BuildGate.startWish(wish);
                WishProgress.startThinking(child, wish, kind);
                JsonObject args = JsonParser.parseString("{\"steps\":[\"Make it\",\"Add the dragon\"],"
                        + "\"status\":\"Dreaming it up\",\"about\":\"new\",\"kind\":\"" + kind + "\",\"find\":\"dragon\"}")
                        .getAsJsonObject();
                replies.put(kind, AgentContext.with(worker,
                        () -> new com.moddingfromamod.agent.tools.PlanWishTool().call(args).text()));
            }
        }, () -> {
            StringBuilder sizes = new StringBuilder();
            for (var e : replies.entrySet()) {
                sizes.append(e.getKey()).append('=').append(bytes(e.getValue())).append(' ');
            }
            for (var e : replies.entrySet()) {
                String reply = e.getValue();
                helper.assertTrue(reply.startsWith("Plan set"), Component.literal(e.getKey() + ": " + reply));
                helper.assertTrue(bytes(reply) <= com.moddingfromamod.agent.tools.PlanWishTool.REPLY_BYTES,
                        Component.literal(e.getKey() + "'s plan reply is over what Muse Code shows: " + sizes));
                helper.assertTrue(reply.contains("FOUND FOR `find` \"dragon\""),
                        Component.literal(e.getKey() + ": the lookup must ride whole: " + sizes));
            }
            String creature = replies.get("creature");
            helper.assertTrue(creature.contains("HIS CREATURES") && creature.contains("LESSONS FROM REAL FAILURES"),
                    Component.literal("a creature plan carries his creatures and then its lessons"));
            helper.assertTrue(creature.indexOf("HIS CREATURES") < creature.indexOf("LESSONS FROM REAL FAILURES"),
                    Component.literal("the lookups come BEFORE the lessons, so a cut never takes them"));
            helper.succeed();
        });
    }

    private static int bytes(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    }
}
