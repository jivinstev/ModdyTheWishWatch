package com.moddingfromamod.gatec;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.wish.reveal.PillarBridges;
import com.moddingfromamod.wish.reveal.PillarLook;
import com.moddingfromamod.wish.reveal.PillarPalette;
import com.moddingfromamod.wish.reveal.Reveals;
import com.moddingfromamod.wish.reveal.SummonWatch;
import com.moddingfromamod.wish.reveal.WishOrbs;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * <b>Gate C for the evolved wish pillar: a contact sheet of every piece, on a stock client</b>.
 *
 * <p>Stages, in front of the camera on a flat world at noon: the Apprentice's snap and rings (cyan, his own), the
 * Magician's glyph column (violet) with its rings stacking, the bridge between them, the Apprentice's item handoff,
 * a new Apprentice pillar re-forming the bridge, a snow golem built from its parts, a blueprint, the event bolt and
 * the fizzle; one photograph of each beat in the signal directory. It judges only that every photograph was taken
 * (how it looks is for a person reading the sheet).
 *
 * <pre>./tools/client-test.sh pillarlook      # photographs in /tmp/moddingfromamod-pillarlook</pre>
 */
@EventBusSubscriber(value = Dist.CLIENT)
public final class PillarLookClientTest {

    private PillarLookClientTest() {
    }

    private static final String P = ModdingFromAModMod.MODID + ".";
    private static final boolean ENABLED = "pillarlook".equalsIgnoreCase(System.getProperty(P + "testmode", ""));
    private static final Path SIG = Path.of(System.getProperty(P + "sigdir", "/tmp/moddingfromamod-pillarlook"));

    private enum Phase { WAIT_TITLE, WAIT_INGAME, SETUP, SHOW, DONE }

    private static Phase phase = Phase.WAIT_TITLE;
    private static int ticks;
    private static final List<String> NOTES = new ArrayList<>();
    private static final List<String> PROBLEMS = new ArrayList<>();

    private static final UUID MAGICIAN = UUID.nameUUIDFromBytes("gatec-pillar-magician".getBytes());
    private static final UUID A1 = UUID.nameUUIDFromBytes("gatec-pillar-a1".getBytes());
    private static final UUID A2 = UUID.nameUUIDFromBytes("gatec-pillar-a2".getBytes());
    private static final UUID M = UUID.nameUUIDFromBytes("gatec-pillar-m".getBytes());
    private static final UUID B = UUID.nameUUIDFromBytes("gatec-pillar-b".getBytes());
    private static final UUID E = UUID.nameUUIDFromBytes("gatec-pillar-e".getBytes());
    private static final UUID F = UUID.nameUUIDFromBytes("gatec-pillar-f".getBytes());
    private static final Object BUILD_KEY = new Object();

