package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.moddingfromamod.mob.PetBehaviours;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A creature comes to you with hearts</b> (private #3060): the cue {@link TrustPlan} decides, carried out on real
 * creatures. Each turns to the wisher, comes to him in its own moves (leaps for a small or medium one, heavy steps for a
 * large or giant one, each move re-aimed at him, on its own navigation so it goes round what is in the way), stops two
 * blocks plus its radius in front of him, faces him and holds still; five hearts rise at eye height, and his action bar
 * says "<i>name</i> trusts you", the name in his pillar colour. Several creatures come one after another; only the first
 * {@link TrustPlan#HEARTED} get hearts.
 *
 * <p>While it comes, the creature has a hidden Resistance (a landing never flashes it red) and its pet behaviour stands
 * aside ({@link PetBehaviours#cued}); every ending (done, a stop, the wisher leaving, the creature dying, a server stop)
 * gives both back. It draws no displays: only particles and sounds, through a handoff's allowance.
 *
 * <p>How it starts: {@link #ask}, from {@code ModifyMobTool} when a change turns friendly or follow on. An existing
 * creature's cue is that wish's handoff ({@link Reveals.Look#TRUST}: the commit, then the cue); a creature made in the
 * same wish plays its arrival first and the cue after ({@link ArrivalCues}).
 */
final class TrustCue extends Reveals.Anim {

    /** One creature coming to him. */
    static final class Mover {
        final Mob mob;
        final int start;
        final boolean hearts;
        TrustPlan.Size size;
        double width, height, stop;
        int moves;
        int nextMove = TrustPlan.FIRST_MOVE;
        int arrivedAt = -1;
        double dist;
        boolean over;

        Mover(Mob mob, int start, boolean hearts) {
            this.mob = mob;
            this.start = start;
            this.hearts = hearts;
        }
    }

    final UUID wisher;
    final PillarPalette pal;
    final PillarLook.Budget budget = new PillarLook.Budget();
    final List<Mover> movers = new ArrayList<>();
    int lastStart = -TrustPlan.QUEUE_GAP;
    /** The cue's own clock (a handoff steps it from its commit). */
    int clock;

    TrustCue(ServerLevel level, String tag, UUID wisher, PillarPalette pal) {
        super(level, tag);
        this.wisher = wisher;
        this.owner = wisher;
        this.pal = pal == null ? PillarPalette.CYAN : pal;
    }

    /** Add a creature: it starts {@link TrustPlan#QUEUE_GAP} after the one before. False past the cap or a repeat. */
    boolean add(Mob mob) {
        if (mob == null || movers.size() >= TrustPlan.MAX_CREATURES) {
            return false;
        }
        for (Mover m : movers) {
            if (m.mob == mob) {
                return false;
            }
        }
        int at = Math.max(clock, lastStart + TrustPlan.QUEUE_GAP);
        lastStart = at;
        movers.add(new Mover(mob, at, TrustPlan.hearts(movers.size())));
        return true;
    }

    int creatures() {
        return movers.size();
    }

    private int p(int want) {
        return budget.take(level.getServer().getTickCount(), want);
    }

    private ServerPlayer wisherHere() {
        return playerHere(level, wisher);
    }

    /** {@code id} as a player who can be come to here: online, in this level, not a spectator (a camera); else null. */
    static ServerPlayer playerHere(ServerLevel level, UUID id) {
        ServerPlayer p = id == null ? null : level.getServer().getPlayerList().getPlayer(id);
        return p != null && p.level() == level && !p.isRemoved() && !p.isSpectator() ? p : null;
    }

    /**
     * Who a creature comes to: the wish's own child ({@code wisher}) when he is here, else the creature's pet owner
     * (who it follows); never whoever is nearest, never a spectator (a camera). Null: nobody, no cue.
     */
    static UUID whoItComesTo(ServerLevel level, UUID wisher, Mob mob) {
        if (playerHere(level, wisher) != null) {
            return wisher;
        }
        String pet = PetBehaviours.ownerStored(mob);
        if (!pet.isEmpty()) {
            try {
                UUID owner = UUID.fromString(pet);
                if (playerHere(level, owner) != null) {
                    return owner;
                }
            } catch (IllegalArgumentException ignored) {
                // not a player's id
            }
        }
        return null;
    }

    @Override
    boolean step(int age) {
        clock = age;
        ServerPlayer him = wisherHere();
        boolean all = true;
        for (Mover m : movers) {
            if (m.over) {
                continue;
            }
            all = false;
            if (age < m.start) {
                continue;
            }
            // never while someone rides it: a mount he is climbing on is not shoved about
            if (him == null || !m.mob.isAlive() || m.mob.level() != level || m.mob.isVehicle()
                    || age - m.start > TrustPlan.MAX_TICKS + 20) {
                finish(m);
                continue;
            }
            stepOne(m, age - m.start, him);
        }
        return all;
    }

    private void stepOne(Mover m, int t, ServerPlayer him) {
        Mob mob = m.mob;
        if (t == 0) {
            double[] s = Fx.size(mob);
            m.width = s[0];
            m.height = s[1];
            m.size = TrustPlan.size(m.width, m.height);
            m.stop = TrustPlan.stopDistance(m.width);
            PetBehaviours.cued(mob, true);
            mob.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, TrustPlan.MAX_TICKS + 20, 255, false, false));
            face(mob, him);
            Fx.particles(level, ParticleTypes.END_ROD, mob.getX(), mob.getY() + TrustPlan.headHeight(m.height), mob.getZ(),
                    p(3), 0.2, 0.1, 0.2, 0.01);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL,
                    1.5f, 0.8f);
            return;
        }
        m.dist = Math.hypot(him.getX() - mob.getX(), him.getZ() - mob.getZ());
        if (m.arrivedAt < 0) {
            if (TrustPlan.arrived(m.dist, m.stop) || (t >= m.nextMove && m.moves >= TrustPlan.MAX_MOVES)) {
                arrive(m, t, him);
            } else if (t >= m.nextMove) {
                move(m, him);
                m.moves++;
                m.nextMove = t + TrustPlan.MOVE_EVERY;
            }
            return;
        }
        int a = t - m.arrivedAt;
        mob.getLookControl().setLookAt(him, 30f, 30f);
        if (a == TrustPlan.OPEN_TICK && m.hearts) {
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.NEUTRAL,
                    0.8f, 0.7f);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE,
                    SoundSource.NEUTRAL, 1.5f, 1.0f);
        }
        if (m.hearts && TrustPlan.heartAt(a)) {
            heart(m, him);
        }
        if (a == TrustPlan.WORDS_TICK) {
            Fx.actionBar(him, Component.empty()
                    .append(Component.literal(nameOf(mob)).withStyle(st -> st.withColor(pal.halo() & 0xFFFFFF)))
                    .append(Component.literal(" trusts you").withStyle(st -> st.withColor(0xE8E8E8))));
        }
        if (a >= TrustPlan.ARRIVAL_TICKS) {
            finish(m);
        }
    }

    /** Turn to face him, body and head. */
    private static void face(Mob mob, Entity him) {
        double dx = him.getX() - mob.getX(), dz = him.getZ() - mob.getZ();
        if (dx * dx + dz * dz < 1e-6) {
            return;
        }
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
        mob.setYRot(yaw);
        mob.yRotO = yaw;
        mob.setYBodyRot(yaw);
        mob.setYHeadRot(yaw);
        mob.getLookControl().setLookAt(him, 30f, 30f);
    }

    /** One move toward him: a leap or a heavy step, re-aimed at him, and its own walk to where it stops. */
    private void move(Mover m, ServerPlayer him) {
        Mob mob = m.mob;
        face(mob, him);
        double dx = him.getX() - mob.getX(), dz = him.getZ() - mob.getZ();
        double len = Math.max(1e-6, Math.hypot(dx, dz));
        double ux = dx / len, uz = dz / len;
        double hop = TrustPlan.hop(m.dist, m.stop);
        // where it stops: on the line to him, two blocks plus its radius short; its own navigation goes round things
        double sx = him.getX() - ux * m.stop, sz = him.getZ() - uz * m.stop;
        PetBehaviours.comeTo(mob, sx, him.getY(), sz);
        if (mob.onGround() && !Fx.flies(mob)) {
            double[] push = TrustPlan.push(m.size, hop);
            mob.setDeltaMovement(ux * push[0], push[1], uz * push[0]);
            mob.hasImpulse = true;
        }
        if (m.size.leaps()) {
            Fx.dust(level, pal.halo(), 1.0f, mob.getX(), mob.getY() + 0.2, mob.getZ(), p(4), 0.2, 0.1, 0.2);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.GOAT_LONG_JUMP, SoundSource.NEUTRAL, 0.8f,
                    m.size.pitch);
        } else {
            double r = Math.max(0.6, m.width * 0.6);
            Fx.particles(level, ParticleTypes.POOF, mob.getX(), mob.getY() + 0.1, mob.getZ(), p(14), r, 0, r, 0.04);
            Fx.dust(level, pal.halo(), 1.6f, mob.getX(), mob.getY() + 0.2, mob.getZ(), p(6), r, 0.1, r);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.IRON_GOLEM_STEP, SoundSource.NEUTRAL, 2f,
                    m.size.pitch);
            level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.RAVAGER_STEP, SoundSource.NEUTRAL, 1.5f,
                    m.size.pitch);
        }
    }

    private void arrive(Mover m, int t, ServerPlayer him) {
        m.arrivedAt = t;
        m.mob.getNavigation().stop();
        face(m.mob, him);
        m.mob.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, TrustPlan.HOLD_TICKS, 6, false, false));
    }

    /** One heart: over its head (small), or ahead of him at his eye height on its side (big). */
    private void heart(Mover m, ServerPlayer him) {
        if (TrustPlan.heartsAtHead(m.size)) {
            Fx.particles(level, ParticleTypes.HEART, m.mob.getX(), m.mob.getY() + TrustPlan.headHeight(m.height),
                    m.mob.getZ(), p(1), 0.15, 0.05, 0.15, 0);
            return;
        }
        Vec3 eye = him.getEyePosition();
        double dx = m.mob.getX() - eye.x, dz = m.mob.getZ() - eye.z;
        double len = Math.max(1e-6, Math.hypot(dx, dz));
        double ahead = TrustPlan.heartsAhead(m.dist, m.width);
        Fx.particles(level, ParticleTypes.HEART, eye.x + dx / len * ahead, eye.y + 0.1, eye.z + dz / len * ahead, p(1),
                0.25, 0.1, 0.25, 0);
    }

    /** Let one creature go: its Resistance (if still the cue's) and its pet behaviour back. */
    private static void finish(Mover m) {
        if (m.over) {
            return;
        }
        m.over = true;
        PetBehaviours.cued(m.mob, false);
        if (m.mob.isAlive()) {
            MobEffectInstance r = m.mob.getEffect(MobEffects.RESISTANCE);
            if (r != null && r.getAmplifier() == 255 && !r.isVisible()) {
                m.mob.removeEffect(MobEffects.RESISTANCE);
            }
        }
    }

    /** What to call it on his action bar: the name he gave it, a Moddy creature's own name, else its kind's name. */
    static String nameOf(Entity e) {
        if (e.hasCustomName() && e.getCustomName() != null) {
            return e.getCustomName().getString();
        }
        if (e instanceof Mob m) {
            String rig = RigAssembly.nameOf(m);
            if (rig != null && !rig.isBlank()) {
                return rig;
            }
        }
        var desc = e.getType().getDescription();
        String s = desc.getString();
        if (desc.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc && s.equals(tc.getKey())) {
            String path = Fx.typeId(e);
            path = path.substring(path.indexOf(':') + 1).replace('_', ' ');
            return path.isEmpty() ? "It" : Character.toUpperCase(path.charAt(0)) + path.substring(1);
        }
        return s;
    }

    @Override
    void end() {
        for (Mover m : movers) {
            finish(m);
        }
        super.end();
    }

    // ---- how a cue starts -------------------------------------------------------------------------------------------

    /**
     * A wish just turned friendly or follow on for {@code mob} ({@link TrustPlan#plays}, server thread). Made in this
     * wish and still arriving: the cue waits for its arrival ({@link ArrivalCues}). An existing creature: the cue is the
     * wish's handoff, played when the wish finishes ({@link Reveals#trustAsked}); when the wish has already had its moment
     * (or there is no wish), it plays now. Only with the evolved pillar; the classic one (the kill switch) is unchanged.
     */
    static void ask(UUID wishId, UUID wisher, Mob mob) {
        if (mob == null || !PillarLook.evolved() || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        // Made by this same wish and not yet seen arriving (its change came in the tick it was summoned, before the
        // summon watch hid it): it is a NEW creature, not one befriended. Its arrival plays first, and the arrival's own
        // rule brings it to him with hearts ({@link ArrivalCues#arrived}); taking it as befriended here skipped the arrival.
        if (wishId != null && !ArrivalCues.arriving(mob) && mob.tickCount < NEW_TICKS
                && wishId.toString().equals(com.moddingfromamod.mob.WishMobLimit.wishOf(mob.getUUID()))) {
            Reveals.LOGGER.info("[reveal] trust cue for {} plays after its arrival (made by this wish)", Fx.typeId(mob));
            return;
        }
        UUID asked = wisher;
        wisher = whoItComesTo(level, asked, mob);
        if (wisher == null) {
            Reveals.LOGGER.info("[reveal] trust cue for {}: nobody to come to ({} is not here as a player)",
                    Fx.typeId(mob), asked);
            return;
        }
        // once per creature: every route that sets friendly or follow, and its arrival, may all ask for the same one
        long now = level.getGameTime();
        Long last = ASKED.get(mob.getUUID());
        if (last != null && now - last >= 0 && now - last < ONCE_TICKS) {
            return;
        }
        if (ASKED.size() > 1024) {
            ASKED.clear();
        }
        ASKED.put(mob.getUUID(), now);
        final UUID to = wisher;
        if (ArrivalCues.arriving(mob)) {
            ArrivalCues.after(mob, c -> alone(level, to, mob));
            Reveals.LOGGER.info("[reveal] trust cue for {} waits for its arrival", Fx.typeId(mob));
            return;
        }
        if (wishId != null && Reveals.trustAsked(wishId, to, mob)) {
            return;          // played as the wish's handoff
        }
        alone(level, to, mob);
    }

    /** A creature this young, made by the asking wish, has not had its arrival yet: the arrival brings the cue. */
    static final int NEW_TICKS = 40;

    /** When each creature's cue was last asked for (game time): a creature comes to him once, not once per route. */
    private static final java.util.Map<UUID, Long> ASKED = new java.util.concurrent.ConcurrentHashMap<>();
    /** How long a creature's cue counts as asked: longer than any arrival and cue together. */
    static final int ONCE_TICKS = 600;

    static void forgetAsked() {
        ASKED.clear();
    }

    /** Running cues started on their own, by wisher: a second creature joins his cue rather than starting its own. */
    private static void alone(ServerLevel level, UUID wisher, Mob mob) {
        if (!mob.isAlive()) {
            return;
        }
        if (Reveals.joinTrust(level, wisher, mob)) {
            return;
        }
        if (Reveals.trustFull(level, wisher)) {
            return;          // he already has a full run of creatures coming: the rest are befriended quietly
        }
        TrustCue cue = new TrustCue(level, Fx.TAG + "_trust", wisher, WishOrbs.paletteOf(wisher));
        cue.add(mob);
        Reveals.startSoon(cue);
        ServerPlayer him = playerHere(level, wisher);
        Reveals.LOGGER.info("[reveal] trust cue for {} ({}): it comes to {}", Fx.typeId(mob), nameOf(mob),
                him == null ? wisher : him.getGameProfile().getName());
    }
}
