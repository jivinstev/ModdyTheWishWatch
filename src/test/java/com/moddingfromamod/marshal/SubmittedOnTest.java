package com.moddingfromamod.marshal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

/**
 * A run records the thread that submitted it. The GameTest hygiene check finishes only the wishes a test
 * body submitted on its own thread; a wish another test's driver thread submitted at the same moment
 * belongs to that test and must stay live (#244).
 */
class SubmittedOnTest {

    @Test
    void aRunNamesTheThreadThatSubmittedIt() throws InterruptedException {
        Marshal m = new Marshal(() -> 0L, () -> 2);
        UUID here = UUID.randomUUID();
        m.submit(here, UUID.randomUUID(), "on this thread");
        AtomicReference<UUID> there = new AtomicReference<>();
        Thread driver = new Thread(() -> {
            UUID id = UUID.randomUUID();
            m.submit(id, UUID.randomUUID(), "on a driver thread");
            there.set(id);
        }, "gt-driver-thread");
        driver.start();
        driver.join();
        assertEquals(Thread.currentThread().getName(), m.run(here).submittedOn());
        assertEquals("gt-driver-thread", m.run(there.get()).submittedOn());
    }
}
