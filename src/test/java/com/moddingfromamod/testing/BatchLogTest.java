package com.moddingfromamod.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BatchLogTest {
    @Test
    void testsStartedTogetherShareABatchAndTheNextBatchStartsOnlyWhenAllEnded() {
        BatchLog log = new BatchLog();
        String first = log.started("a:one", "defaultBatch", 0, 1, 0);
        String second = log.started("a:two", "defaultBatch", 8, 1, 0);
        assertTrue(first.startsWith("[gt-batch] #1 defaultBatch origin (0,1,0) tests=[a:one]"), first);
        assertTrue(second.startsWith("[gt-batch] #1 member a:two origin (8,1,0)"), second);
        log.ended();
        log.ended();
        log.started("a:three", "defaultBatch", 0, 1, 0);
        assertEquals(2, log.placement("a:three").index());
        assertEquals(1, log.placement("a:two").index());
        assertEquals("(8,1,0)", log.placement("a:two").origin());
        assertNull(log.placement("a:never"));
    }

    @Test
    void aChangeOfDeclaredBatchIsANewBatchEvenWhileOneIsRunning() {
        BatchLog log = new BatchLog();
        log.started("a:one", "x", 0, 0, 0);
        log.started("a:two", "y", 0, 0, 0);
        assertEquals(2, log.placement("a:two").index());
    }

    @Test
    void theLogIsIdleOnlyBetweenBatches() {
        BatchLog log = new BatchLog();
        assertTrue(log.idle());
        log.started("a:one", "x", 0, 0, 0);
        log.started("a:two", "x", 0, 0, 0);
        log.ended();
        assertFalse(log.idle(), "one of its tests is still running");
        log.ended();
        assertTrue(log.idle());
        assertEquals("#1 x", log.current());
    }
}
