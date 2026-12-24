package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.moddingfromamod.event.EventOrigin;
import com.moddingfromamod.event.StagedEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Phase 2 of the evolved pillar: the commit, and the handoff by kind</b>. Every handoff starts the same way:
 * the pillar stands again where it was, a white flash and a flare ({@link PillarLook#COMMIT_TICKS}), the colour still
 * the wisher's. Then the KIND shows in the handoff's shape, and the pillar becomes the reveal's origin:
 * <ul>
 *   <li>{@link Assemble} (creature): the column breaks into shards that fly out into an orbit and close in; a Moddy
 *   creature's own parts orbit with them and lock on one by one, and its name shows as a title; then the creature is
 *   shown (a real vanilla mob takes over with its own AI);</li>
 *   <li>{@link ItemPop} (item): the column shrinks to a point, the item pops out, spins once with its glint, and is
 *   given;</li>
 *   <li>{@link Blueprint} (build): the column sinks, a ring spreads to the build's edge and becomes the blueprint grid,
 *   which holds while the builder raises the blocks in a wave, then fades;</li>
 *   <li>{@link Bolt} (event): a bolt fires to where the event begins, where its build-up gathers, holds and pulses
 *   ({@link BuildUp}), and lets the event out;</li>
 *   <li>{@link Then} (a picture, anything else): the commit, then the classic reveal;</li>
 *   <li>{@link Fizzle} (a wish that failed): no flash; it wavers, its rings drift up, it sinks, one mote rises.</li>
 * </ul>
 * Each holds at most {@link PillarLook#MAX_HANDOFF_DISPLAYS} displays and sends at most
 * {@link PillarLook#MAX_PARTICLES_PER_TICK} particles a tick; every display is its {@code parts}, so ending it (done,
 * cut, a stop, the wisher leaving, a server stop) leaves nothing.
 */
final class Handoffs {

    private Handoffs() {
    }

    /** The shared commit: the pillar again, a flash, a flare; and the bookkeeping every handoff needs. */
    abstract static class Handoff extends Reveals.Anim {
        final PillarPalette pal;
        final double fx, fy, fz;
        final PillarLook.Budget budget = new PillarLook.Budget();
        Entity column, core;

        Handoff(ServerLevel level, String tag, PillarPalette pal, double[] foot) {
            super(level, tag);
            this.pal = pal == null ? PillarPalette.CYAN : pal;
            this.fx = foot[0];
            this.fy = foot[1];
            this.fz = foot[2];
        }

        /** Keep a piece the shared budget has room for ({@link FxBudget#SHARED}); one it refuses is not drawn. */
        Entity keep(Entity e) {
            if (e == null) {
                return null;
            }
            if (FxBudget.SHARED.grantDisplays(1) != 1) {
                e.discard();
                return null;
            }
            parts.add(e);
            return e;
        }

        /** Keep a piece whose display was already taken from the budget ({@link FxBudget#takeDisplays}, all at once). */
        Entity keepTaken(Entity e) {
            if (e == null) {
                FxBudget.SHARED.giveBack(1);
                return null;
            }
            parts.add(e);
            return e;
        }

        void drop(Entity e) {
            if (e != null) {
                e.discard();
                if (parts.remove(e)) {
                    FxBudget.SHARED.giveBack(1);
                }
            }
        }

        Entity glass(double x, double y, double z) {
            return keep(Fx.glowBlock(level, PillarLook.glassOf(pal), x, y, z, Fx.FAR, tag, pal.halo()));
        }

        int p(int want) {
            return budget.take(level.getServer().getTickCount(), want);
        }

        /** The pillar's beam again: its glow and its bright core, the whole height, in the wisher's colour. */
        Entity beam(int argb) {
            return keep(Fx.beam(level, fx, fy, fz, Fx.FAR * 2, tag, argb));
        }

        /** Pose the glow ({@link #column}) standing {@code foot} up, {@code w} wide and {@code h} tall. */
        void glow(float foot, float w, float h, int ease) {
            Fx.beamAt(column, foot, w, h, 0.1f, ease);
        }

        /** The commit's ticks: the same for every kind. */
        void commit(int age) {
            if (age == 0) {
                column = beam(PillarLook.glowArgb(pal));
                core = beam(PillarLook.coreArgb(pal));
                glow(0f, PillarLook.GLOW_W, PillarLook.BEAM_H, 0);
                Fx.beamAt(core, 0f, PillarLook.CORE_W, PillarLook.BEAM_H, 0f, 0);
                Fx.flash(level, fx, fy + 2, fz, 1, 0);
                Fx.dust(level, pal.halo(), 2.0f, fx, fy + 4, fz, p(30), 0.4, 3, 0.4);
                Fx.particles(level, ParticleTypes.END_ROD, fx, fy + 4, fz, p(14), 0.3, 3, 0.3, 0.05);
                Fx.particles(level, ParticleTypes.ELECTRIC_SPARK, fx, fy + 2, fz, p(4), 0.8, 1.5, 0.8, 0.2);
                level.playSound(null, fx, fy, fz, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 3f, 1.2f);
                level.playSound(null, fx, fy, fz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 2f, 1.6f);
            } else if (age == 1) {
                glow(0f, PillarLook.GLOW_W * 2.2f, PillarLook.BEAM_H, 3);     // the flare
            } else if (age == 4) {
                glow(0f, PillarLook.GLOW_W * 1.3f, PillarLook.BEAM_H, 3);
            }
        }

        @Override
        void end() {
            FxBudget.SHARED.giveBack(parts.size());
            super.end();
            column = null;
            core = null;
        }
    }

    /** The commit, then a classic reveal from the pillar (a picture's frame, anything else's burst). */
    static final class Then extends Handoff {
        final Supplier<Reveals.Anim> next;
        Reveals.Anim inner;

        Then(ServerLevel level, String tag, PillarPalette pal, double[] foot, Supplier<Reveals.Anim> next) {
            super(level, tag, pal, foot);
            this.next = next;
        }

        @Override
        boolean step(int age) {
            if (age < PillarLook.COMMIT_TICKS) {
                commit(age);
                return false;
            }
            if (inner == null) {
                drop(column);
                drop(core);
                inner = next.get();
            }
            boolean done = inner.step(age - PillarLook.COMMIT_TICKS);
            inner.age = age - PillarLook.COMMIT_TICKS;
            return done;
        }

        @Override
        boolean hiddenFrom(List<ServerPlayer> eyes) {
            return inner != null ? inner.hiddenFrom(eyes) : super.hiddenFrom(eyes);
        }

        @Override
        void end() {
            if (inner != null) {
                inner.end();
            }
            super.end();
        }
    }

    // ---- creature ----------------------------------------------------------------------------------------------

    /**
     * Creature: shards fly out of the column into an orbit and close in; the creature is shown at the lock. A Moddy
     * creature (a rig: a sculpt, an Apprentice body) is built from its own parts ({@link RigAssembly}): they appear
     * round the spot, orbit with the shards and lock on one by one, then its name shows as a title and it comes to
     * life. A real vanilla mob summoned for the wish is hidden on arrival ({@link SummonWatch}) and takes over at the
     * lock with its own AI; one that arrives mid-orbit (a served wish's commands run at the climax) is attached and
     * shown at the lock too. Every creature gets this same handoff: there is no special case for any kind of mob.
     */
    static final class Assemble extends Handoff {
        final List<Entity> shards = new ArrayList<>();
        /** The real mobs to show at the lock (attached as they arrive). */
        final List<Entity> mobs = new ArrayList<>();
        final RigAssembly rigs;
        boolean locked;

        Assemble(ServerLevel level, String tag, PillarPalette pal, double[] foot, List<Entity> arrived) {
            super(level, tag, pal, foot);
            if (arrived != null) {
                mobs.addAll(arrived);
            }
            this.rigs = new RigAssembly(level, fx, fy, fz, this::p);
        }

        /**
         * Once a big creature joins before the lock (a served wish's summon runs at this handoff's climax), the handoff
         * goes on as that creature's entrance ({@link Entrance}): the shards give way to the rumble, the dark ring and
         * the rise, and every creature of the wish rises and lands with it.
         */
        Entrance boss;
        int bossFrom;

        /** A mob arrived for this wish mid-handoff: shown at the lock, or at once when the lock has passed. */
        boolean attach(Entity mob) {
            return attach(mob, !Fx.has(mob, SummonWatch.HIDDEN_TAG));
        }

        /** As {@link #attach(Entity)}; {@code own}: it plays its own entrance (never hidden). */
        boolean attach(Entity mob, boolean own) {
            if (boss != null) {
                return boss.attach(mob, own);
            }
            if (locked) {
                return false;
            }
            mobs.add(mob);
            if (!rigs.any() && Entrance.big(mob) && level.getServer() != null) {
                // the big creature's entrance takes over the handoff already running: no second reveal
                for (Entity e : new ArrayList<>(parts)) {
                    drop(e);
                }
                shards.clear();
                column = core = null;
                boss = new Entrance(level, tag, pal, new double[] {fx, fy, fz}, null);
                for (Entity m : mobs) {
                    boss.attach(m, m == mob ? own : !Fx.has(m, SummonWatch.HIDDEN_TAG));
                }
                boss.wishId = wishId;
                boss.owner = owner;
                bossFrom = age;
                Reveals.entranceStarted();
                Reveals.LOGGER.info("[reveal] a big creature joined wish {}'s creature handoff: it becomes its entrance",
                        wishId == null ? "-" : wishId.toString().substring(0, 8));
            }
            return true;
        }

        boolean lockedYet() {
            return locked;
        }

        /** Can it still take over a rig that stands up beside it (no part can have locked yet)? */
        boolean claiming() {
            return boss == null && !locked && !rigs.over && age < PillarLook.COMMIT_TICKS + AssemblyPlan.FIRST_LOCK_FROM;
        }

        /** The rigs being built (tests). */
        RigAssembly rigs() {
            return rigs;
        }

        /** The age the creatures are shown at: a rig's own finish when one is being built, else the shards' lock. */
        int lockAge() {
            return rigs.any() ? PillarLook.COMMIT_TICKS + rigs.done() : PillarLook.CREATURE_LOCK;
        }

        /** The shards' clock: stretched to end on the lock however long it is. */
        private double shardAge(int age) {
            int lock = lockAge();
            if (lock == PillarLook.CREATURE_LOCK || age <= PillarLook.COMMIT_TICKS) {
                return age;
            }
            return PillarLook.COMMIT_TICKS + (age - PillarLook.COMMIT_TICKS)
                    * (double) (PillarLook.CREATURE_LOCK - PillarLook.COMMIT_TICKS) / (lock - PillarLook.COMMIT_TICKS);
        }

        @Override
        boolean step(int age) {
            if (boss != null) {
                return boss.step(PillarLook.COMMIT_TICKS + age - bossFrom);
            }
            rigs.owner = owner;
            // a rig that stands up before any part can lock is built; the commit hides its parts first
            if (!locked && age < PillarLook.COMMIT_TICKS + AssemblyPlan.FIRST_LOCK_FROM) {
                rigs.claim();
            }
            if (age < PillarLook.COMMIT_TICKS) {
                commit(age);
                return false;
            }
            if (age == PillarLook.COMMIT_TICKS) {
                drop(column);
                drop(core);
                for (int i = 0; i < PillarLook.SHARDS; i++) {
                    Entity sh = glass(fx, fy + 1 + i * 1.7, fz);
                    Fx.cube(sh, 0.5f, 0.5f, 0.5f, new Quaternionf(), 0);
                    shards.add(sh);
                }
                level.playSound(null, fx, fy, fz, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 3f, 0.8f);
                level.playSound(null, fx, fy, fz, SoundEvents.ILLUSIONER_CAST_SPELL, SoundSource.PLAYERS, 2f, 1.2f);
            }
            int lockAt = lockAge();
            if (age < lockAt) {
                if (rigs.any()) {
                    rigs.step(age - PillarLook.COMMIT_TICKS + 1);
                }
                double sa = shardAge(age);
                double t;
                // shards: out of the column into the orbit, round, then in to the middle
                for (int i = 0; i < shards.size(); i++) {
                    double a = Math.PI * 2 * i / shards.size() + sa * 0.22;
                    double r, y;
                    if (sa < PillarLook.CREATURE_ORBIT) {
                        t = (sa - PillarLook.COMMIT_TICKS) / (double) (PillarLook.CREATURE_ORBIT - PillarLook.COMMIT_TICKS);
                        r = 3 * ease(t);
                        y = fy + (1 + i * 1.7) * (1 - t) + 1.5 * t;
                    } else if (sa < PillarLook.CREATURE_CLOSE) {
                        t = (sa - PillarLook.CREATURE_ORBIT) / (double) (PillarLook.CREATURE_CLOSE - PillarLook.CREATURE_ORBIT);
                        r = 3 - 1.4 * t;
                        y = fy + 1.5 + 0.3 * Math.sin(sa * 0.3 + i);
                    } else {
                        t = (sa - PillarLook.CREATURE_CLOSE) / (double) (PillarLook.CREATURE_LOCK - PillarLook.CREATURE_CLOSE);
                        r = 1.6 * (1 - ease(t));
                        y = fy + 1.5 - 0.5 * t;
                    }
                    Entity sh = shards.get(i);
                    if (sh != null) {
                        sh.snapTo(fx + Math.cos(a) * r, y, fz + Math.sin(a) * r, 0f, 0f);
                        float s = (float) (sa < PillarLook.CREATURE_CLOSE ? 0.5 : 0.5 * (1 - t) + 0.05);
                        Fx.cube(sh, s, s, s, new Quaternionf().rotationXYZ((float) (sa * 0.3), (float) (sa * 0.2 + i), 0), 2);
                    }
                }
                if (age % 3 == 0) {
                    Fx.dust(level, pal.halo(), 1.2f, fx, fy + 1.5, fz, p(10), 1.6, 0.4, 1.6);
                    Fx.particles(level, ParticleTypes.END_ROD, fx, fy + 0.3, fz, p(3), 1.2, 0.1, 1.2, 0.02);
                }
                return false;
            }
            if (age == lockAt) {
                locked = true;
                for (Entity e : new ArrayList<>(parts)) {
                    drop(e);
                }
                shards.clear();
                Fx.flash(level, fx, fy + 1, fz, 1, 0.5);
                Fx.particles(level, ParticleTypes.TOTEM_OF_UNDYING, fx, fy + 1, fz, p(40), 1.2, 1.2, 1.2, 0.3);
                Fx.dust(level, pal.halo(), 1.5f, fx, fy + 1, fz, p(8), 0.8, 0.8, 0.8);
                level.playSound(null, fx, fy, fz, SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.PLAYERS, 2f, 1.2f);
                rigs.finish(owner);
                showMobs();
            }
            return age >= lockAt + (PillarLook.CREATURE_TICKS - PillarLook.CREATURE_LOCK);
        }

        private void showMobs() {
            for (Entity m : mobs) {
                SummonWatch.show(m);
                ArrivalCues.arrived(m, owner);  // its arrival is over (one never hidden too): what waited for it plays now
            }
        }

        @Override
        boolean hiddenFrom(List<ServerPlayer> eyes) {
            return boss != null ? boss.hiddenFrom(eyes) : super.hiddenFrom(eyes);
        }

        @Override
        void end() {
            if (boss != null) {
                boss.end();
            }
            locked = true;
            rigs.end();         // whatever ended it, every part of a rig is back where it stands and the rig is let go
            showMobs();         // whatever ended it, a hidden mob is never left hidden
            SummonWatch.disarm(wishId);
            super.end();
        }
    }

    // ---- item --------------------------------------------------------------------------------------------------

    /** Item: the column shrinks to a point, the item pops out, spins once with its glint, and is given. */
    static final class ItemPop extends Handoff {
        final ServerPlayer player;
        ItemStack stack;
        /** What it holds for him (the give already ran and it was taken back): given when it lands, or at its end. */
        Reveals.Held held;
        boolean delivered;
        Entity item, count;
        /** The glint's star: its across and up bars, while it flashes. */
        Entity[] star;
        double ix, iy, iz;

        ItemPop(ServerLevel level, String tag, PillarPalette pal, double[] foot, ServerPlayer player, ItemStack stack) {
            this(level, tag, pal, foot, player, stack, null);
        }

        ItemPop(ServerLevel level, String tag, PillarPalette pal, double[] foot, ServerPlayer player, ItemStack stack,
                Reveals.Held held) {
            super(level, tag, pal, foot);
            this.player = player;
            this.stack = stack == null ? ItemStack.EMPTY : stack;
            this.held = held;
        }

        /**
         * The glint (#3064): the item is at full size, so a white star flashes on it (two bars that always face whoever
         * looks, twice the prototype's size: "bigger star"), with a flash, sparks and his colour, a high chime; and when
         * the item has a name of its own, that name as a title in his colour ({@link ItemGlint#nameFor}).
         */
        void glint() {
            Entity across = keep(Fx.facingBar(level, ix, iy, iz, tag, ItemGlint.STAR_RGB));
            Entity up = keep(Fx.facingBar(level, ix, iy, iz, tag, ItemGlint.STAR_RGB));
            Fx.barPose(across, ItemGlint.STAR_ACROSS, ItemGlint.STAR_THICK, 0f, ItemGlint.STAR_ON);
            Fx.barPose(up, ItemGlint.STAR_UP, ItemGlint.STAR_THICK, (float) (Math.PI / 2), ItemGlint.STAR_ON);
            star = new Entity[] {across, up};
            // no FLASH particle here: on 1.21.8 it draws a big grey-white square against the sky; the star is the flash
            Fx.particles(level, ParticleTypes.END_ROD, ix, iy, iz, p(ItemGlint.SPARKS), 0.05, 0.05, 0.05, 0.12);
            Fx.particles(level, ParticleTypes.ELECTRIC_SPARK, ix, iy, iz, p(ItemGlint.ELECTRIC), 0.3, 0.3, 0.3, 0.4);
            Fx.dust(level, pal.halo(), 1.0f, ix, iy, iz, p(ItemGlint.DUST), 0.35, 0.35, 0.35);
            level.playSound(null, ix, iy, iz, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 3f, 2f);
            level.playSound(null, ix, iy, iz, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 1.5f, 1.8f);
            String name = titleName(stack);
            if (name != null) {
                Titles.send(level, ix, iy, iz, CreatureTitle.of(name), pal.halo() & 0xFFFFFF, owner);
            }
            titled = name;
        }

        /** The name the glint showed as a title, or null (tests). */
        String titled;

        /** The item's own name, by {@link ItemGlint#nameFor}: read off its data, the same for every item. */
        static String titleName(ItemStack stack) {
            if (stack == null || stack.isEmpty()) {
                return null;
            }
            var custom = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
            // 26.3: getPatch throws for a type the patch does not touch, and is null for a removed one.
            var patches = stack.getComponentsPatch();
            var patch = patches.isPatched(net.minecraft.core.component.DataComponents.ITEM_NAME)
                    ? patches.getPatch(net.minecraft.core.component.DataComponents.ITEM_NAME) : null;
            String setName = patch == null ? null : patch.getString();
            var hover = stack.getItem().getName(stack);
            String key = hover.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                    ? tc.getKey() : null;
            String ns = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace();
            return ItemGlint.nameFor(custom == null ? null : custom.getString(), setName, ns, hover.getString(), key,
                    stack.getCount());
        }

        /**
         * A give that came after the pop (#3195): the reveal ticked past its pop before the give's take-back ran. Show
         * THAT in place of the stand-in, and when the glint has already been, its name as the title now, so he still
         * sees what it is before it reaches his hands (the hold itself is picked up by {@link #giveHeld}).
         */
        void adoptLate(int age) {
            ItemStack late = Reveals.takeGiven(wishId);
            if (late == null || late.isEmpty()) {
                return;
            }
            stack = late;
            if (item != null) {
                Entity was = item;
                ItemStack shown = late.copy();
                shown.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                item = keep(Fx.item(level, shown, was.getX(), was.getY(), was.getZ(), tag));
                Fx.itemPose(item, 1.3f, new Quaternionf(), 0);
                drop(was);
            }
            if (age > PillarLook.ITEM_SPIN && titled == null) {
                String name = titleName(stack);
                if (name != null) {
                    Titles.send(level, ix, iy, iz, CreatureTitle.of(name), pal.halo() & 0xFFFFFF, owner);
                }
                titled = name;
            }
        }

        /** Give what it holds, once. */
        void giveHeld() {
            if (held == null && !delivered) {
                held = Reveals.takeHeld(wishId);       // a give that came after the handoff started
            }
            if (held != null && !delivered) {
                delivered = true;
                Reveals.deliver(held);
            }
        }

        @Override
        void end() {
            giveHeld();          // cut short (a stop, his leaving, a photograph, a server stop): still his
            super.end();
        }

        @Override
        boolean step(int age) {
            if (age < PillarLook.COMMIT_TICKS) {
                commit(age);
                return false;
            }
            if (age == PillarLook.COMMIT_TICKS) {
                drop(core);
                glow(1.4f, 0.08f, 0.2f, PillarLook.ITEM_POP - PillarLook.COMMIT_TICKS);
                level.playSound(null, fx, fy, fz, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 3f, 1.4f);
            }
            if (age == PillarLook.ITEM_POP) {
                // the real thing, when its give came after this handoff started (a made item: make_item queued the
                // handoff, the give that puts it in his hands runs a moment later): pop THAT, not a stand-in
                ItemStack late = Reveals.takeGiven(wishId);
                if (late != null && !late.isEmpty()) {
                    stack = late;
                }
                if (held == null) {
                    held = Reveals.takeHeld(wishId);
                }
                drop(column);
                ix = fx;
                iy = fy + 1.5;
                iz = fz;
                ItemStack shown = stack.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.NETHER_STAR) : stack.copy();
                shown.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                item = keep(Fx.item(level, shown, ix, iy, iz, tag));
                Fx.itemPose(item, 0.01f, new Quaternionf(), 0);
                if (stack.getCount() > 1) {
                    count = keep(Fx.label(level, "×" + stack.getCount(), pal.halo(), ix, iy - 0.95, iz, tag));
                }
                Fx.flash(level, ix, iy, iz, 1, 0);
                Fx.dust(level, pal.halo(), 0.8f, ix, iy, iz, p(12), 0.7, 0.7, 0.7);
                level.playSound(null, ix, iy, iz, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 2f, 1.6f);
            }
            if (age > PillarLook.ITEM_POP && !delivered) {
                adoptLate(age);
            }
            if (age == PillarLook.ITEM_POP + 1) {
                Fx.itemPose(item, 1.3f, new Quaternionf().rotationY((float) (Math.PI / 2)), PillarLook.ITEM_SPIN - PillarLook.ITEM_POP - 1);
            }
            if (age == PillarLook.ITEM_SPIN) {
                glint();
            }
            if (star != null) {
                int g = age - PillarLook.ITEM_SPIN;
                if (g == ItemGlint.STAR_FADE_AT) {
                    Fx.barPose(star[0], 0f, 0f, 0f, ItemGlint.STAR_FADE);
                    Fx.barPose(star[1], 0f, 0f, (float) (Math.PI / 2), ItemGlint.STAR_FADE);
                } else if (g == ItemGlint.STAR_GONE) {
                    drop(star[0]);
                    drop(star[1]);
                    star = null;
                }
            }
            if (age >= PillarLook.ITEM_SPIN && age < PillarLook.ITEM_SPIN_END && (age - PillarLook.ITEM_SPIN) % 4 == 0) {
                int q = (age - PillarLook.ITEM_SPIN) / 4 + 2;      // a quarter turn each beat: once round
                Fx.itemPose(item, 1.3f, new Quaternionf().rotationY((float) (q * Math.PI / 2)), 4);
                Fx.particles(level, ParticleTypes.WAX_ON, ix, iy, iz, p(4), 0.3, 0.3, 0.3, 0);
            }
            if (age >= PillarLook.ITEM_SPIN_END) {
                // given: it flies to him in a low arc, turning, full size until the last stretch, and shrinks into his
                // hands. The flight is long enough to follow by eye ({@link PillarLook#ITEM_FLY}), and the display is
                // held at his hands for the client's glide to land ({@link PillarLook#ITEM_LAND}) before it goes.
                double t = PillarLook.itemFlight(age);
                double tx = ix, ty = iy + 0.6, tz = iz;
                if (player != null && !player.isRemoved() && player.level() == level) {
                    var look = player.getLookAngle();
                    var flat = new net.minecraft.world.phys.Vec3(look.x, 0, look.z);
                    flat = flat.lengthSqr() < 1e-6 ? flat : flat.normalize();
                    tx = player.getX() + flat.x * 0.6;
                    ty = player.getEyeY() - 0.6;
                    tz = player.getZ() + flat.z * 0.6;
                }
                double e = ease(t);
                if (item != null) {
                    double lift = PillarLook.itemArc(t, Math.hypot(tx - ix, tz - iz));
                    item.snapTo(ix + (tx - ix) * e, iy + (ty - iy) * e + lift, iz + (tz - iz) * e, 0f, 0f);
                    Fx.itemPose(item, (float) (1.3 * PillarLook.itemShrink(t) + 0.01),
                            new Quaternionf().rotationY((float) (2 * Math.PI * (1 + t))), Fx.easeFor(1));
                    if (age % 2 == 0) {
                        Fx.dust(level, pal.halo(), 0.9f, item.getX(), item.getY(), item.getZ(), p(3), 0.08, 0.08, 0.08);
                    }
                }
                if (age == PillarLook.ITEM_SPIN_END) {
                    level.playSound(null, ix, iy, iz, SoundEvents.ALLAY_THROW, SoundSource.PLAYERS, 2f, 1.2f);
                }
                if (count != null && age == PillarLook.ITEM_SPIN_END) {
                    Fx.vanish(count, 3);
                }
                if (age == PillarLook.ITEM_TICKS) {
                    giveHeld();          // pop, spin, fly, THEN it is his
                    level.playSound(null, tx, ty, tz, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 2f, 1.0f);
                    Fx.dust(level, pal.halo(), 1.0f, tx, ty, tz, p(12), 0.2, 0.2, 0.2);
                }
            }
            return age >= PillarLook.ITEM_TICKS;
        }
    }

    // ---- event -------------------------------------------------------------------------------------------------

    /**
     * Event (#3059, then the event's build-up): the beam draws up to a point and waits for the event to say
     * where it begins ({@link EventCue}); a bolt fires from the pillar's top to THAT point (over the pillar when the
     * event reports none); there the event's {@link BuildUp} plays in his colour, drawn from the envelope the event
     * reports (its own width, depth, height and flare: a flat ring for a crack, a funnel as tall as a tornado, a wall as
     * wide as a wave), and at its pulse the event, held until now, is let out.
     */
    static final class Bolt extends Handoff {
        Entity boltA, boltB;
        /** Where the build-up plays, once known; and the events it lets out at the pulse (none: over the pillar). */
        double ox, oy, oz;
        final List<EventCue.Cue> cues = new ArrayList<>();
        /** The handoff tick the bolt fired, or -1 while it is still looking for where its event begins. */
        int fired = -1;
        Lead lead;

        Bolt(ServerLevel level, String tag, PillarPalette pal, double[] foot) {
            super(level, tag, pal, foot);
        }

        /** Still looking for its event's origin (an event staged now is held for it). */
        boolean waiting() {
            return fired < 0;
        }

        @Override
        boolean step(int age) {
            if (age < PillarLook.COMMIT_TICKS) {
                commit(age);
                return false;
            }
            if (age == PillarLook.COMMIT_TICKS) {
                drop(core);
                glow((float) (PillarLook.TOP - 1.2), 0.22f, 2.5f, PillarLook.EVENT_FIRE - PillarLook.COMMIT_TICKS);
                level.playSound(null, fx, fy, fz, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 3f, 1.4f);
            }
            if (fired < 0) {
                if (age < PillarLook.EVENT_FIRE) {
                    return false;
                }
                EventCue.Cue cue = EventCue.claim(level, owner, fx, fy, fz);
                if (cue == null && age < PillarLook.EVENT_FIRE + PillarLook.ORIGIN_WAIT) {
                    if (age % 4 == 0) {
                        Fx.dust(level, pal.halo(), 1.2f, fx, fy + PillarLook.TOP, fz, p(4), 0.15, 0.15, 0.15);
                    }
                    return false;           // the event is not staged yet: it will be held for us when it is
                }
                if (cue != null) {
                    cues.add(cue);
                    cues.addAll(EventCue.claimSiblings(cue));   // a second event of his, staged with it, goes with it
                }
                var o = cue == null ? null : cue.event().origin();
                if (o == null) {
                    o = EventOrigin.flat(fx, fy + PillarLook.SKY_POINT, fz, 2 * PillarLook.SKY_RING, null);
                }
                ox = o.x();
                oy = o.y();
                oz = o.z();
                fired = age;
                lead = new Lead(this, o, this::letOut);
                Reveals.LOGGER.info("[reveal] event bolt for wish {} fires to {} {} {} ({}, build-up {}x{}x{} top x{})",
                        wishId == null ? "-" : wishId.toString().substring(0, 8), Math.round(ox), Math.round(oy),
                        Math.round(oz), cue != null ? "where the event begins" : "over the pillar",
                        Math.round(o.width()), Math.round(o.depth()), Math.round(o.height()),
                        String.format("%.1f", o.topScale()));
                fire();
            }
            int b = age - fired;
            if (b < PillarLook.BOLT_TICKS) {
                return false;
            }
            if (b == PillarLook.BOLT_TICKS) {
                drop(boltA);
                drop(boltB);
                drop(column);
                boltA = boltB = column = null;
                lead.start();
            }
            return lead.step(b - PillarLook.BOLT_TICKS);
        }

        /** The bolt: two crossed bands of light from the pillar's top to the point, drawn out over BOLT_TICKS. */
        private void fire() {
            double ty = fy + PillarLook.TOP;
            Vector3f to = new Vector3f((float) (ox - fx), (float) (oy - ty), (float) (oz - fz));
            int argb = PillarLook.coreArgb(pal) | 0xFF000000;
            boltA = keep(Fx.band(level, fx, ty, fz, Fx.FAR * 2, tag, argb));
            boltB = keep(Fx.band(level, fx, ty, fz, Fx.FAR * 2, tag, argb));
            Fx.ribbon(boltA, new Vector3f(), new Vector3f(), 0f, 0f);
            Fx.ribbon(boltB, new Vector3f(), new Vector3f(), 0f, 0f);
            Fx.ribbon(boltA, new Vector3f(), to, 0.3f, 0f, PillarLook.BOLT_TICKS - 2);
            Fx.ribbon(boltB, new Vector3f(), to, 0.3f, (float) (Math.PI / 2), PillarLook.BOLT_TICKS - 2);
            level.playSound(null, fx, fy, fz, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 3f, 0.8f);
            for (int k = 1; k <= 6; k++) {
                double t = k / 6.0;
                Fx.particles(level, ParticleTypes.END_ROD, fx + (ox - fx) * t, ty + (oy - ty) * t, fz + (oz - fz) * t,
                        p(3), 0.1, 0.1, 0.1, 0.02);
            }
        }

        private void letOut() {
            for (EventCue.Cue c : cues) {
                c.event().releaseForReveal();
            }
        }

        @Override
        void end() {
            letOut();      // whatever ended it, the event is never kept waiting
            super.end();
        }
    }

    /**
     * <b>An event's build-up with no pillar up</b> (a schedule, a grown-up's {@code /moddyevent stage}, an event whose
     * wish's pillar has gone): the same {@link BuildUp} at where the event begins, without the commit or the bolt, in
     * the colour of whoever it is for (a world's or nobody's: crimson). It holds every event it was given and lets them
     * all out at its pulse; whatever ends it lets them out too. Events of one player staged within
     * {@link #SHARE_MS} of each other share one build-up.
     */
    static final class Alone extends Handoff {
        /** Two events of one player staged this close together share the first one's build-up. */
        static final long SHARE_MS = 2_000;
        final List<StagedEvent> events = new ArrayList<>();
        final long startedMs = System.currentTimeMillis();
        final Lead lead;

        Alone(ServerLevel level, String tag, PillarPalette pal, StagedEvent first) {
            super(level, tag, pal, new double[] {first.origin().x(), first.origin().y(), first.origin().z()});
            events.add(first);
            lead = new Lead(this, first.origin(), this::letOut);
        }

        /** Can an event of the same player staged at {@code nowMs} still join this build-up? */
        boolean joinable(long nowMs) {
            return !lead.pulsed && nowMs - startedMs <= SHARE_MS;
        }

        void join(StagedEvent e) {
            events.add(e);
        }

        @Override
        boolean step(int age) {
            if (age == 0) {
                lead.start();
            }
            return lead.step(age);
        }

        private void letOut() {
            for (StagedEvent e : events) {
                e.releaseForReveal();
            }
        }

        @Override
        void end() {
            letOut();
            super.end();
        }
    }

    /**
     * <b>The build-up itself</b>, drawn for a {@link Bolt} or {@link Alone} from an event's envelope
     * ({@link EventOrigin}) by the one parametric {@link BuildUp}: the same code for every event. Its particles and
     * sounds follow what the envelope is made of and where it stands, as data: the event's own block (water splashes,
     * anything else crumbles), else the world at its foot (in the air: sparks; in water: splashes; on the ground: crumbs
     * of the ground). Its displays are all taken from {@link FxBudget#SHARED} at once or not at all; refused, the sounds
     * and particles still play, and the event is still held and let out at the pulse. Particles go through the
     * handoff's own allowance ({@link Handoff#p}), the pulse's burst spread over two ticks.
     */
    static final class Lead {
        /** What its particles and sounds are: decided from data, never from what kind of event it is. */
        enum Surface { SKY, GROUND, WATER }

        final Handoff h;
        final EventOrigin o;
        final double ox, oy, oz;
        final Runnable onPulse;
        /** Each envelope it draws: one, or one at the feet of each player near. */
        final List<double[]> spots = new ArrayList<>();
        BuildUp.Shape shape;
        /** The panes, spot by spot, ring by ring; empty when the budget refused them. */
        final List<Entity> panes = new ArrayList<>();
        Entity heart;
        Surface surface = Surface.SKY;
        BlockState crumbs;
        boolean pulsed;

        Lead(Handoff h, EventOrigin o, Runnable onPulse) {
            this.h = h;
            this.o = o;
            this.ox = o.x();
            this.oy = o.y();
            this.oz = o.z();
            this.onPulse = onPulse;
        }

        private ServerLevel level() {
            return h.level;
        }

        /** What it is made of, as data: the event's own block, else the world at its foot. */
        private void surface(ServerLevel level) {
            BlockState own = Fx.blockNamed(o.material());
            if (own != null) {
                surface = own.getFluidState().is(net.minecraft.tags.FluidTags.WATER) ? Surface.WATER : Surface.GROUND;
                crumbs = own.getFluidState().isEmpty() ? own : null;
                return;
            }
            BlockPos at = BlockPos.containing(ox, oy - 0.5, oz);
            for (int k = 0; k < 3; k++, at = at.below()) {
                if (!level.hasChunkAt(at)) {
                    break;
                }
                BlockState s = level.getBlockState(at);
                if (s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                    surface = Surface.WATER;
                    return;
                }
                if (!s.isAir()) {
                    surface = Surface.GROUND;
                    crumbs = s;
                    return;
                }
            }
            surface = Surface.SKY;           // nothing under it for three blocks: it is in the air
        }

        void start() {
            ServerLevel level = level();
            PillarPalette pal = h.pal;
            String glass = PillarLook.glassOf(pal);
            String white = "minecraft:white_stained_glass";
            if (o.atFeet()) {
                List<ServerPlayer> near = new ArrayList<>();
                for (ServerPlayer p : level.players()) {
                    if (!p.isSpectator() && p.distanceToSqr(ox, oy, oz) <= BuildUp.FEET_REACH * BuildUp.FEET_REACH) {
                        near.add(p);
                    }
                }
                near.sort(java.util.Comparator.comparingDouble(p -> p.distanceToSqr(ox, oy, oz)));
                for (int k = 0; k < Math.min(BuildUp.MAX_PLAYERS, near.size()); k++) {
                    spots.add(new double[] {near.get(k).getX(), near.get(k).getY(), near.get(k).getZ()});
                }
            }
            if (spots.isEmpty()) {
                spots.add(new double[] {ox, oy, oz});
            }
            shape = BuildUp.shape(o, spots.size());
            surface(level);
            if (FxBudget.SHARED.takeDisplays(BuildUp.displays(o, spots.size()))) {
                for (double[] s : spots) {
                    for (int k = 0; k < shape.rings(); k++) {
                        for (int i = 0; i < shape.perRing(); i++) {
                            panes.add(h.keepTaken(Fx.glowBlock(level, k % 2 == 0 ? glass : white, s[0], s[1], s[2],
                                    Fx.FAR * 2, h.tag, pal.halo())));
                        }
                    }
                }
                if (!o.atFeet()) {
                    heart = h.keepTaken(Fx.glowBlock(level, glass, ox, oy, oz, Fx.FAR * 2, h.tag, pal.halo()));
                }
            }
            level.playSound(null, ox, oy, oz, SoundEvents.BEACON_AMBIENT, SoundSource.PLAYERS, 3f, 0.5f);
            switch (surface) {
                case GROUND -> level.playSound(null, ox, oy, oz, SoundEvents.WARDEN_DIG, SoundSource.PLAYERS, 1.5f, 0.8f);
                case WATER -> level.playSound(null, ox, oy, oz, SoundEvents.AMBIENT_UNDERWATER_ENTER, SoundSource.PLAYERS, 2f, 0.6f);
                case SKY -> {
                }
            }
        }

        /** One particle of its surface at (x, y, z). */
        private void mote(ServerLevel level, double x, double y, double z) {
            switch (surface) {
                case SKY -> Fx.particles(level, ParticleTypes.END_ROD, x, y, z, 1, 0.05, 0.05, 0.05, 0.01);
                case WATER -> Fx.particles(level, ParticleTypes.SPLASH, x, y + 0.2, z, 1, 0.2, 0.1, 0.2, 0);
                case GROUND -> Fx.crumbs(level, crumbs, x, y + 0.1, z, 1, 0.15, 0.05, 0.15);
            }
        }

        /**
         * Pose a pane as its piece of a ring's band: its long side along the ring, its short side ({@link
         * BuildUp#thickness}) standing up on a standing envelope, lying flat on a flat one.
         */
        private void band(Entity pane, BuildUp.Pose q, int ease) {
            float thick = (float) BuildUp.thickness(shape);
            float len = (float) q.length();
            Fx.cubeAt(pane, new Vector3f((float) q.x(), (float) q.y(), (float) q.z()), len,
                    shape.tall() ? thick : 0.06f, shape.tall() ? 0.06f : thick,
                    new Quaternionf().rotationY((float) q.yaw()), ease);
        }

        /** {@code t} ticks into the build-up; true when it is over. */
        boolean step(int t) {
            ServerLevel level = level();
            int ease = Fx.easeFor(1);
            int per = shape.rings() * shape.perRing();
            if (t < BuildUp.GATHER) {
                int send = t % 2 == 0 ? h.p(per * spots.size()) : 0;
                int n = 0;
                for (double[] s : spots) {
                    for (int k = 0; k < shape.rings(); k++) {
                        for (int i = 0; i < shape.perRing(); i++, n++) {
                            BuildUp.Pose q = BuildUp.pane(shape, k, i, t + 1);
                            if (n < panes.size()) {
                                band(panes.get(n), q, ease);
                            }
                            if (n < send) {
                                mote(level, s[0] + q.x(), s[1] + q.y(), s[2] + q.z());
                            }
                        }
                    }
                }
                if (t % 8 == 0) {
                    for (double[] s : spots) {
                        level.playSound(null, s[0], s[1], s[2], SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS,
                                2f, BuildUp.humPitch(t));
                    }
                }
                if (t % 4 == 0 && surface == Surface.GROUND) {
                    level.playSound(null, ox, oy, oz, SoundEvents.GRAVEL_BREAK, SoundSource.PLAYERS, 1.5f,
                            (float) (0.5 + 0.3 * t / BuildUp.GATHER));
                }
                if (t % 8 == 4 && surface == Surface.WATER) {
                    level.playSound(null, ox, oy, oz, SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.5f, 0.6f);
                }
            }
            Vector3f mid = new Vector3f(0f, (float) BuildUp.coreY(shape), 0f);
            if (t == BuildUp.GATHER) {
                // the hold: the outline stands complete, and a core of his glass swells in its middle
                level.playSound(null, ox, oy, oz, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 3f, 1.4f);
                Fx.cubeAt(heart, mid, 0.3f, 0.3f, 0.3f, new Quaternionf(), 0);
                Fx.particles(level, ParticleTypes.END_ROD, ox, oy + mid.y, oz, h.p(30), 0.3, 0.3, 0.3, 0.02);
            } else if (t == BuildUp.GATHER + 1) {
                float c = (float) BuildUp.coreSize(shape);
                Fx.cubeAt(heart, mid, c, c, c, new Quaternionf(), BuildUp.PULSE - BuildUp.GATHER - 2);
            }
            if (t == BuildUp.PULSE) {
                // the pulse: a flash, sparks, his colour, the panes fly out, and the event is let out
                pulsed = true;
                h.drop(heart);
                heart = null;
                int n = 0;
                for (double[] s : spots) {
                    for (int k = 0; k < shape.rings(); k++) {
                        for (int i = 0; i < shape.perRing(); i++, n++) {
                            if (n < panes.size()) {
                                band(panes.get(n), BuildUp.out(shape, k, i), 8);
                            }
                        }
                    }
                }
                Fx.flash(level, ox, oy + mid.y, oz, 1, 0);
                Fx.particles(level, ParticleTypes.END_ROD, ox, oy + mid.y, oz, h.p(40), 0.2, 0.2, 0.2, 0.5);
                level.playSound(null, ox, oy, oz, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 3f, 0.7f);
                level.playSound(null, ox, oy, oz, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 3f, 1.2f);
                if (surface == Surface.WATER) {
                    level.playSound(null, ox, oy, oz, SoundEvents.TRIDENT_RIPTIDE_3, SoundSource.PLAYERS, 3f, 0.7f);
                }
                onPulse.run();
            }
            if (t == BuildUp.PULSE + 1) {
                // the rest of the burst, a tick later: inside the handoff's particle allowance
                double sx = shape.width() / 2, sz = shape.depth() / 2;
                for (double[] s : spots) {
                    Fx.dust(level, h.pal.halo(), 2.0f, s[0], s[1] + 0.5, s[2], h.p(24 / spots.size()),
                            Math.abs(shape.ax()) * sx + Math.abs(shape.lx()) * sz, 0.3,
                            Math.abs(shape.az()) * sx + Math.abs(shape.lz()) * sz);
                }
                if (surface == Surface.WATER) {
                    Fx.particles(level, ParticleTypes.SPLASH, ox, oy + 1, oz, h.p(24), sx * 0.7, 1, sz * 0.7, 0);
                }
            }
            if (t == BuildUp.FADE) {
                for (Entity e : panes) {
                    Fx.vanish(e, 8);
                }
            }
            return t >= BuildUp.END;
        }
    }

    // ---- build -------------------------------------------------------------------------------------------------

    /**
     * Build: the column sinks, a ring of tiles spreads over the ground to the build's edge, and becomes a blueprint
     * grid in his colour, which holds while the builder raises the blocks in a wave ({@code Builder}'s paced job) and
     * fades when it is up ({@link #built}), or after {@link PillarLook#BLUEPRINT_MAX} whatever happens.
     */
    static final class Blueprint extends Handoff {
        static final int TILES = 16;
        final double cx, cy, cz, hx, hz;
        final List<Entity> tiles = new ArrayList<>();
        final List<Entity> lines = new ArrayList<>();
        int fadeAt = -1;

        Blueprint(ServerLevel level, String tag, PillarPalette pal, double[] foot, double cx, double cy, double cz,
                  double hx, double hz) {
            super(level, tag, pal, foot);
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.hx = Math.max(0.5, hx);
            this.hz = Math.max(0.5, hz);
        }

        /** The build is up: the grid fades. */
        void built() {
            if (fadeAt < 0) {
                fadeAt = Math.max(age, PillarLook.BUILD_GRID);
            }
        }

        @Override
        boolean step(int age) {
            if (age < PillarLook.COMMIT_TICKS) {
                commit(age);
                return false;
            }
            if (age == PillarLook.COMMIT_TICKS) {
                drop(core);
                glow(0f, 0.9f, 0.05f, PillarLook.BUILD_SINK - PillarLook.COMMIT_TICKS);
                level.playSound(null, fx, fy, fz, SoundEvents.GRASS_PLACE, SoundSource.PLAYERS, 2f, 0.6f);
                for (int i = 0; i < TILES; i++) {
                    Entity t = glass(fx, fy + 0.02, fz);
                    Fx.cube(t, 0.6f, 0.04f, 0.6f, new Quaternionf(), 0);
                    tiles.add(t);
                }
            }
            if (age == PillarLook.BUILD_SINK) {
                drop(column);
                level.playSound(null, fx, fy, fz, SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 2f, 1.3f);
            }
            if (age >= PillarLook.BUILD_SINK && age < PillarLook.BUILD_GRID) {
                double t = ease((age - PillarLook.BUILD_SINK) / (double) (PillarLook.BUILD_GRID - PillarLook.BUILD_SINK));
                double rx = hx + 0.5, rz = hz + 0.5;
                for (int i = 0; i < tiles.size(); i++) {
                    double a = Math.PI * 2 * i / tiles.size();
                    double x = fx + (cx + Math.cos(a) * rx - fx) * t, z = fz + (cz + Math.sin(a) * rz - fz) * t;
                    if (tiles.get(i) != null) {
                        tiles.get(i).snapTo(x, cy + 0.02, z, 0f, 0f);
                    }
                }
                Fx.dust(level, pal.halo(), 1.5f, cx, cy + 0.2, cz, p(8), rx * t, 0, rz * t);
            }
            if (age == PillarLook.BUILD_GRID) {
                for (Entity e : tiles) {
                    drop(e);
                }
                tiles.clear();
                grid();
            }
            if (age > PillarLook.BUILD_GRID && fadeAt < 0 && age % 8 == 0) {
                Fx.dust(level, pal.halo(), 1.0f, cx, cy + 0.1, cz, p(10), hx, 0, hz);
                Fx.particles(level, ParticleTypes.END_ROD, cx, cy + 1, cz, p(3), hx * 0.6, 1, hz * 0.6, 0.01);
            }
            if (fadeAt < 0 && age >= PillarLook.BLUEPRINT_MAX) {
                built();
            }
            if (fadeAt >= 0 && age == fadeAt) {
                for (Entity e : lines) {
                    Fx.vanish(e, PillarLook.BLUEPRINT_FADE);
                }
                Reveals.signature(level, cx, cy + 1, cz);
                Fx.particles(level, ParticleTypes.TOTEM_OF_UNDYING, cx, cy + 1, cz, p(30), hx * 0.5, 1, hz * 0.5, 0.2);
            }
            return fadeAt >= 0 && age >= fadeAt + PillarLook.BLUEPRINT_FADE;
        }

        /**
         * The grid, flat on the ground over the footprint: a glowing tile per cell for a small footprint (the
         * prototype's, readable from a low angle), else its edges and as many inner lines as fit the cap.
         */
        private void grid() {
            double x0 = cx - hx, x1 = cx + hx, z0 = cz - hz, z1 = cz + hz;
            int nx = (int) Math.round(2 * hx), nz = (int) Math.round(2 * hz);
            if (nx * nz > 0 && nx * nz <= PillarLook.GRID_TILES) {
                for (int i = 0; i < nx; i++) {
                    for (int j = 0; j < nz; j++) {
                        Entity t = keep(Fx.glowBlock(level, PillarLook.glassOf(pal), x0 + i + 0.5, cy + 0.03, z0 + j + 0.5,
                                Fx.FAR, tag, pal.halo()));
                        Fx.cube(t, 0.92f, 0.04f, 0.92f, new Quaternionf(), 0);
                        lines.add(t);
                    }
                }
                return;
            }
            int step = 1;
            while ((nx / step + 1) + (nz / step + 1) > PillarLook.GRID_LINES) {
                step++;
            }
            int arc = 0xF2000000 | (pal.halo() & 0xFFFFFF);
            for (int i = 0; i <= nx; i += step) {
                line(new Vector3f((float) (x0 + i - cx), 0.03f, (float) (z0 - cz)),
                        new Vector3f((float) (x0 + i - cx), 0.03f, (float) (z1 - cz)), arc);
            }
            for (int j = 0; j <= nz; j += step) {
                line(new Vector3f((float) (x0 - cx), 0.03f, (float) (z0 + j - cz)),
                        new Vector3f((float) (x1 - cx), 0.03f, (float) (z0 + j - cz)), arc);
            }
        }

        private void line(Vector3f a, Vector3f b, int argb) {
            if (lines.size() >= PillarLook.GRID_LINES) {
                return;
            }
            Entity e = keep(Fx.band(level, cx, cy, cz, Fx.FAR, tag, argb));
            Fx.ribbon(e, a.add(0, 0.02f, 0), b.add(0, 0.02f, 0), 0.14f, (float) (Math.PI / 2));
            lines.add(e);
        }
    }

    // ---- fizzle ------------------------------------------------------------------------------------------------

    /** Fizzle: no flash (nothing was made). It wavers twice, its rings drift up, it sinks softly, one mote rises. */
    static final class Fizzle extends Handoff {
        final List<Entity> rings = new ArrayList<>();
        /** An Apprentice's "no match": a brief snap where the pillar would have stood, then the fizzle. */
        final boolean snapFirst;

        Fizzle(ServerLevel level, String tag, PillarPalette pal, double[] foot) {
            this(level, tag, pal, foot, false);
        }

        Fizzle(ServerLevel level, String tag, PillarPalette pal, double[] foot, boolean snapFirst) {
            super(level, tag, pal, foot);
            this.snapFirst = snapFirst;
        }

        @Override
        boolean step(int age) {
            if (snapFirst) {
                if (age == 0) {
                    // the Apprentice's snap, briefly: a sliver high in the sky that snaps down
                    column = beam(PillarLook.glowArgb(pal));
                    core = beam(PillarLook.coreArgb(pal));
                    glow(PillarLook.BEAM_H, PillarLook.GLOW_W, 0f, 0);
                    Fx.beamAt(core, PillarLook.BEAM_H, PillarLook.CORE_W, 0f, 0f, 0);
                    level.playSound(null, fx, fy, fz, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.PLAYERS, 2f, 1.6f);
                    return false;
                }
                if (age == 1) {
                    glow(0f, PillarLook.GLOW_W, PillarLook.COLUMN_H, PillarLook.SNAP_TICKS);
                    Fx.beamAt(core, 0f, PillarLook.CORE_W, PillarLook.COLUMN_H, 0f, PillarLook.SNAP_TICKS);
                    Fx.particles(level, ParticleTypes.END_ROD, fx, fy + 4, fz, p(20), 0.05, 4, 0.05, 0.02);
                    return false;
                }
                if (age < PillarLook.NO_MATCH_LEAD) {
                    return false;
                }
                if (age == PillarLook.NO_MATCH_LEAD) {
                    Fx.beamAt(core, 0f, 0f, PillarLook.COLUMN_H * 0.8f, 0f, 4);     // its bright heart goes out first
                }
                age -= PillarLook.NO_MATCH_LEAD;
            }
            if (age == 0) {
                if (column == null) {
                    column = beam(PillarLook.glowArgb(pal));
                    glow(0f, PillarLook.GLOW_W, PillarLook.COLUMN_H, 0);
                }
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8;
                    Entity t = glass(fx, fy, fz);
                    Fx.cubeAt(t, new Vector3f((float) (Math.cos(a) * 0.85), 2f, (float) (Math.sin(a) * 0.85)), 0.24f, 0.06f,
                            0.24f, new Quaternionf(), 0);
                    rings.add(t);
                }
                level.playSound(null, fx, fy, fz, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 2f, 0.7f);
            } else if (age == 1) {
                glow(0f, 0.6f, PillarLook.COLUMN_H * 0.8f, 4);
                for (int i = 0; i < rings.size(); i++) {
                    double a = Math.PI * 2 * i / 8;
                    Fx.cubeAt(rings.get(i), new Vector3f((float) (Math.cos(a) * 1.1), 6f, (float) (Math.sin(a) * 1.1)),
                            0.01f, 0.01f, 0.01f, new Quaternionf(), 20);       // drifting up and away
                }
            } else if (age == 5) {
                glow(0f, 0.25f, PillarLook.COLUMN_H * 0.6f, 4);
                level.playSound(null, fx, fy, fz, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 2f, 0.6f);
            } else if (age == 9) {
                glow(0f, 0.25f, 0f, 24);
                level.playSound(null, fx, fy, fz, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 1f, 1.4f);
                Fx.dust(level, pal.halo(), 1.0f, fx, fy + 3, fz, p(30), 0.2, 2.5, 0.2);
            } else if (age == 33) {
                for (Entity e : new ArrayList<>(parts)) {
                    drop(e);
                }
                Fx.particles(level, ParticleTypes.END_ROD, fx, fy + 0.5, fz, 1, 0, 0, 0, 0.03);
                Fx.particles(level, ParticleTypes.POOF, fx, fy + 0.3, fz, p(8), 0.3, 0.05, 0.3, 0.01);
                level.playSound(null, fx, fy, fz, SoundEvents.AMETHYST_BLOCK_STEP, SoundSource.PLAYERS, 1.5f, 1.6f);
            }
            return age >= PillarLook.FIZZLE_TICKS;
        }
    }

    // ---- boss entrance (#3063) ----------------------------------------------------------------------------------

    /**
     * <b>A big creature's entrance</b>: after the commit the ground rumbles (pebbles of the ground hop,
     * dust and deep digging), a ring of dark tiles outlined in the wisher's colour slides out round the spot with a dark
     * column of dust inside, and the creature, held hidden until now ({@link SummonWatch}), rises out of the ground (a
     * flier comes down from above it, a swimmer up out of the water) and lands: the shared {@link ShockRing} in his
     * colour, its name as a title, its AI and sound back, the tiles sinking away. {@link BossPlan} decides who is big, the
     * sizes and the clock, all from the creature's own data. Several big creatures of one wish rise together, the ring
     * covering their spread; a creature with an entrance of its own ({@link Fx#ownEntrance}) is not hidden and does not
     * rise: it gets the rumble, the dark ring and the shockwave round its own animation. Every ending shows every
     * creature where it stands, with its AI, and leaves nothing.
     */
    static final class Entrance extends Handoff {
        final List<Entity> mobs = new ArrayList<>();
        /** Creatures that play their own entrance: never hidden, never moved. */
        final java.util.Set<java.util.UUID> own = new java.util.HashSet<>();
        /** Where each stands when it has risen: {x, y, z, was invulnerable (1/0)}. */
        final java.util.Map<java.util.UUID, double[]> base = new java.util.HashMap<>();
        final List<Entity> pebbles = new ArrayList<>();
        final List<Entity> tiles = new ArrayList<>();
        double cx, cy, cz, r, depth;
        double gy;
        BossPlan.Mode mode = BossPlan.Mode.GROUND;
        BlockState ground;
        ShockRing ring;
        boolean measured, risen, landed;

        /** Is this creature big enough for an entrance ({@link BossPlan#big}, from its own box and kind)? */
        static boolean big(Entity e) {
            double[] s = Fx.size(e);
            return BossPlan.big(Fx.gameBoss(e), s[0], s[1]);
        }

        Entrance(ServerLevel level, String tag, PillarPalette pal, double[] foot, List<Entity> arrived) {
            super(level, tag, pal, foot);
            if (arrived != null) {
                for (Entity m : arrived) {
                    attach(m);
                }
            }
        }

        /** A creature of this wish arrived: it rises with the others, or is shown at once when they have landed. */
        boolean attach(Entity m) {
            return m != null && attach(m, !Fx.has(m, SummonWatch.HIDDEN_TAG));
        }

        /** As {@link #attach(Entity)}; {@code isOwn}: it plays its own entrance, so it is never hidden or moved. */
        boolean attach(Entity m, boolean isOwn) {
            if (landed || m == null || mobs.contains(m)) {
                return false;
            }
            mobs.add(m);
            if (isOwn) {
                own.add(m.getUUID());
                ArrivalCues.holding(m);
            }
            if (measured) {
                remember(m);
            }
            return true;
        }

        private void remember(Entity m) {
            base.put(m.getUUID(), new double[] {m.getX(), m.getY(), m.getZ(), m.isPermanentlyInvulnerable() ? 1 : 0});
        }

        /** Where, how big and how it comes, from the creatures themselves. */
        private void measure() {
            measured = true;
            double sx = 0, sy = 0, sz = 0, w = 0, h = 0;
            Entity lead = null;
            for (Entity m : mobs) {
                remember(m);
                sx += m.getX();
                sy += m.getY();
                sz += m.getZ();
                double[] s = Fx.size(m);
                if (lead == null || big(m) && !big(lead)) {
                    lead = m;
                }
                w = Math.max(w, s[0]);
                h = Math.max(h, s[1]);
            }
            int n = Math.max(1, mobs.size());
            cx = mobs.isEmpty() ? fx : sx / n;
            cy = mobs.isEmpty() ? fy : sy / n;
            cz = mobs.isEmpty() ? fz : sz / n;
            double spread = 0;
            for (Entity m : mobs) {
                spread = Math.max(spread, Math.hypot(m.getX() - cx, m.getZ() - cz));
            }
            boolean inWater = lead != null && lead.isInWater();
            mode = BossPlan.mode(lead != null && Fx.flies(lead), lead != null && Fx.swims(lead), inWater);
            r = BossPlan.radius(w, h, spread);
            depth = BossPlan.depth(h, mode);
            // what it comes out of: the first thing under it (for a flier, the ground under it)
            gy = cy;
            BlockPos at = BlockPos.containing(cx, cy - 0.5, cz);
            for (int k = 0; k < 24 && level.hasChunkAt(at); k++, at = at.below()) {
                BlockState st = level.getBlockState(at);
                if (st.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                    gy = at.getY() + 1;
                    if (mode == BossPlan.Mode.GROUND) {
                        mode = BossPlan.Mode.WATER;
                    }
                    break;
                }
                if (!st.isAir()) {
                    ground = st;
                    gy = at.getY() + 1;
                    break;
                }
            }
            Reveals.LOGGER.info("[reveal] boss entrance for wish {}: {} creature(s), ring {} blocks, {} {} blocks",
                    wishId == null ? "-" : wishId.toString().substring(0, 8), mobs.size(), Math.round(r),
                    mode.name().toLowerCase(java.util.Locale.ROOT), Math.round(depth));
        }

        @Override
        boolean step(int age) {
            if (age < PillarLook.COMMIT_TICKS) {
                commit(age);
                return false;
            }
            int e = age - PillarLook.COMMIT_TICKS;
            if (e == 0) {
                drop(column);
                drop(core);
                column = core = null;
                measure();
                rumbleStart();
            }
            if (e < BossPlan.RING) {
                rumble(e);
            }
            if (e >= BossPlan.RING && e < BossPlan.LAND) {
                darkRing(e);
            }
            if (e >= BossPlan.RISE && e <= BossPlan.LAND) {
                rise(e);
            }
            if (e == BossPlan.LAND) {
                land();
            }
            if (ring != null) {
                ring.step(e - BossPlan.LAND);
            }
            return e >= BossPlan.END;
        }

        private void rumbleStart() {
            if (ground != null && mode == BossPlan.Mode.GROUND) {
                for (int i = 0; i < BossPlan.PEBBLES; i++) {
                    double a = Math.PI * 2 * i / BossPlan.PEBBLES + 0.3 * (i % 3);
                    double out = r * (0.3 + 0.5 * ((i * 5) % 7) / 6.0);
                    Entity pb = keep(Fx.block(level, ground, cx + Math.cos(a) * out, gy, cz + Math.sin(a) * out, Fx.FAR, tag));
                    Fx.cubeAt(pb, new Vector3f(0f, 0.15f, 0f), 0.3f, 0.3f, 0.3f, new Quaternionf().rotationY((float) a), 0);
                    if (pb != null) {
                        pebbles.add(pb);
                    }
                }
            }
            switch (mode) {
                case GROUND -> level.playSound(null, cx, gy, cz, SoundEvents.WARDEN_DIG, SoundSource.HOSTILE, 3f, 0.6f);
                case AIR -> level.playSound(null, cx, gy, cz, SoundEvents.ENDER_DRAGON_FLAP, SoundSource.HOSTILE, 3f, 0.5f);
                case WATER -> level.playSound(null, cx, gy, cz, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.HOSTILE,
                        3f, 0.5f);
            }
        }

        private void rumble(int e) {
            for (int i = 0; i < pebbles.size(); i++) {
                int k = (e + i) % 4;
                if (k == 0 || k == 2) {
                    Fx.cubeAt(pebbles.get(i), new Vector3f(0f, k == 0 ? 0.45f : 0.15f, 0f), 0.3f, 0.3f, 0.3f,
                            new Quaternionf().rotationXYZ(0.3f * e, i, 0.2f * e), 2);
                }
            }
            if (e % 2 == 0) {
                double s = r * 0.6;
                switch (mode) {
                    case GROUND -> {
                        Fx.dustPillar(level, ground, cx, gy + 0.1, cz, p(3), s, 0.1, s);
                        Fx.crumbs(level, ground, cx, gy + 0.2, cz, p(6), s, 0.1, s);
                        Fx.particles(level, ParticleTypes.POOF, cx, gy + 0.2, cz, p(2), s, 0.05, s, 0.01);
                    }
                    case AIR -> {
                        Fx.particles(level, ParticleTypes.POOF, cx, gy + 0.2, cz, p(6), s, 0.05, s, 0.15);
                        Fx.particles(level, ParticleTypes.LARGE_SMOKE, cx, cy + depth, cz, p(5), 1.5, 1.0, 1.5, 0.01);
                    }
                    case WATER -> {
                        Fx.particles(level, ParticleTypes.BUBBLE, cx, gy - 0.4, cz, p(6), s, 0.2, s, 0.05);
                        Fx.particles(level, ParticleTypes.SPLASH, cx, gy + 0.1, cz, p(5), s, 0.1, s, 0);
                    }
                }
            }
            if (e == 14) {
                level.playSound(null, cx, gy, cz, mode == BossPlan.Mode.GROUND ? SoundEvents.WARDEN_DIG
                        : SoundEvents.ENDER_DRAGON_FLAP, SoundSource.HOSTILE, 3f, 0.5f);
            }
            if ((e == 6 || e == 22) && mode == BossPlan.Mode.GROUND) {
                level.playSound(null, cx, gy, cz, SoundEvents.DEEPSLATE_BREAK, SoundSource.HOSTILE, 2.5f, 0.5f);
            }
            if (e == 20 && mode == BossPlan.Mode.AIR) {
                level.playSound(null, cx, gy, cz, SoundEvents.ENDER_DRAGON_FLAP, SoundSource.HOSTILE, 3f, 0.45f);
            }
        }

        private void darkRing(int e) {
            int n = BossPlan.tiles(r);
            float size = BossPlan.tileSize(r);
            if (e == BossPlan.RING) {
                for (Entity pb : pebbles) {
                    drop(pb);
                }
                pebbles.clear();
                for (int i = 0; i < n; i++) {
                    Entity t = keep(Fx.glowBlock(level, "minecraft:deepslate_tiles", cx, gy + 0.02, cz, Fx.FAR * 2, tag,
                            pal.halo()));
                    if (t != null) {
                        tiles.add(t);
                    }
                }
                level.playSound(null, cx, gy, cz, SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 3f, 0.5f);
            }
            if (e == BossPlan.RING + 10) {
                level.playSound(null, cx, gy, cz, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.HOSTILE, 3f, 0.6f);
            }
            if (e < BossPlan.RISE && (e - BossPlan.RING) % 2 == 0) {
                double out = BossPlan.tileOut(r, e + 2);
                for (int i = 0; i < tiles.size(); i++) {
                    double a = Math.PI * 2 * i / n;
                    Fx.cubeAt(tiles.get(i), new Vector3f((float) (Math.cos(a) * out), 0.06f, (float) (Math.sin(a) * out)),
                            size * 0.9f, 0.12f, size * 0.55f, new Quaternionf().rotationY((float) (-a + Math.PI / 2)),
                            Fx.easeFor(2));
                }
            }
            if (e % 2 == 0) {
                double h = Math.max(2, depth);
                Fx.dust(level, 0x231A2E, 2.5f, cx, gy + h / 2, cz, p(7), 0.6, h / 2, 0.6);
                Fx.dust(level, pal.halo(), 1.2f, cx, gy + h / 2, cz, p(3), 0.8, h / 2, 0.8);
            }
        }

        private void rise(int e) {
            if (e == BossPlan.RISE) {
                risen = true;
                Fx.particles(level, ParticleTypes.LARGE_SMOKE, cx, gy + 0.5, cz, p(15), r * 0.3, 0.5, r * 0.3, 0.02);
                Fx.crumbs(level, ground, cx, gy + 0.3, cz, p(20), r * 0.3, 0.3, r * 0.3);
                Fx.dust(level, pal.halo(), 1.5f, cx, gy + 0.5, cz, p(8), r * 0.3, 0.3, r * 0.3);
                level.playSound(null, cx, gy, cz, SoundEvents.WARDEN_EMERGE, SoundSource.HOSTILE, 3f, 0.8f);
            }
            double off = BossPlan.offset(depth, mode, e);
            for (Entity m : mobs) {
                double[] b = base.get(m.getUUID());
                if (b == null || own.contains(m.getUUID()) || m.isRemoved()) {
                    continue;
                }
                if (e == BossPlan.RISE) {
                    m.setPermanentlyInvulnerable(true);            // under the ground while it rises: never hurt by the wall
                    SummonWatch.unveil(m);
                }
                m.setPos(b[0], b[1] + off, b[2]);
                if (e % 2 == 0) {
                    double[] s = Fx.size(m);
                    Fx.particles(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, b[0], Math.max(gy, m.getY()) + 0.3, b[2], p(5),
                            s[0] * 0.5, 0.2, s[0] * 0.5, 0.01);
                    Fx.crumbs(level, ground, b[0], gy + 0.2, b[2], p(8), s[0] * 0.5, 0.3, s[0] * 0.5);
                }
            }
        }

        private void land() {
            landed = true;
            Entity named = null;
            for (Entity m : mobs) {
                restore(m);
                if (named == null || big(m) && !big(named)) {
                    named = m;
                }
            }
            for (Entity t : tiles) {
                Fx.vanish(t, BossPlan.SINK);
            }
            ring = new ShockRing(level, tag, cx, gy, cz, r, pal);
            ring.owner = owner;
            if (named != null) {
                Titles.send(level, cx, gy, cz, CreatureTitle.of(TrustCue.nameOf(named)), -1, owner);
            }
        }

        /** A creature back where it stands, with its AI, sound and protection as they were; its arrival is over. */
        private void restore(Entity m) {
            double[] b = base.get(m.getUUID());
            if (b != null && !own.contains(m.getUUID()) && !m.isRemoved()) {
                m.setPos(b[0], b[1], b[2]);
                m.setPermanentlyInvulnerable(b[3] > 0);
            }
            SummonWatch.show(m);
            ArrivalCues.arrived(m, owner);
        }

        @Override
        boolean hiddenFrom(List<ServerPlayer> eyes) {
            return measured ? FxVeil.hiddenAt(eyes, level, cx, cz) : super.hiddenFrom(eyes);
        }

        @Override
        void end() {
            if (!landed) {
                landed = true;
                for (Entity m : mobs) {
                    restore(m);       // whatever ended it, no creature is left hidden, held or under the ground
                }
            }
            if (ring != null) {
                ring.end();
            }
            SummonWatch.disarm(wishId);
            super.end();
        }
    }

    // ---- a creature comes to you (#3060) ------------------------------------------------------------------------

    /**
     * The handoff of a wish that befriended a creature already in the world: the commit, the beam sinks
     * away, and the creature comes to him with hearts ({@link TrustCue}); it replaces the summoning circle such a wish got
     * before. It ends when every creature has come.
     */
    static final class Trust extends Handoff {
        final TrustCue cue;

        Trust(ServerLevel level, String tag, PillarPalette pal, double[] foot, TrustCue cue) {
            super(level, tag, pal, foot);
            this.cue = cue;
        }

        @Override
        boolean step(int age) {
            if (age < PillarLook.COMMIT_TICKS) {
                commit(age);
                return false;
            }
            int e = age - PillarLook.COMMIT_TICKS;
            if (e == 0) {
                drop(core);
                core = null;
                glow(0f, 0.3f, 0f, 6);
                Fx.dust(level, pal.halo(), 1.2f, fx, fy + 0.5, fz, p(12), 0.6, 0.3, 0.6);
                level.playSound(null, fx, fy, fz, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 2f, 1.2f);
            }
            if (e == 6) {
                drop(column);
                column = null;
            }
            boolean done = cue.step(e);
            cue.age = e;
            return done && e >= 6;
        }

        @Override
        void end() {
            cue.end();
            super.end();
        }
    }

    static double ease(double t) {
        double u = Math.max(0, Math.min(1, t));
        return u * u * (3 - 2 * u);
    }
}
