package com.moddingfromamod.wish.reveal;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Phase 1 of the evolved pillar: who is wishing, told by shape and pace</b>. Draws one {@link WishOrbs.Orb}
 * whose style is {@link PillarLook.Style#EVOLVED}; the timing and the budget are {@link PillarLook}'s.
 *
 * <ul>
 *   <li><b>The Apprentice</b>: a beam of light snaps down from the sky in {@link PillarLook#SNAP_TICKS} ticks, and three
 *   rings of eight glowing tiles click on one after another (about 0.4 s). Then it holds still, costing nothing but a
 *   few motes, until the commit.</li>
 *   <li><b>The Magician</b>: the beam rises slowly into the sky while ten rings of enchanting glyphs stack up round it
 *   from the foot, turning in alternate directions for as long as the plan takes; each step he finishes sends a pulse
 *   up through them.</li>
 * </ul>
 * The beam is light, not a post: a see-through glow and a thin bright core, flat bands that face the viewer, drawn at
 * full brightness and running the whole height of the far beam, so nothing ends partway up. Everything is the wisher's
 * colour: the glow, the core (his colour lifted toward white), the far beam, the rings, the glyphs. Every display stands
 * on the pillar's foot and only its pose moves, so a turning ring sends pose updates, never position packets; the
 * client eases each pose for longer than the gap to the next ({@link FxGlide}), so the rings glide without halting.
 * Particles go with every beat, so a Bedrock player (whose client may not draw a display) still sees it. A pillar's
 * displays come from the pillars' own allowance, {@link FxBudget#PILLARS}.
 */
final class PillarDraw {

    private PillarDraw() {
    }

    /** The far beam, the glow and the core, in {@code o.pillar} in that order. */
    static final int FAR = 0, GLOW = 1, CORE = 2;

    /** Pose the glow and the core standing {@code foot} up, {@code h} tall, eased over {@code ease} ticks. */
    static void beams(java.util.List<Entity> pillar, float foot, float h, float widen, int ease) {
        if (pillar.size() > CORE) {
            Fx.beamAt(pillar.get(GLOW), foot, PillarLook.GLOW_W * widen, h, 0.1f, ease);
            Fx.beamAt(pillar.get(CORE), foot, PillarLook.CORE_W * widen, h, 0f, ease);
        }
    }

    static void draw(WishOrbs.Orb o, int steps, float fraction, long now) {
        String tag = Fx.wishTag(o.wishId);
        double fy = o.foot();
        PillarPalette c = o.palette;
        boolean fresh = !o.shown();
        if (o.born == Long.MIN_VALUE) {
            o.born = now;
        }
        long age = now - o.born;
        boolean magician = o.character == PillarLook.Character.MAGICIAN;
        if (fresh) {
            o.rings.clear();
            // the wish must be seen: these three stand whatever the pillars' allowance says, and are counted in it
            o.granted += FxBudget.PILLARS.grantDisplays(3);
            o.pillar.add(Fx.beam(o.level, o.x, fy, o.z, Fx.FAR * 2, tag, c.haze()));
            o.pillar.add(Fx.beam(o.level, o.x, fy, o.z, Fx.FAR * 2, tag, PillarLook.glowArgb(c)));
            o.pillar.add(Fx.beam(o.level, o.x, fy, o.z, Fx.FAR * 2, tag, PillarLook.coreArgb(c)));
            for (Entity e : o.pillar) {
                Fx.glide(e, Fx.easeFor(2));      // the pillar moves (a corrected spot) every other tick
            }
            Fx.beamPose(o.pillar.get(FAR), PillarLook.FAR_W, PillarLook.FAR_H, 0.2f);
            if (o.snapped) {
                // back after a photograph or a chunk reload: stand up as it was, with no second snap
                beams(o.pillar, 0f, PillarLook.BEAM_H, 1f, 0);
            } else if (magician) {
                beams(o.pillar, 0f, 0.02f, 1f, 0);
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 2f, 0.6f);
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 2f, 0.7f);
                Fx.particles(o.level, ParticleTypes.ENCHANT, o.x, fy + 1, o.z, o.budget.take(now, 40), 1.5, 0.5, 1.5, 1);
            } else {
                // the Apprentice's beam starts as a sliver high in the sky, and snaps down on the next pass
                beams(o.pillar, PillarLook.BEAM_H, 0f, 1f, 0);
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 2f, 1.6f);
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.5f, 1.2f);
            }
            o.lastRing = Long.MIN_VALUE;
            if (!magician || !o.snapped) {
                o.lastDone = -1;
            }
            return;      // the first pose reaches the client before the snap or the rise eases from it
        }
        if (!o.snapped) {
            o.snapped = true;
            o.risen = now;
            int ease = magician ? PillarLook.MAG_RISE : PillarLook.SNAP_TICKS;
            beams(o.pillar, 0f, PillarLook.BEAM_H, 1f, ease);
            if (!magician) {
                Fx.particles(o.level, ParticleTypes.END_ROD, o.x, fy + 4, o.z, o.budget.take(now, 40), 0.05, 4, 0.05, 0.02);
            }
        }
        if (magician) {
            magician(o, steps, fraction, now, tag);
        } else {
            apprentice(o, age, now, tag);
        }
    }

    private static void apprentice(WishOrbs.Orb o, long age, long now, String tag) {
        PillarPalette c = o.palette;
        double fy = o.foot();
        int want = Math.min(PillarLook.appRingsOn(age), PillarLook.APP_RINGS);
        while (o.rings.size() < want * PillarLook.APP_TILES && FxBudget.PILLARS.takeDisplays(PillarLook.APP_TILES)) {
            o.granted += PillarLook.APP_TILES;
            int k = o.rings.size() / PillarLook.APP_TILES;
            double y = PillarLook.appRingY(k);
            for (int i = 0; i < PillarLook.APP_TILES; i++) {
                double a = Math.PI * 2 * i / PillarLook.APP_TILES + k * 0.4;
                Entity t = Fx.glowBlock(o.level, PillarLook.glassOf(c), o.x, fy, o.z, Fx.FAR, tag, c.halo());
                Fx.glide(t, Fx.easeFor(2));
                Fx.cubeAt(t, new Vector3f((float) (Math.cos(a) * PillarLook.APP_RADIUS), (float) y,
                        (float) (Math.sin(a) * PillarLook.APP_RADIUS)), 0.32f, 0.08f, 0.32f, new Quaternionf(), 0);
                o.rings.add(t);
            }
            Fx.particles(o.level, ParticleTypes.ELECTRIC_SPARK, o.x, fy + y, o.z, o.budget.take(now, 25), 0.5, 0.05, 0.5, 0.4);
            Fx.dust(o.level, c.halo(), 1.0f, o.x, fy + y, o.z, o.budget.take(now, 8), 0.6, 0.05, 0.6);
            o.level.playSound(null, o.x, fy, o.z, SoundEvents.COPPER_BULB_TURN_ON, SoundSource.PLAYERS, 2f,
                    (float) (1.3 + 0.25 * k));
        }
        // a few motes up the beam, for whoever cannot see the displays (a Bedrock player)
        if (now % 8 == 0) {
            Fx.dust(o.level, c.halo(), 1.2f, o.x, fy + PillarLook.COLUMN_H / 2, o.z, o.budget.take(now, 6), 0.15,
                    PillarLook.COLUMN_H / 3, 0.15);
            Fx.particles(o.level, ParticleTypes.END_ROD, o.x, fy + PillarLook.COLUMN_H / 2, o.z, o.budget.take(now, 2),
                    0.1, PillarLook.COLUMN_H / 3, 0.1, 0.01);
        }
    }

    private static void magician(WishOrbs.Orb o, int steps, float fraction, long now, String tag) {
        PillarPalette c = o.palette;
        double fy = o.foot();
        long rising = o.risen == Long.MIN_VALUE ? 0 : now - o.risen;
        int want = PillarLook.magicianRings(rising);
        int have = o.rings.size() / PillarLook.GLYPHS;
        long seed = o.wishId.getLeastSignificantBits();
        // ring by ring from the foot up, so they visibly stack; all of them come back at once after a photograph
        boolean rebuilt = o.lastRing == Long.MIN_VALUE && o.lastDone >= 0;
        while (have < want && FxBudget.PILLARS.takeDisplays(PillarLook.GLYPHS)) {
            o.granted += PillarLook.GLYPHS;
            int k = have;
            double y = PillarLook.magRingY(k);
            for (int i = 0; i < PillarLook.GLYPHS; i++) {
                Entity g = Fx.glyph(o.level, PillarLook.glyphs(seed, k, i), c.halo(), o.x, fy, o.z, Fx.FAR, tag);
                Fx.glide(g, Fx.easeFor(2));
                Fx.orbitPose(g, PillarLook.glyphAngle(k, i, now), PillarLook.magRadius(k), (float) (y - 0.4),
                        PillarLook.GLYPH_SCALE, 0);
                o.rings.add(g);
            }
            if (!rebuilt) {
                Fx.particles(o.level, ParticleTypes.ENCHANT, o.x, fy + y + 1, o.z, o.budget.take(now, 20), 1, 0.3, 1, 1.5);
                Fx.particles(o.level, ParticleTypes.END_ROD, o.x, fy + y, o.z, o.budget.take(now, 6), 1, 0.05, 1, 0.02);
                if (k % 2 == 0) {
                    o.level.playSound(null, o.x, fy, o.z, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 2f,
                            (float) (0.8 + 0.06 * k));
                }
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.2f,
                        (float) (0.7 + 0.06 * k));
            }
            o.lastRing = now;
            have++;
            if (!rebuilt) {
                break;
            }
        }
        // each plan step he finishes: a pulse up through the rings (the glyphs swell as it passes), particles, a chime
        int done = PillarLook.stepsDone(steps, fraction);
        if (o.lastDone >= 0 && done > o.lastDone) {
            o.pulse = now;
            Fx.particles(o.level, ParticleTypes.ENCHANT, o.x, fy + 5, o.z, o.budget.take(now, 30), 1.2, 3, 1.2, 1.2);
            Fx.dust(o.level, c.halo(), 1.4f, o.x, fy + 5, o.z, o.budget.take(now, 12), 0.4, 3, 0.4);
            o.level.playSound(null, o.x, fy, o.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.5f, 1.2f);
        }
        o.lastDone = done;
        // the turn: a new pose every pillar tick, eased for longer than the gap, forever (it loops for any wait). Each
        // pose aims where the glyph will be when its ease ends, so what is on screen keeps time with the true angle.
        if (now % PillarLook.MAG_POSE_EVERY == 0) {
            long since = o.pulse == Long.MIN_VALUE ? -1 : now - o.pulse;
            for (int n = 0; n < o.rings.size(); n++) {
                int k = n / PillarLook.GLYPHS, i = n % PillarLook.GLYPHS;
                float scale = (float) (PillarLook.GLYPH_SCALE * PillarLook.pulseScale(k, since + PillarLook.MAG_EASE));
                Fx.orbitPose(o.rings.get(n), PillarLook.glyphAngle(k, i, now + PillarLook.MAG_EASE),
                        PillarLook.magRadius(k), (float) (PillarLook.magRingY(k) - 0.4), scale, PillarLook.MAG_EASE);
            }
            if (now % 4 == 0) {
                Fx.particles(o.level, ParticleTypes.ENCHANT, o.x, fy + 4, o.z, o.budget.take(now, 6), 1.2, 3, 1.2, 0.6);
                Fx.dust(o.level, c.halo(), 1.2f, o.x, fy + PillarLook.COLUMN_H / 2, o.z, o.budget.take(now, 3), 0.15,
                        PillarLook.COLUMN_H / 3, 0.15);
            }
        }
    }
}
