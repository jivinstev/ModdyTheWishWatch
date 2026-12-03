package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Where the pack host listens and what it advertises: {@link PackHostAddress}, with no network. */
class PackHostAddressTest {

    private static final Supplier<Optional<String>> LAN = () -> Optional.of("192.168.1.20");
    private static final Supplier<Optional<String>> NONE = Optional::empty;

    private static PackHostAddress.Nic nic(String name, int index, boolean multicast, String... ipv4) {
        return new PackHostAddress.Nic(name, index, true, false, false, false, multicast, List.of(ipv4));
    }

    /** A dotted quad from its four numbers: the range edges are boundary values, not addresses of anything. */
    private static String quad(int a, int b, int c, int d) {
        return a + "." + b + "." + c + "." + d;
    }

    // ── decide ────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("single-player (not open to LAN): loopback both ways, and the interfaces are never read")
    void singlePlayerStaysOnLoopback() {
        AtomicInteger asked = new AtomicInteger();
        var e = PackHostAddress.decide("", "", false, () -> {
            asked.incrementAndGet();
            return Optional.of("192.168.1.20");
        });
        assertEquals(new PackHostAddress.Endpoint("127.0.0.1", "127.0.0.1"), e);
        assertEquals(0, asked.get());
    }

    @Test
    @DisplayName("opened to LAN, nothing set: listen on every interface, advertise the LAN address")
    void openToLanServesTheLan() {
        assertEquals(new PackHostAddress.Endpoint("0.0.0.0", "192.168.1.20"),
                PackHostAddress.decide("", "", true, LAN));
    }

    @Test
    @DisplayName("opened to LAN with no LAN address: stays on loopback rather than advertise a wildcard")
    void openToLanWithNoAddressStaysOnLoopback() {
        assertEquals(new PackHostAddress.Endpoint("127.0.0.1", "127.0.0.1"),
                PackHostAddress.decide("", "", true, NONE));
    }

    @Test
    @DisplayName("explicit properties win, open to LAN or not")
    void explicitPropertiesWin() {
        for (boolean lan : new boolean[] { false, true }) {
            assertEquals(new PackHostAddress.Endpoint("10.0.0.5", "10.0.0.5"),
                    PackHostAddress.decide("10.0.0.5", "", lan, LAN));
            assertEquals(new PackHostAddress.Endpoint("0.0.0.0", "moddy.example"),
                    PackHostAddress.decide("0.0.0.0", "moddy.example", lan, LAN));
            assertEquals(new PackHostAddress.Endpoint("127.0.0.1", "moddy.example"),
                    PackHostAddress.decide("", "moddy.example", lan, LAN));
            assertEquals(new PackHostAddress.Endpoint("127.0.0.1", "127.0.0.1"),
                    PackHostAddress.decide("127.0.0.1", "", lan, LAN));
        }
    }

    @Test
    @DisplayName("a wildcard bind is never advertised: loopback when closed, the LAN address when open")
    void aWildcardBindIsNeverAdvertised() {
        assertEquals("127.0.0.1", PackHostAddress.decide("0.0.0.0", "", false, LAN).advertise());
        assertEquals("192.168.1.20", PackHostAddress.decide("0.0.0.0", "", true, LAN).advertise());
        assertEquals("127.0.0.1", PackHostAddress.decide("::", "", true, NONE).advertise());
    }

    // ── choose ────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("only up, non-loopback interfaces and only site-local IPv4 addresses")
    void onlySiteLocalOnUpInterfaces() {
        var lo = new PackHostAddress.Nic("lo", 1, true, true, false, false, false, List.of("127.0.0.1"));
        var down = new PackHostAddress.Nic("eth1", 2, false, false, false, false, true, List.of("192.168.5.5"));
        var pub = nic("eth0", 3, true, "203.0.113.7", "169.254.3.3");
        assertEquals(Optional.empty(), PackHostAddress.choose(List.of(lo, down, pub)));
        var wlan = nic("wlan0", 4, true, "203.0.113.8", "192.168.1.20");
        assertEquals(Optional.of("192.168.1.20"), PackHostAddress.choose(List.of(lo, down, pub, wlan)));
    }

    @Test
    @DisplayName("multicast first, then not a tunnel, not virtual, then the lowest index")
    void ranking() {
        var tun = new PackHostAddress.Nic("tun0", 1, true, false, false, true, true, List.of("10.8.0.2"));
        var noMc = nic("eth9", 2, false, "10.0.0.9");
        var virt = new PackHostAddress.Nic("eth0:1", 3, true, false, true, false, true, List.of("172.16.0.3"));
        var eth = nic("eth0", 7, true, "192.168.1.20");
        var wlan = nic("wlan0", 5, true, "192.168.50.4");
        assertEquals(Optional.of("192.168.50.4"), PackHostAddress.choose(List.of(tun, noMc, virt, eth, wlan)));
        assertEquals(Optional.of("192.168.1.20"), PackHostAddress.choose(List.of(tun, noMc, virt, eth)));
        assertEquals(Optional.of("172.16.0.3"), PackHostAddress.choose(List.of(tun, noMc, virt)));
        assertEquals(Optional.of("10.8.0.2"), PackHostAddress.choose(List.of(tun, noMc)));
    }

    @Test
    @DisplayName("deterministic: the same machine gives the same answer in any listing order")
    void orderDoesNotMatter() {
        List<PackHostAddress.Nic> nics = new ArrayList<>(List.of(
                nic("eth0", 2, true, "192.168.1.30", "192.168.1.20"),
                nic("eth1", 2, true, "10.0.0.4"),
                nic("wlan0", 3, true, "192.168.1.9")));
        String first = PackHostAddress.choose(nics).orElseThrow();
        assertEquals("192.168.1.20", first);
        for (int i = 0; i < 10; i++) {
            Collections.rotate(nics, 1);
            assertEquals(first, PackHostAddress.choose(nics).orElseThrow());
            Collections.reverse(nics);
            assertEquals(first, PackHostAddress.choose(nics).orElseThrow());
        }
    }

    @Test
    @DisplayName("site-local ranges, and what is not a dotted quad")
    void siteLocal() {
        assertTrue(PackHostAddress.isSiteLocal("10.1.2.3"));
        assertTrue(PackHostAddress.isSiteLocal("172.16.0.1"));
        assertTrue(PackHostAddress.isSiteLocal("172.31.255.255"));
        assertTrue(PackHostAddress.isSiteLocal("192.168.0.1"));
        assertFalse(PackHostAddress.isSiteLocal(quad(172, 32, 0, 1)));
        assertFalse(PackHostAddress.isSiteLocal(quad(172, 15, 0, 1)));
        assertFalse(PackHostAddress.isSiteLocal(quad(192, 169, 0, 1)));
        assertFalse(PackHostAddress.isSiteLocal("8.8.8.8"));
        assertFalse(PackHostAddress.isSiteLocal("100.64.0.1"));
        assertFalse(PackHostAddress.isSiteLocal("192.168.1"));
        assertFalse(PackHostAddress.isSiteLocal("192.168.1.256"));
        assertFalse(PackHostAddress.isSiteLocal("fe80::1"));
        assertFalse(PackHostAddress.isSiteLocal(null));
        assertFalse(PackHostAddress.choose(null).isPresent());
    }
}
