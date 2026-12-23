package com.moddingfromamod.agent.tools;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.AgentContext;
import com.moddingfromamod.agent.McpProtocol;
import com.moddingfromamod.agent.McpSessions;
import com.moddingfromamod.agent.WishAgent;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.plugin.Plugins;
import com.moddingfromamod.runtime.ModelRepository;
import com.moddingfromamod.species.DetailedCreatures;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.LearnedTemplates;
import com.moddingfromamod.wish.WishExecutor;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>A detailed creature and the button its wish teaches</b>, through the real dispatch ({@code plan_wish},
 * {@code sculpt_creature}, {@code add_template}) bound to a wish, as a Magician's worker calls them.
 * <ul>
 *   <li>The maker DECLINES: the fast creature stands in, and {@code add_template} for that wish is refused, so no
 *       button replays the stand-in and the next wish asks the maker again (a real run learned "detailed_wolf" from a
 *       stand-in, and every later detailed wolf was the fast one).</li>
 *   <li>The maker MAKES it: the button is taught, and replaying it ({@code WishExecutor.runOne}, as a pressed button
 *       does) puts the detailed creature in the world: the species saved under its id is the maker's shape.</li>
 * </ul>
 * Each test in its own batch: the maker is replaced process-wide.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class DetailedTemplateGameTest {

    private DetailedTemplateGameTest() {
    }

    private static JsonObject j(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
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

    /** A wish of his, bound to a session of the agent's own tools. Off the server thread. */
    record Bound(McpProtocol protocol, String session, UUID wishId) {
        static Bound open(ServerPlayer him, String words) {
            McpProtocol protocol = new McpProtocol(WishAgent.buildTools(), new McpSessions());
            String session = protocol.handlePost(headers(null),
                    "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}", 0L)
                    .headers().get("Mcp-Session-Id");
            UUID id = UUID.randomUUID();
            Marshal.global().submit(id, him.getUUID(), words);
            Marshal.global().assign(session, id);
            return new Bound(protocol, session, id);
        }

        /** One tool through the real {@code tools/call}: the result object. */
        JsonObject call(String tool, JsonObject args) {
            JsonObject params = new JsonObject();
            params.addProperty("name", tool);
            params.add("arguments", args);
            JsonObject rpc = new JsonObject();
            rpc.addProperty("jsonrpc", "2.0");
            rpc.addProperty("id", 2);
            rpc.addProperty("method", "tools/call");
            rpc.add("params", params);
            AgentContext.bind(session);
            try {
                var reply = protocol.handlePost(headers(session), rpc.toString(), 0L);
                return JsonParser.parseString(reply.body()).getAsJsonObject().getAsJsonObject("result");
            } finally {
                AgentContext.unbind();
            }
        }

        /**
         * {@link #call}, made again while the dispatch answers that the tool did not run yet (the rest of a long reply,
         * the tool's manual once per wish), as a worker makes it again.
         */
        JsonObject ran(String tool, JsonObject args) {
            JsonObject r = null;
            for (int i = 0; i < 6; i++) {
                r = call(tool, args.deepCopy());
                String t = text(r);
                if (!t.contains("REPLY CONTINUED:") && !t.contains("MANUAL FIRST:")) {
                    return r;
                }
            }
            return r;
        }

        void end() {
            Marshal.global().finish(wishId);
        }
    }

    private static JsonObject sculpt(String id) {
        return j("{\"id\":\"" + id + "\",\"name\":\"Wolf\",\"start_from\":\"wolf\",\"quality\":\"high\",\"parts\":[],"
                + "\"palette\":[{\"colour\":\"#D8D4CC\",\"percent\":70},{\"colour\":\"#8A8378\",\"percent\":20}],"
                + "\"behaves_like\":\"wolf\",\"powers\":[\"friendly\"],\"spawn\":false}");
    }

    private static JsonObject template(String id) {
        return j("{\"id\":\"" + id + "\",\"all\":[\"" + id + "\"],\"commands\":[\"wishmob spawn " + id + "\"],"
                + "\"say\":\"Here comes your wolf!\",\"note\":\"a detailed wolf\"}");
    }

    private static String text(JsonObject result) {
        return result == null ? "no result" : result.toString();
    }

    private static boolean isError(JsonObject result) {
        return result == null || result.has("isError") && result.get("isError").getAsBoolean();
    }

    private static ServerPlayer child(GameTestHelper helper, String name) {
        var child = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, name);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        child.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, child);
        return child;
    }

    @GameTest(template = "empty_test", batch = "detailedTemplateStandIn", timeoutTicks = 4000)
    public static void aStandInForADetailedCreatureTeachesNoButton(GameTestHelper helper) {
        ServerPlayer him = child(helper, "gtstandin");
        Plugins.shared().replaceForTest(DetailedCreatures.class, (ask, progress) -> DetailedCreatures.Answer.notHandled());
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper,
                () -> Plugins.shared().replaceForTest(DetailedCreatures.class, null));
        String id = "gt_standin_wolf";
        AtomicReference<String> wrong = new AtomicReference<>();
        AtomicReference<Boolean> done = new AtomicReference<>(false);
        CompletableFuture.runAsync(() -> {
            Bound w = Bound.open(him, "a really detailed wolf");
            try {
                w.ran("plan_wish", j("{\"steps\":[\"Sculpting your wolf\"],\"about\":\"new\",\"kind\":\"creature\"}"));
                JsonObject made = w.ran("sculpt_creature", sculpt(id));
                if (isError(made) || !text(made).contains("teaches no button")) {
                    wrong.set("the sculpt: " + text(made));
                    return;
                }
                JsonObject taught = w.ran("add_template", template(id));
                if (!isError(taught) || !text(taught).contains("stand-in for a detailed creature")) {
                    wrong.set("add_template was not refused: " + text(taught));
                } else if (LearnedTemplates.isLearned(id)) {
                    wrong.set("the stand-in was learned anyway");
                }
            } catch (RuntimeException e) {
                wrong.set("threw: " + e);
            } finally {
                w.end();
                done.set(true);
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(done.get(), Component.literal("still calling"));
            helper.assertTrue(wrong.get() == null, Component.literal(String.valueOf(wrong.get())));
        });
    }

    @GameTest(template = "empty_test", batch = "detailedTemplateMade", timeoutTicks = 4000)
    public static void aDetailedCreaturesButtonReplaysTheDetailedCreature(GameTestHelper helper) {
        ServerPlayer him = child(helper, "gtdetailedbutton");
        JsonObject shape = j("{\"parts\":["
                + "{\"name\":\"body\",\"from\":[-4,8,-6],\"to\":[4,16,6],\"colour\":\"#C0C0C0\"},"
                + "{\"name\":\"head\",\"from\":[-3,16,-9],\"to\":[3,22,-3],\"colour\":\"#C0C0C0\"},"
                + "{\"name\":\"legL\",\"from\":[-3,0,-2],\"to\":[-1,8,2],\"colour\":\"#C0C0C0\"},"
                + "{\"name\":\"legR\",\"from\":[1,0,-2],\"to\":[3,8,2],\"colour\":\"#C0C0C0\"},"
                + "{\"name\":\"detail_marker\",\"from\":[-1,22,-7],\"to\":[1,25,-5],\"colour\":\"#FFFFFF\",\"parent\":\"head\"}"
                + "]}");
        Plugins.shared().replaceForTest(DetailedCreatures.class, (ask, progress) -> DetailedCreatures.Answer.made(shape));
        String id = "gt_detailed_button_wolf";
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () -> {
            Plugins.shared().replaceForTest(DetailedCreatures.class, null);
            LearnedTemplates.forget(helper.getLevel().getServer(), id);
        });
        AtomicReference<String> wrong = new AtomicReference<>();
        AtomicReference<Boolean> taught = new AtomicReference<>(false);
        CompletableFuture.runAsync(() -> {
            Bound w = Bound.open(him, "a really detailed wolf");
            try {
                w.ran("plan_wish", j("{\"steps\":[\"Sculpting your wolf\"],\"about\":\"new\",\"kind\":\"creature\"}"));
                JsonObject made = w.ran("sculpt_creature", sculpt(id));
                if (isError(made) || !text(made).contains("HIGH QUALITY")) {
                    wrong.set("the sculpt: " + text(made));
                    return;
                }
                JsonObject t = w.ran("add_template", template(id));
                if (isError(t)) {
                    wrong.set("add_template was refused for a detailed creature that was made: " + text(t));
                }
            } catch (RuntimeException e) {
                wrong.set("threw: " + e);
            } finally {
                w.end();
                taught.set(true);
            }
        });
        AtomicReference<String> replayed = new AtomicReference<>();
        helper.succeedWhen(() -> {
            helper.assertTrue(taught.get(), Component.literal("still calling"));
            helper.assertTrue(wrong.get() == null, Component.literal(String.valueOf(wrong.get())));
            if (replayed.get() == null) {
                // replay the button as a press does: its commands, for him, with no agent
                String result = "";
                for (String cmd : LearnedTemplates.commandsOf(id)) {
                    var r = WishExecutor.runOne(helper.getLevel().getServer(), helper.getLevel(), him.position(), him, cmd);
                    result += (r.success() ? "ok " : "FAILED ") + cmd + " " + r.output() + "; ";
                }
                replayed.set(result);
            }
            helper.assertTrue(replayed.get().startsWith("ok wishmob spawn " + id),
                    Component.literal("the button's replay: " + replayed.get()));
            var parts = ModelRepository.sculptedParts(ModelRepository.sanitizeKey(id));
            helper.assertTrue(parts.stream().anyMatch(p -> p.name().equals("detail_marker")),
                    Component.literal("the creature the button spawns is not the detailed one: "
                            + parts.stream().map(p -> p.name()).toList()));
        });
    }
}
