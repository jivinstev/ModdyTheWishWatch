package com.moddingfromamod.event.motion;

import java.util.ArrayList;
import java.util.List;

import com.moddingfromamod.event.EventMotion;
import com.moddingfromamod.event.EventWriter;
import com.moddingfromamod.event.shape.FallShape;
import com.mojang.math.Transformation;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>A falling body drawn as display entities instead of blocks</b> (E7b).
 *
 * <p>The first falling body (a block ball, now gone) rewrote a hollow ball of real blocks every tick, and the client
 * re-meshed every chunk section the ball passed through: a film showed it as a stack of old balls
 * left behind, then as a choppy small one. A {@code block_display} is ONE entity: the client eases it
 * between server positions over {@code teleport_duration} and eases its tumble over
 * {@code interpolation_duration}, and its size costs nothing, so it can be big again.
 *
 * <p>It follows the same {@link FallShape} slant, keeps the same smoke-and-flame trail, and on
 * arrival discards its displays and calls {@code onArrive} (the crater or splash, still in real
 * blocks so undo gives the ground back). The displays are spawned through {@link EventWriter#spawn},
 * so they carry the event's tag and an undo mid-fall takes them away too.
 */
public final class DisplayBodyMotion implements EventMotion {

    /** One cube of the body: its block, its centre relative to the body's centre, and its edge. */
    public record Part(BlockState state, float x, float y, float z, float size) {
    }

    /** Ticks the client takes to glide to each new position: 3 is how it eases a vanilla mob. */
    public static final int GLIDE_TICKS = 3;

    private final List<Part> parts;
    private final float radius;
    private final FallShape.Point start;
    private final FallShape.Point target;
    private final int ticks;
    private final float spinPerTick;
    private final Vector3f spinAxis;
    private final List<Entity> displays = new ArrayList<>();
    private Runnable onArrive;
    /** Its shadow on the ground at the target, growing as it comes. */
    private Entity shadow;
    /** How wide the crater it leaves is, for the shadow's last size and the glowing rim. */
    private double crater = 3;

    public DisplayBodyMotion(List<Part> parts, float radius, float spinPerTick,
                             FallShape.Point viewer, FallShape.Point target) {
        this.parts = List.copyOf(parts);
        this.radius = Math.max(0.5f, radius);
        this.spinPerTick = spinPerTick;
        this.target = target;
        this.start = FallShape.start(viewer, target);
        this.ticks = FallShape.ticks(start, target);
        // Tumble about an axis across the direction of travel, so it rolls forward as it comes in.
        Vector3f travel = new Vector3f((float) (target.x() - start.x()), 0f, (float) (target.z() - start.z()));
        Vector3f axis = travel.lengthSquared() < 1e-6f ? new Vector3f(1, 0, 0)
                : new Vector3f(travel.z, 0.35f, -travel.x);
        this.spinAxis = axis.normalize();
    }

    public DisplayBodyMotion onArrive(Runnable r) {
        this.onArrive = r;
        return this;
    }

    /** The radius of the crater it leaves: its shadow grows to it, and its rim glows there after the strike. */
    public DisplayBodyMotion crater(double radius) {
        this.crater = Math.max(1, radius);
        return this;
    }

    /** A dark disc flat on the ground at the target, small at first; it grows to the crater as the body comes. */
    private void shadow(EventWriter w) {
        Entity d = net.minecraft.world.entity.EntityTypes.BLOCK_DISPLAY.create(w.level(), EntitySpawnReason.COMMAND);
        if (d == null) {
            return;
        }
        d.snapTo(target.x(), target.y() + 0.03, target.z(), 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        tag.put("block_state", NbtUtils.writeBlockState(net.minecraft.world.level.block.Blocks.STAINED_GLASS.black()
                .defaultBlockState()));
        tag.putFloat("view_range", 4f);
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        var pose = (com.moddingfromamod.mixin.DisplayPoseInvoker) d;
        pose.moddingfromamod$setTransformation(flat(0.6f));
        w.spawn(d);
        shadow = d;
    }

    /** A flat square {@code size} across, centred on the display. */
    static Transformation flat(float size) {
        return new Transformation(new Vector3f(-size / 2f, 0f, -size / 2f), new Quaternionf(),
                new Vector3f(size, 0.02f, size), new Quaternionf());
    }

    public FallShape.Point start() {
        return start;
    }

    public int ticks() {
        return ticks;
    }

    /** The live displays (for tests): empty before the first tick and after arrival. */
    public List<Entity> displays() {
        return List.copyOf(displays);
    }

    /**
     * The pose of one cube at this tumble angle. A display draws its block as the unit cube scaled
     * by S, rotated by L, then moved by T: v' = T + L·(S·v). We want each vertex at
     * R·(offset + size·(v − ½)), so L = R, S = size and T = R·(offset − ½·size).
     */
    static Transformation pose(Part p, Quaternionf spin) {
        Vector3f corner = new Vector3f(p.x() - p.size() / 2f, p.y() - p.size() / 2f, p.z() - p.size() / 2f);
        Vector3f t = new Quaternionf(spin).transform(corner);
        return new Transformation(t, new Quaternionf(spin), new Vector3f(p.size(), p.size(), p.size()),
                new Quaternionf());
    }

    private void spawn(EventWriter w) {
        for (Part p : parts) {
            Entity d = EntityTypes.BLOCK_DISPLAY.create(w.level(), EntitySpawnReason.COMMAND);
            if (d == null) {
                continue;
            }
            d.snapTo(start.x(), start.y(), start.z(), 0f, 0f);
            CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
            tag.put("block_state", NbtUtils.writeBlockState(p.state()));
            tag.putInt("teleport_duration", GLIDE_TICKS);
            // Seen from as far as the sky it falls out of; the default range culls it mid-fall.
            tag.putFloat("view_range", 8f);
            CompoundTag light = new CompoundTag();
            light.putInt("block", 15);
            light.putInt("sky", 15);
            tag.put("brightness", light);
            com.moddingfromamod.compat.EntityNbt.load(d, tag);
            w.spawn(d);
            displays.add(d);
        }
    }

    private void trail(EventWriter w, FallShape.Point c, int age) {
        double bx = start.x() - target.x(), by = start.y() - target.y(), bz = start.z() - target.z();
        double len = Math.max(1e-3, Math.sqrt(bx * bx + by * by + bz * bz));
        double back = radius + 1.5;
        double x = c.x() + bx / len * back, y = c.y() + by / len * back, z = c.z() + bz / len * back;
        w.level().sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, x, y, z, 3, radius * 0.4, radius * 0.4, radius * 0.4, 0.01);
        w.level().sendParticles(ParticleTypes.FLAME, c.x(), c.y(), c.z(), 12, radius * 0.7, radius * 0.7, radius * 0.7, 0.02);
        // the trail of fire (#3058, the prototype's): thick smoke streaming behind it, and burning drips
        w.level().sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, 6, radius * 0.6, radius * 0.6, radius * 0.6, 0.02);
        w.level().sendParticles(ParticleTypes.LAVA, c.x(), c.y(), c.z(), 2, radius * 0.5, radius * 0.5, radius * 0.5, 0);
        if (age % 10 == 0) {
            w.level().playSound(null, c.x(), c.y(), c.z(), SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 3.0f, 0.5f);
        }
    }

    @Override
    public boolean step(EventWriter w, int age) {
        boolean arrived = age >= ticks;
        if (age == 0) {
            spawn(w);
            shadow(w);
        }
        if (age == 1 && shadow != null) {
            // it grows to the crater's size over the whole fall, eased by the client in one go
            var pose = (com.moddingfromamod.mixin.DisplayPoseInvoker) shadow;
            pose.moddingfromamod$setTransformation(flat((float) (2 * crater)));
            pose.moddingfromamod$setTransformationInterpolationDuration(Math.max(1, ticks - 1));
            pose.moddingfromamod$setTransformationInterpolationDelay(0);
        }
        if (!arrived) {
            FallShape.Point c = FallShape.at(start, target, age / (double) ticks);
            trail(w, c, age);
            Quaternionf spin = new Quaternionf().rotationAxis(spinPerTick * age, spinAxis);
            for (int i = 0; i < displays.size(); i++) {
                Entity d = displays.get(i);
                d.snapTo(c.x(), c.y(), c.z(), 0f, 0f);
                var pose = (com.moddingfromamod.mixin.DisplayPoseInvoker) d;
                pose.moddingfromamod$setTransformation(pose(parts.get(i), spin));
                // eased past the next tick's pose, so the tumble never halts between two (FxGlide)
                pose.moddingfromamod$setTransformationInterpolationDuration(
                        com.moddingfromamod.wish.reveal.FxGlide.easeFor(1));
                pose.moddingfromamod$setTransformationInterpolationDelay(0);
            }
            return false;
        }
        for (Entity d : displays) {
            d.discard();
        }
        displays.clear();
        if (shadow != null) {
            shadow.discard();
            shadow = null;
        }
        // the strike (#3058): the blast, lava thrown up, a ring of smoke rolling out, thunder; no block is broken
        // beyond the crater the event makes (and gives back on undo)
        double tx = target.x(), ty = target.y(), tz = target.z();
        w.level().sendParticles(ParticleTypes.EXPLOSION_EMITTER, tx, ty + 1, tz, 3, crater * 0.5, 0.5, crater * 0.5, 0);
        w.level().sendParticles(ParticleTypes.LAVA, tx, ty + 1, tz, 60, crater * 0.6, 0.6, crater * 0.6, 0);
        w.level().sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, tx, ty + 1, tz, 60, crater, 0.6, crater, 0.05);
        for (int i = 0; i < 16; i++) {
            double a = Math.PI * 2 * i / 16;
            w.level().sendParticles(ParticleTypes.CLOUD, tx + Math.cos(a) * crater, ty + 0.3, tz + Math.sin(a) * crater, 0,
                    Math.cos(a), 0.05, Math.sin(a), 0.6);     // count 0: one puff flung outward, the shock ring
        }
        w.level().playSound(null, tx, ty, tz, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4.0f, 0.7f);
        w.level().playSound(null, tx, ty, tz, SoundEvents.TRIDENT_THUNDER.value(), SoundSource.BLOCKS, 3.0f, 0.8f);
        // and it leaves a glowing crater: a ring of hot rock at the rim, burning a while, then cooling away
        com.moddingfromamod.wish.reveal.Reveals.glowingCrater(w.level(), tx, ty, tz, crater);
        // and the shared shockwave ring (#3065) runs out past the rim, in the colour of whoever it is for
        java.util.UUID owner = w.ownerId();
        com.moddingfromamod.wish.reveal.ShockRing.at(w.level(), tx, ty, tz,
                com.moddingfromamod.wish.reveal.RingPlan.impactRadius(crater),
                owner == null ? com.moddingfromamod.wish.reveal.PillarPalette.WORLD
                        : com.moddingfromamod.wish.reveal.WishOrbs.paletteOf(owner), owner);
        if (onArrive != null) {
            onArrive.run();
        }
        return true;
    }
}
