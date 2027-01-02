package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Which network a film is played over: what the run asked for, else the film's own, else none. */
class LagInjectorTest {

    @Test
    void aRunThatNamesNoLagGetsTheFilmsOwnNetwork() {
        assertEquals("60:20", LagInjector.spec(null, "60:20"));
        assertEquals("", LagInjector.spec(null, ""), "a film with no network of its own has none");
    }

    @Test
    void whatTheRunAsksForWins() {
        assertEquals("200:60:1", LagInjector.spec("200:60:1", "60:20"));
        assertEquals("", LagInjector.spec("off", "60:20"), "lag=off is none, on a film that has one too");
        assertEquals("", LagInjector.spec("", "60:20"));
    }

    @Test
    void onlyTheWalkLookFilmHasANetworkOfItsOwn() {
        assertEquals("", VanillaWalkLookClientTest.network(), "outside that film nothing may be held back");
    }
}
