package com.moddingfromamod.vanilla;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * <b>Where the pack host listens and what it advertises, decided with no Minecraft and no network.</b>
 *
 * <p>The two questions {@link PackHostConfig} answers, as pure functions of what it reads: the two properties, whether
 * the world is open to LAN, and the machine's network interfaces as plain records. {@link PackHostConfig} only
 * gathers those inputs; every choice is made here, where a unit test can drive it ({@code PackHostAddressTest}).
 *
 * <h2>The rule</h2>
 *
 * <table border="1">
 *   <caption>bind and advertise, by case</caption>
 *   <tr><th>case</th><th>bind</th><th>advertise</th></tr>
 *   <tr><td>{@code packhost.advertise} set</td><td>{@code packhost.bind}, else 127.0.0.1</td>
 *       <td>that value: explicit wins</td></tr>
 *   <tr><td>{@code packhost.bind} set</td><td>that value: explicit wins</td><td>the bind address; for a
 *       wildcard bind, the LAN address when the world is open to LAN, else loopback</td></tr>
 *   <tr><td>neither set, world open to LAN, a LAN address found</td><td>{@code 0.0.0.0}</td>
 *       <td>the LAN address</td></tr>
 *   <tr><td>neither set, otherwise (single-player, a dedicated server, no LAN address)</td><td>127.0.0.1</td>
 *       <td>127.0.0.1</td></tr>
 * </table>
 *
 * <p>Open to LAN, the host binds the wildcard, as Minecraft's own LAN listener does (it is opened with no address),
 * so the pack is reachable on every interface the game itself is. A guest is told one address, chosen by
 * {@link #choose}.
 */
public final class PackHostAddress {

    /** Listen on every interface. */
    public static final String WILDCARD = "0.0.0.0";

    private PackHostAddress() {
    }

    /**
     * One network interface, as {@link PackHostConfig} read it from {@code java.net.NetworkInterface}.
     *
     * @param name         its name ({@code eth0}, {@code en0}, {@code wlan0})
     * @param index        the OS's interface index (-1 when unknown)
     * @param up           is it up?
     * @param loopback     is it the loopback interface?
     * @param virtual      is it a sub-interface ({@code NetworkInterface.isVirtual})?
     * @param pointToPoint is it point-to-point (a VPN tunnel, typically)?
     * @param multicast    does it support multicast (Minecraft's LAN announcement is a multicast)?
     * @param ipv4         its IPv4 addresses, dotted quads
     */
    public record Nic(String name, int index, boolean up, boolean loopback, boolean virtual, boolean pointToPoint,
                      boolean multicast, List<String> ipv4) {
        public Nic {
            name = name == null ? "" : name;
            ipv4 = ipv4 == null ? List.of() : List.copyOf(ipv4);
        }
    }

    /** Where to listen and what to tell a client. */
    public record Endpoint(String bind, String advertise) {
    }

    /**
     * The endpoint, by the rule in the class Javadoc.
     *
     * @param bindProperty      {@code -Dmoddingfromamod.packhost.bind}, blank when unset
     * @param advertiseProperty {@code -Dmoddingfromamod.packhost.advertise}, blank when unset
     * @param openToLan         the integrated server has been opened to LAN (never true on a dedicated server)
     * @param lanAddress        the address {@link #choose} picked, or empty; only consulted when it can matter
     */
    public static Endpoint decide(String bindProperty, String advertiseProperty, boolean openToLan,
                                  java.util.function.Supplier<Optional<String>> lanAddress) {
        String bindProp = bindProperty == null ? "" : bindProperty.trim();
        String advertiseProp = advertiseProperty == null ? "" : advertiseProperty.trim();
        Optional<String> lan = openToLan && (bindProp.isEmpty() || isWildcard(bindProp)) && advertiseProp.isEmpty()
                ? lanAddress.get() : Optional.empty();
        String bind;
        if (!bindProp.isEmpty()) {
            bind = bindProp;
        } else if (lan.isPresent()) {
            // Open to LAN, nothing set, and a LAN address to send a guest to: listen where the game does.
            bind = WILDCARD;
        } else {
            bind = PackHostConfig.LOOPBACK;
        }
        String advertise;
        if (!advertiseProp.isEmpty()) {
            advertise = advertiseProp;
        } else if (isWildcard(bind)) {
            // 0.0.0.0 is a valid thing to LISTEN on and never a valid thing to CONNECT to.
            advertise = lan.orElse(PackHostConfig.LOOPBACK);
        } else {
            advertise = bind;
        }
        return new Endpoint(bind, advertise);
    }

    /** {@code 0.0.0.0} or {@code ::}: an address to listen on, never to connect to. */
    public static boolean isWildcard(String host) {
        return "0.0.0.0".equals(host) || "::".equals(host) || "[::]".equals(host);
    }

    /**
     * <b>The LAN address to advertise</b>: deterministic, from the interfaces alone, and with no packet sent.
     *
     * <p>Only interfaces that are up and not loopback, and only site-local IPv4 addresses (10/8, 172.16/12,
     * 192.168/16): the addresses a guest on the same home network can reach. Ranked, so the same machine always gives
     * the same answer whatever order the OS lists them in:
     * <ol>
     *   <li>supports multicast first: Minecraft announces an open LAN world by multicast, so an interface that can
     *       carry the announcement is the one a guest who saw the world in his list is on (which interface the OS
     *       routes that announcement through cannot be known without opening a socket, so it is not asked);</li>
     *   <li>not point-to-point (a VPN tunnel) and not virtual (a sub-interface);</li>
     *   <li>the lowest interface index, then the name, then the address.</li>
     * </ol>
     *
     * @return the chosen dotted quad, or empty when there is none
     */
    public static Optional<String> choose(List<Nic> nics) {
        record Pick(Nic nic, String address, long numeric) {
        }
        List<Pick> picks = new ArrayList<>();
        for (Nic nic : nics == null ? List.<Nic>of() : nics) {
            if (nic == null || !nic.up() || nic.loopback()) {
                continue;
            }
            for (String a : nic.ipv4()) {
                long n = numeric(a);
                if (n >= 0 && isSiteLocal(n)) {
                    picks.add(new Pick(nic, a.trim(), n));
                }
            }
        }
        return picks.stream()
                .min(Comparator.<Pick>comparingInt(p -> p.nic().multicast() ? 0 : 1)
                        .thenComparingInt(p -> p.nic().pointToPoint() ? 1 : 0)
                        .thenComparingInt(p -> p.nic().virtual() ? 1 : 0)
                        .thenComparingInt(p -> p.nic().index() < 0 ? Integer.MAX_VALUE : p.nic().index())
                        .thenComparing(p -> p.nic().name())
                        .thenComparingLong(Pick::numeric))
                .map(Pick::address);
    }

    /** Is this dotted quad in 10/8, 172.16/12 or 192.168/16? False for anything that is not a dotted quad. */
    public static boolean isSiteLocal(String dotted) {
        long n = numeric(dotted);
        return n >= 0 && isSiteLocal(n);
    }

    private static boolean isSiteLocal(long n) {
        long a = n >>> 24;
        long b = (n >>> 16) & 0xff;
        return a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168);
    }

    /** A dotted quad as a number, or -1 when it is not one. */
    static long numeric(String dotted) {
        if (dotted == null) {
            return -1;
        }
        String[] parts = dotted.trim().split("\\.", -1);
        if (parts.length != 4) {
            return -1;
        }
        long n = 0;
        for (String p : parts) {
            if (p.isEmpty() || p.length() > 3 || !p.chars().allMatch(Character::isDigit)) {
                return -1;
            }
            int v = Integer.parseInt(p);
            if (v > 255) {
                return -1;
            }
            n = (n << 8) | v;
        }
        return n;
    }
}
