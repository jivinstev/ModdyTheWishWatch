package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.marshal.WishRun;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * <b>A Builder or Apprentice make is never refused for a manual, and its replies are never cut</b>, under the
 * default tool text ({@code tooldesc=short}). The manual-first refusal and the reply cap exist for a model that
 * reads: a make is lowered from a spec ({@code BuilderMake}) through the same dispatch, has no reader, and before
 * this every make's first making call was refused once and a long reply held its next call. Driven through the
 * real dispatch; a worker's wish, the control, still gets both.
 */
class BuilderMakeNoManualTest {

    private static final UUID PERSON = UUID.nameUUIDFromBytes("steve".getBytes());
    private static final String LONG = "a long answer. ".repeat(4_000);   // ~60 KB, past ReplyCap.CAP_BYTES

    private McpProtocol protocol;
    private final AtomicInteger ran = new AtomicInteger();

    private McpTool tool(String name) {
        return new McpTool() {
            @Override public String name() {
                return name;
            }

            @Override public String description() {
                return "counts how many times its body actually ran";
            }

            @Override public JsonObject inputSchema() {
                return Schemas.prop(Schemas.object(), "id", "string", "an id");
            }

            @Override public ToolResult call(JsonObject args) {
                ran.incrementAndGet();
                return ToolResult.ok(LONG);
            }
        };
    }

    @BeforeEach
    void setUp() {
        System.clearProperty("moddingfromamod." + ToolDescriptions.KEY);
        Marshal.global().clear();
        ran.set(0);
        protocol = new McpProtocol(new ToolRegistry()
                .add(tool("build_structure"))
                .add(tool("await_wish")),
                new McpSessions());
    }

    @AfterEach
    void tearDown() {
        Marshal.global().all().forEach(r -> {
            ToolDescriptions.forget(r.wishId().toString());
            ReplyCap.forget(r.wishId().toString());
        });
        Marshal.global().clear();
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

    private String openSession() {
        return protocol.handlePost(headers(null),
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}", 0L)
                .headers().get("Mcp-Session-Id");
    }

    private JsonObject call(String session, String tool) {
        return JsonParser.parseString(protocol.handlePost(headers(session),
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\""
                        + tool + "\",\"arguments\":{\"id\":\"castle\"}}}", 0L).body())
                .getAsJsonObject().getAsJsonObject("result");
    }

    private static boolean isError(JsonObject result) {
        return result.get("isError").getAsBoolean();
    }

    private static String text(JsonObject result) {
        return result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
    }

    private WishRun planned(String session, boolean builder) {
        UUID wishId = UUID.randomUUID();
        Marshal.global().submit(wishId, PERSON, "build me a castle");
        WishRun run = Marshal.global().assign(session, wishId);
        if (builder) {
            run.markBuilderMade();
        }
        run.markPlanned();
        return run;
    }

    @Test
    void shortIsTheDefaultHere() {
        assertEquals(ToolDescriptions.Variant.SHORT, ToolDescriptions.variant());
        assertTrue(ReplyCap.on(), "the reply cap is off under the default tool text");
    }

    @Test
    void aMakesMakingCallRunsAtOnceAndItsLongReplyComesWhole() {
        String session = openSession();
        planned(session, true);

        JsonObject first = call(session, "build_structure");
        assertFalse(isError(first), "a make's first making call was refused: " + text(first).substring(0, 120));
        assertEquals(1, ran.get(), "the make's call did not run");
        assertEquals(LONG, text(first), "a make's reply was cut or added to");

        JsonObject second = call(session, "build_structure");
        assertFalse(isError(second), "a make's next call was refused: " + text(second).substring(0, 120));
        assertEquals(2, ran.get());
    }

    /** The control: a worker's wish still gets its manual first, and its long reply cut and continued. */
    @Test
    void aWorkersWishStillReadsTheManualFirstAndGetsItsReplyCut() {
        String session = openSession();
        planned(session, false);

        JsonObject first = call(session, "build_structure");
        assertTrue(isError(first) && text(first).startsWith("MANUAL FIRST"), "no manual for a worker: " + text(first));
        assertEquals(0, ran.get(), "the worker's call ran before its manual");

        JsonObject second = call(session, "build_structure");
        assertFalse(isError(second), text(second));
        assertEquals(1, ran.get());
        assertTrue(ToolDescriptions.bytes(text(second)) <= ReplyCap.CAP_BYTES, "a worker's reply is over the cap");
        assertTrue(text(second).contains("THIS REPLY CONTINUES"), "a worker's long reply was not cut");
    }
}
