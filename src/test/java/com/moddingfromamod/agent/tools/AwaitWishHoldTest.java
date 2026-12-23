package com.moddingfromamod.agent.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.moddingfromamod.agent.AgentContext;
import com.moddingfromamod.agent.AwaitHold;
import org.junit.jupiter.api.Test;

/** {@code await_wish} holds what the calling worker's config declared, and only for that request. */
class AwaitWishHoldTest {

    @Test
    void aMuseWorkerParksNineteenMinutesAndTheBindingDiesWithTheRequest() {
        JsonObject asks110 = new JsonObject();
        asks110.addProperty("timeoutSeconds", 110);
        AgentContext.bindAwaitHold(String.valueOf(AwaitHold.MUSE_HOLD_MS / 1000L));
        try {
            assertEquals(1_140_000L, AwaitWishTool.holdFor(null, AgentContext.awaitHoldMs()));
            assertEquals(1_140_000L, AwaitWishTool.holdFor(asks110, AgentContext.awaitHoldMs()));
        } finally {
            AgentContext.unbindAwaitHold();
        }
        assertEquals(0L, AgentContext.awaitHoldMs());
        assertEquals(110_000L, AwaitWishTool.holdFor(null, AgentContext.awaitHoldMs()));
        assertEquals(110_000L, AwaitWishTool.holdFor(asks110, AgentContext.awaitHoldMs()));
    }

    @Test
    void aBadTimeoutArgumentFallsBackToTheDefault() {
        JsonObject bad = new JsonObject();
        bad.addProperty("timeoutSeconds", "soon");
        assertEquals(110_000L, AwaitWishTool.holdFor(bad, 0L));
    }
}