    /** The camera's feet; the stage is 12 blocks ahead (south). */
    private static double x, y, z;

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED || phase == Phase.DONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        try {
            switch (phase) {
                case WAIT_TITLE -> {
                    if (ticks > ClientHarness.TITLE_SETTLE) {
                        go(Phase.WAIT_INGAME);
                    }
                }
                case WAIT_INGAME -> {
                    if (ClientHarness.bootstrapWorld(mc, "pillar-look", ticks, true)) {
                        go(Phase.SETUP);
                    }
                }
                case SETUP -> {
                    if (ClientHarness.inWorld(mc) && ticks > ClientHarness.INGAME_SETTLE + 40) {
                        mc.options.hideGui = true;
                        server(sp -> {
                            ServerLevel level = sp.level();
                            level.setDayTime(6000);
                            x = Math.floor(sp.getX()) + 0.5;
                            y = Math.floor(sp.getY());
                            z = Math.floor(sp.getZ()) + 0.5;
                            sp.connection.teleport(x, y, z, 0f, -16f);
                            PillarBridges.presentForTest(MAGICIAN);
                        });
                        go(Phase.SHOW);
                    }
                }
                case SHOW -> show(mc);
                default -> { }
            }
        } catch (Exception e) {
            finish(false, "threw " + e);
        }
    }

    private static void show(Minecraft mc) {
        int t = ticks;
        if (t == 5) {
            server(sp -> WishOrbs.pinForFilm(sp.level(), M, x + 4, y, z + 12, 6, 0f, PillarPalette.PLAYERS.get(1),
                    PillarLook.Character.MAGICIAN, MAGICIAN));
        }
        if (t > 5 && t < 280 && t % 10 == 0) {
            float f = Math.min(1f, t / 300f);
            server(sp -> WishOrbs.pinForFilm(sp.level(), M, x + 4, y, z + 12, 6, f, PillarPalette.PLAYERS.get(1),
                    PillarLook.Character.MAGICIAN, MAGICIAN));
        }
        if (t == 20) {
            server(sp -> WishOrbs.pinForFilm(sp.level(), A1, x - 4, y, z + 12, 1, 1f, WishOrbs.paletteOf(sp.getUUID()),
                    PillarLook.Character.APPRENTICE, sp.getUUID()));
        }
        shot(mc, t, 23, "01-apprentice-snap.png");
        shot(mc, t, 40, "02-apprentice-rings-magician.png");
        shot(mc, t, 120, "03-magician-rings-bridge.png");
        if (t == 125) {
            server(sp -> {
                double[] orb = WishOrbs.release(A1);
                ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
                Reveals.play(sp.level(), Reveals.Look.ITEM, A1, orb, new double[]{x - 4, y, z + 12}, sp, sword);
            });
        }
        shot(mc, t, 125 + 18, "04-item-pop.png");
        shot(mc, t, 125 + 30, "05-item-spin.png");
        if (t == 175) {
            server(sp -> WishOrbs.pinForFilm(sp.level(), A2, x - 3, y, z + 9, 1, 1f, WishOrbs.paletteOf(sp.getUUID()),
                    PillarLook.Character.APPRENTICE, sp.getUUID()));
        }
        shot(mc, t, 200, "06-bridge-reformed.png");
        if (t == 205) {
            server(sp -> {
                ServerLevel level = sp.level();
                SummonWatch.arm(A2, sp.getUUID(), level, x - 3, y, z + 9, List.of("summon minecraft:snow_golem ~ ~ ~"));
                var golem = net.minecraft.world.entity.EntityType.byString("minecraft:snow_golem").orElseThrow()
                        .create(level, EntitySpawnReason.COMMAND);
                if (golem != null) {
                    golem.snapTo(x - 3, y, z + 9, 180f, 0f);
                    level.addFreshEntity(golem);
                }
            });
        }
        shot(mc, t, 205 + 22, "07-creature-orbit.png");
        shot(mc, t, 205 + 47, "08-creature-lock.png");
        shot(mc, t, 205 + 70, "09-snow-golem.png");
        if (t == 285) {
            server(sp -> {
                WishOrbs.drop(M);    // the Magician's long column steps aside for the rest of the sheet
                WishOrbs.pinForFilm(sp.level(), B, x, y, z + 14, 1, 1f, WishOrbs.paletteOf(sp.getUUID()),
                        PillarLook.Character.APPRENTICE, sp.getUUID());
            });
        }
        if (t == 300) {
            server(sp -> {
                sp.connection.teleport(x, y + 5, z + 7, 0f, 35f);     // look down on the blueprint
                Reveals.blueprintFor(BUILD_KEY, sp.level(), B, x, y, z + 14, 3.5, 2.5);
            });
        }
        shot(mc, t, 300 + 30, "10-blueprint-grid.png");
        if (t == 345) {
            server(sp -> {
                Reveals.shatter(BUILD_KEY);
                sp.connection.teleport(x, y, z, 0f, -16f);
            });
        }
        if (t == 360) {
            server(sp -> WishOrbs.pinForFilm(sp.level(), E, x, y, z + 14, 1, 1f, WishOrbs.paletteOf(sp.getUUID()),
                    PillarLook.Character.APPRENTICE, sp.getUUID()));
        }
        if (t == 375) {
            server(sp -> {
                double[] orb = WishOrbs.release(E);
                Reveals.play(sp.level(), Reveals.Look.EVENT, E, orb, new double[]{x, y, z + 14}, sp, ItemStack.EMPTY);
            });
        }
        shot(mc, t, 375 + 12, "11-event-bolt.png");
        shot(mc, t, 375 + 30, "12-sky-ripple.png");
        if (t == 430) {
            server(sp -> WishOrbs.pinForFilm(sp.level(), F, x, y, z + 14, 1, 1f, WishOrbs.paletteOf(sp.getUUID()),
                    PillarLook.Character.APPRENTICE, sp.getUUID()));
        }
        if (t == 445) {
            server(sp -> {
                WishOrbs.drop(F);
                Reveals.fizzle(sp.level(), F, sp.getUUID(), x, y, z + 14, WishOrbs.paletteOf(sp.getUUID()));
            });
        }
        shot(mc, t, 445 + 7, "13-fizzle.png");
        if (t == 470) {
            finish(PROBLEMS.isEmpty(), PROBLEMS.isEmpty() ? "every beat photographed" : String.join("; ", PROBLEMS));
        }
    }

    private static void shot(Minecraft mc, int t, int at, String name) {
        if (t == at) {
            String problem = ClientHarness.snap(mc, SIG, name);
            NOTES.add(name + (problem == null ? "" : " (" + problem + ")"));
            if (problem != null) {
                PROBLEMS.add(problem);
            }
        }
    }

    private static void server(java.util.function.Consumer<ServerPlayer> work) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            if (!server.getPlayerList().getPlayers().isEmpty()) {
                work.accept(server.getPlayerList().getPlayers().get(0));
            }
        });
    }

    private static void go(Phase next) {
        phase = next;
        ticks = 0;
    }

    private static void finish(boolean pass, String message) {
        PillarBridges.absentForTest(MAGICIAN);
        ClientHarness.verdict(SIG, pass, (pass ? "PASS — " : "FAIL — ") + message + "\n" + String.join("\n", NOTES));
        phase = Phase.DONE;
        Minecraft.getInstance().stop();
    }
}
