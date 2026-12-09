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
 *   <li><b>The Apprentice</b>: a glass beam with a bright core snaps down from above in {@link PillarLook#SNAP_TICKS}
 *   ticks, and three rings of eight glowing tiles click on one after another (about 0.4 s). Then it holds still,
 *   costing nothing but a few motes, until the commit.</li>
 *   <li><b>The Magician</b>: the column rises slowly, and rings of enchanting glyphs stack round it, one per plan step,
 *   turning in alternate directions for as long as the plan takes.</li>
 * </ul>
 * Both are the wisher's colour: the glass is the palette's, its outline glows in the palette's halo, the glyphs are
 * written in it. A faint far beam stands above the column so the pillar can still be found from anywhere. Every
 * display stands on the pillar's foot and only its pose moves, so a turning ring sends pose updates, never position
 * packets; particles go with every beat, so a Bedrock player (whose client may not draw a display) still sees it.
 */
final class PillarDraw {

    private PillarDraw() {
    }

    /** The far beam, the column and its core, in {@code o.pillar} in that order. */
    private static final int FAR = 0, COLUMN = 1, CORE = 2;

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
            // the wish must be seen: these three stand whatever the shared budget says, and are counted in it
            o.granted += FxBudget.SHARED.grantDisplays(3);
            o.pillar.add(Fx.beam(o.level, o.x, fy, o.z, Fx.FAR * 2, tag, c.haze()));
            o.pillar.add(Fx.glowBlock(o.level, PillarLook.glassOf(c), o.x, fy, o.z, Fx.FAR * 2, tag, c.halo()));
            o.pillar.add(Fx.glowBlock(o.level, "minecraft:sea_lantern", o.x, fy, o.z, Fx.FAR * 2, tag, -1));
            Fx.beamPose(o.pillar.get(FAR), PillarLook.FAR_W, PillarLook.FAR_H, 0.2f);
            if (o.snapped) {
                // back after a photograph or a chunk reload: stand up as it was, with no second snap
                Fx.column(o.pillar.get(COLUMN), 0f, PillarLook.COLUMN_W, PillarLook.COLUMN_H, 0);
                Fx.column(o.pillar.get(CORE), 0f, PillarLook.CORE_W, PillarLook.COLUMN_H, 0);
            } else if (magician) {
                Fx.column(o.pillar.get(COLUMN), 0f, PillarLook.COLUMN_W, 0.02f, 0);
                Fx.column(o.pillar.get(CORE), 0f, PillarLook.CORE_W, 0.02f, 0);
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 2f, 0.6f);
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 2f, 0.7f);
                o.level.sendParticles(ParticleTypes.ENCHANT, o.x, fy + 1, o.z, o.budget.take(now, 40), 1.5, 0.5, 1.5, 1);
            } else {
                // the Apprentice's beam starts as a sliver at the top, and snaps down on the next pass
                Fx.column(o.pillar.get(COLUMN), PillarLook.COLUMN_H, PillarLook.COLUMN_W, 0f, 0);
                Fx.column(o.pillar.get(CORE), PillarLook.COLUMN_H, PillarLook.CORE_W, 0f, 0);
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
            int ease = magician ? PillarLook.MAG_RISE : PillarLook.SNAP_TICKS;
            Fx.column(o.pillar.get(COLUMN), 0f, PillarLook.COLUMN_W, PillarLook.COLUMN_H, ease);
            Fx.column(o.pillar.get(CORE), 0f, PillarLook.CORE_W, PillarLook.COLUMN_H, ease);
            if (!magician) {
                o.level.sendParticles(ParticleTypes.END_ROD, o.x, fy + 4, o.z, o.budget.take(now, 40), 0.05, 4, 0.05, 0.02);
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
        while (o.rings.size() < want * PillarLook.APP_TILES && FxBudget.SHARED.takeDisplays(PillarLook.APP_TILES)) {
            o.granted += PillarLook.APP_TILES;
            int k = o.rings.size() / PillarLook.APP_TILES;
            double y = PillarLook.appRingY(k);
            for (int i = 0; i < PillarLook.APP_TILES; i++) {
                double a = Math.PI * 2 * i / PillarLook.APP_TILES + k * 0.4;
                Entity t = Fx.glowBlock(o.level, PillarLook.glassOf(c), o.x, fy, o.z, Fx.FAR, tag, c.halo());
                Fx.cubeAt(t, new Vector3f((float) (Math.cos(a) * PillarLook.APP_RADIUS), (float) y,
                        (float) (Math.sin(a) * PillarLook.APP_RADIUS)), 0.32f, 0.08f, 0.32f, new Quaternionf(), 0);
                o.rings.add(t);
            }
            o.level.sendParticles(ParticleTypes.ELECTRIC_SPARK, o.x, fy + y, o.z, o.budget.take(now, 25), 0.5, 0.05, 0.5, 0.4);
            Fx.dust(o.level, c.halo(), 1.0f, o.x, fy + y, o.z, o.budget.take(now, 8), 0.6, 0.05, 0.6);
            o.level.playSound(null, o.x, fy, o.z, SoundEvents.COPPER_BULB_TURN_ON, SoundSource.PLAYERS, 2f,
                    (float) (1.3 + 0.25 * k));
        }
        // a few motes up the beam, for whoever cannot see the displays (a Bedrock player)
        if (now % 8 == 0) {
            Fx.dust(o.level, c.halo(), 1.2f, o.x, fy + PillarLook.COLUMN_H / 2, o.z, o.budget.take(now, 6), 0.15,
                    PillarLook.COLUMN_H / 3, 0.15);
            o.level.sendParticles(ParticleTypes.END_ROD, o.x, fy + PillarLook.COLUMN_H / 2, o.z, o.budget.take(now, 2),
                    0.1, PillarLook.COLUMN_H / 3, 0.1, 0.01);
        }
    }

    private static void magician(WishOrbs.Orb o, int steps, float fraction, long now, String tag) {
        PillarPalette c = o.palette;
        double fy = o.foot();
        int want = PillarLook.magicianRings(steps, fraction);
        int have = o.rings.size() / PillarLook.GLYPHS;
        long seed = o.wishId.getLeastSignificantBits();
        // a ring at a time, so they visibly stack; one already earned comes back at once after a photograph
        boolean rebuilt = o.lastRing == Long.MIN_VALUE && o.lastDone >= 0;
        while (have < want && (rebuilt || o.lastRing == Long.MIN_VALUE || now - o.lastRing >= PillarLook.MAG_RING_GAP)
                && FxBudget.SHARED.takeDisplays(PillarLook.GLYPHS)) {
            o.granted += PillarLook.GLYPHS;
            int k = have;
            double y = PillarLook.magRingY(k);
            for (int i = 0; i < PillarLook.GLYPHS; i++) {
                Entity g = Fx.glyph(o.level, PillarLook.glyphs(seed, k, i), c.halo(), o.x, fy, o.z, Fx.FAR, tag);
                Fx.orbitPose(g, PillarLook.glyphAngle(k, i, now), PillarLook.MAG_RADIUS, (float) (y - 0.4), 2.6f, 0);
                o.rings.add(g);
            }
            if (!rebuilt) {
                o.level.sendParticles(ParticleTypes.ENCHANT, o.x, fy + y + 1, o.z, o.budget.take(now, 30), 1, 0.3, 1, 1.5);
                o.level.sendParticles(ParticleTypes.END_ROD, o.x, fy + y, o.z, o.budget.take(now, 10), 1, 0.05, 1, 0.02);
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 2f,
                        (float) (0.8 + 0.12 * k));
                o.level.playSound(null, o.x, fy, o.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.5f,
                        (float) (0.7 + 0.1 * k));
            }
            o.lastRing = now;
            have++;
            if (!rebuilt) {
                break;
            }
        }
        // a step done past the fifth ring: no sixth ring (the budget), a pulse up the column instead
        int done = steps <= 0 ? 0 : (int) Math.floor(Math.max(0f, Math.min(1f, fraction)) * steps + 1e-4);
        if (o.lastDone >= 0 && done > o.lastDone && want >= PillarLook.MAG_RINGS) {
            o.level.sendParticles(ParticleTypes.ENCHANT, o.x, fy + 5, o.z, o.budget.take(now, 30), 1.2, 3, 1.2, 1.2);
            Fx.dust(o.level, c.halo(), 1.4f, o.x, fy + 5, o.z, o.budget.take(now, 12), 0.4, 3, 0.4);
            o.level.playSound(null, o.x, fy, o.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.5f, 1.2f);
        }
        o.lastDone = done;
        // the turn: every few ticks a new pose, eased by the client, forever (it loops for any wait)
        if (now % PillarLook.MAG_POSE_EVERY == 0) {
            for (int n = 0; n < o.rings.size(); n++) {
                int k = n / PillarLook.GLYPHS, i = n % PillarLook.GLYPHS;
                Fx.orbitPose(o.rings.get(n), PillarLook.glyphAngle(k, i, now + PillarLook.MAG_POSE_EVERY),
                        PillarLook.MAG_RADIUS, (float) (PillarLook.magRingY(k) - 0.4), 2.6f, PillarLook.MAG_POSE_EVERY);
            }
            o.level.sendParticles(ParticleTypes.ENCHANT, o.x, fy + 4, o.z, o.budget.take(now, 6), 1.2, 3, 1.2, 0.6);
            Fx.dust(o.level, c.halo(), 1.2f, o.x, fy + PillarLook.COLUMN_H / 2, o.z, o.budget.take(now, 3), 0.15,
                    PillarLook.COLUMN_H / 3, 0.15);
        }
    }
}
