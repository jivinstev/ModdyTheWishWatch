package com.moddingfromamod.net;

import java.util.Locale;

import com.moddingfromamod.ModdingFromAModMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * <b>Does this client run THIS Moddy jar?</b> An optional channel the core registers itself, on both sides, and never
 * sends: a client running the jar advertises it while joining, so the server can tell a friend who has Moddy from one
 * on a stock client.
 *
 * <p>Why it exists: the core's only "modded" probe, {@link ModdedClient#hasOurJar}, asks a channel that only a
 * plug-in registers, so in the public mod it is false for everyone, and a friend who joined a world opened to LAN (or
 * hosted through a relay mod) with Moddy installed was pushed the item pack as if his game had none. That push is
 * REQUIRED, and its URL named the host's loopback, which on the friend's machine is his own computer: the download
 * failed and he was disconnected. His game draws Moddy's art from the jar's own assets, exactly as the host's does
 * (D32), so it is pushed nothing ({@code ItemPackService.offerTo}).
 *
 * <p>Two things this is deliberately NOT:
 * <ul>
 *   <li><b>Not {@code hasOurJar}.</b> That one still answers "can this client take the plug-in's payloads", and only
 *       a plug-in's channels decide it, so nothing that sends a plug-in payload starts sending one to a client
 *       without the plug-in.</li>
 *   <li><b>Not a version-blind "has some Moddy".</b> The channel's id carries the mod's version
 *       ({@link #channelPath}), so a guest whose Moddy is a different release than the host's has a different channel,
 *       the optional negotiation drops it on both sides, and he is treated as a stock client: his jar's art table may
 *       not be this server's.</li>
 * </ul>
 *
 * <p>Optional, like every channel the core registers ({@link ModNetwork}): a stock client lacks it and joins exactly
 * as before. It carries no data and has no client code: its client-side handler does nothing, because nothing ever
 * sends it.
 */
public final class ModdyPresence {

    /** The empty payload. Never sent; registered so its channel is advertised. */
    public record Payload() implements CustomPacketPayload {
        @Override
        public Type<? extends CustomPacketPayload> type() {
            return ModdyPresence.type();
        }
    }

    private static final Payload ONLY = new Payload();

    /** No bytes either way. */
    public static final StreamCodec<FriendlyByteBuf, Payload> CODEC = StreamCodec.unit(ONLY);

    private static volatile CustomPacketPayload.Type<Payload> type;

    private ModdyPresence() {
    }

    /**
     * The channel's path for a mod version: {@code present/} and the version, lowercased, with every character a
     * resource path cannot hold made {@code _}. Blank becomes {@code unknown}.
     */
    public static String channelPath(String version) {
        String v = version == null ? "" : version.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty()) {
            v = "unknown";
        }
        StringBuilder out = new StringBuilder("present/");
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '_';
            out.append(ok ? c : '_');
        }
        return out.toString();
    }

    /** This jar's channel type, for this jar's version. */
    public static CustomPacketPayload.Type<Payload> type() {
        CustomPacketPayload.Type<Payload> t = type;
        if (t == null) {
            t = new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(ModdingFromAModMod.MODID, channelPath(version())));
            type = t;
        }
        return t;
    }

    private static String version() {
        try {
            return net.neoforged.fml.ModList.get().getModContainerById(ModdingFromAModMod.MODID)
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("");
        } catch (RuntimeException noModList) {
            return "";
        }
    }

    /** Register the channel, on whichever side this is. */
    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(type(), CODEC, (payload, context) -> {
            // Nothing ever sends it: the channel is the message.
        });
    }

    /** Does this player's client run this Moddy jar? False for a stock client, a different release, or no client. */
    public static boolean isPresent(ServerPlayer player) {
        return Send.canReceive(player, type());
    }
}
