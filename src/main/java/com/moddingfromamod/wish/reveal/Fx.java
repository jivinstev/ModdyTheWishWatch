package com.moddingfromamod.wish.reveal;

import com.mojang.math.Transformation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>The display entities a wish's orb and reveals are drawn with</b>.
 *
 * <p>Every one carries {@link #TAG} and the wish's own tag, so whatever ends a wish (finish, stop,
 * a failed grant, a crash and a restart) can find and remove them, and Gate B can count what is
 * left. A floating orb after a failed wish is exactly what must never happen. ⚠ A display IS saved
 * with its chunk when that chunk unloads under it (the child walked away mid-wish), and nothing tracks
 * the copy that comes back — so a tagged display that joins a level LOADED FROM DISK is refused
 * ({@code WishOrbs.onJoin}). Every live one joins fresh, from {@link #add}.
 */
public final class Fx {

    /** On every orb and reveal display. */
    public static final String TAG = "moddy_wish_fx";

    /** How far a client draws them, as a multiple of the entity distance (1 = 64 blocks). */
    public static final float FAR = 4f;

    /** The ease for a display moved or reposed every {@code every} server ticks: always longer than the gap ({@link FxGlide}). */
    public static int easeFor(int every) {
        return FxGlide.easeFor(every);
    }

    /** Ticks a client takes to glide to a new position, for a display moved every tick (a reveal steps every tick). */
    public static final int GLIDE = FxGlide.easeFor(1);

    private Fx() {
    }

    /** The wish's own tag: {@code moddy_wish_fx_<first 8 of its id>}. */
    public static String wishTag(java.util.UUID wishId) {
        return TAG + "_" + (wishId == null ? "none" : wishId.toString().substring(0, 8));
    }

    /** A glowing block display at (x, y, z), drawn from {@code range} × 64 blocks away. */
    public static Entity block(ServerLevel level, BlockState state, double x, double y, double z,
                               float range, String wishTag) {
        Entity d = EntityTypes.BLOCK_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        if (d == null) {
            return null;
        }
        d.snapTo(x, y, z, 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        tag.put("block_state", NbtUtils.writeBlockState(state));
        common(tag, range);
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        return add(level, d, wishTag);
    }

    /**
     * A flat, camera-facing band of light: a text display whose only content is its background,
     * turned to face the viewer about the vertical axis. A block is shaded on every side (a white
     * concrete pillar filmed grey); a text background is drawn flat, in exactly {@code argb}, at
     * full brightness, and can be see-through, which is what a beam of light needs.
     */
    public static Entity beam(ServerLevel level, double x, double y, double z, float range, String wishTag,
                              int argb) {
        return light(level, x, y, z, range, wishTag, argb, "vertical");
    }

    /**
     * A flat band of light that does NOT turn to face the viewer: posed with {@link #ribbon}, for an
     * arc of lightning or a glow lying on the ground.
     */
    public static Entity band(ServerLevel level, double x, double y, double z, float range, String wishTag,
                              int argb) {
        return light(level, x, y, z, range, wishTag, argb, "fixed");
    }

    private static Entity light(ServerLevel level, double x, double y, double z, float range, String wishTag,
                                int argb, String billboard) {
        Entity d = EntityTypes.TEXT_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        if (d == null) {
            return null;
        }
        d.snapTo(x, y, z, 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        // ONE space, encoded through the codec. Since 1.21.5 a string tag here is LITERAL text, not
        // JSON: the 1.21.4 spelling "\" \"" became the three characters `" "`, a 14-pixel background
        // instead of {@link #BEAM_UNIT_W}'s 5, so every beam and the star at the pillar's foot came
        // out 2.8x too wide with two white quote marks drawn on them (the bump).
        tag.put("text", textTag(LIGHT_TEXT));
        tag.putString("billboard", billboard);
        tag.putInt("background", argb);
        tag.putInt("line_width", 200);
        tag.putBoolean("shadow", false);
        common(tag, range);
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        return add(level, d, wishTag);
    }

    /** A light's whole text: one space, so only its background shows. */
    static final String LIGHT_TEXT = " ";

    /** {@code text} as 1.21.8 stores it: the component codec's own NBT, never a JSON string. */
    static net.minecraft.nbt.Tag textTag(String text) {
        return net.minecraft.network.chat.ComponentSerialization.CODEC
                .encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, net.minecraft.network.chat.Component.literal(text))
                .getOrThrow();
    }

    /** One space's background, in blocks: 5 × 10 pixels at 1/40 of a block, standing on its foot. */
    static final float BEAM_UNIT_W = 0.125f;
    static final float BEAM_UNIT_H = 0.25f;

    /**
     * Size a {@link #beam} to {@code width} × {@code height}, standing on its display's position, pushed
     * {@code back} away from the viewer so layered beams do not flicker against each other.
     */
    public static void beamPose(Entity d, float width, float height, float back) {
        beamAt(d, 0f, width, height, back, 0);
    }

    /**
     * As {@link #beamPose}, standing {@code footY} above the display's position and eased over {@code ease} ticks: a
     * beam that rises, snaps down from the sky, flares, shrinks to a point or fires up as a bolt.
     */
    public static void beamAt(Entity d, float footY, float width, float height, float back, int ease) {
        if (d == null) {
            return;
        }
        float sx = width / BEAM_UNIT_W;
        pose(d, new Transformation(new Vector3f(-BEAM_OFF_X * sx, footY, -back), new Quaternionf(),
                new Vector3f(sx, height / BEAM_UNIT_H, 1f), new Quaternionf()), ease);
    }

    /** Set how long a display glides to each new position ({@code teleport_duration}); see {@link #easeFor}. */
    public static void glide(Entity d, int ticks) {
        if (d instanceof net.minecraft.world.entity.Display) {
            ((com.moddingfromamod.mixin.DisplayPoseInvoker) d).moddingfromamod$setPosRotInterpolationDuration(
                    Math.max(0, Math.min(59, ticks)));
        }
    }

    /** A space's background sits half a pixel right of centre; this pulls it back, per unit of scale. */
    static final float BEAM_OFF_X = 0.0125f;

    /**
     * Pose a {@link #band} as a strip of light {@code width} wide from {@code a} to {@code b} (offsets
     * from the display's own position), its flat face turned {@code twist} radians about the strip.
     * Zero length or width hides it.
     */
    public static void ribbon(Entity d, Vector3f a, Vector3f b, float width, float twist) {
        ribbon(d, a, b, width, twist, 0);
    }

    /** As {@link #ribbon}, eased over {@code ease} ticks (a strip that draws itself out). */
    public static void ribbon(Entity d, Vector3f a, Vector3f b, float width, float twist, int ease) {
        if (d == null) {
            return;
        }
        Vector3f dir = new Vector3f(b).sub(a);
        float len = dir.length();
        if (len < 1e-3f || width <= 0f) {
            pose(d, new Transformation(new Vector3f(a), new Quaternionf(), new Vector3f(0f, 0f, 0f),
                    new Quaternionf()), ease);
            return;
        }
        float sx = width / BEAM_UNIT_W;
        Quaternionf turn = new Quaternionf().rotationTo(0f, 1f, 0f, dir.x / len, dir.y / len, dir.z / len)
                .rotateY(twist);
        Vector3f shift = new Quaternionf(turn).transform(new Vector3f(-BEAM_OFF_X * sx, 0f, 0f));
        pose(d, new Transformation(new Vector3f(a).add(shift), turn, new Vector3f(sx, len / BEAM_UNIT_H, 1f),
                new Quaternionf()), ease);
    }

    // ---- the evolved pillar's pieces. Every call that differs between Minecraft versions (a block or entity
    // constant, a tag read, the flash particle's options) is HERE, once, so a port touches one place.

    /**
     * A block display of the block named {@code blockId} (e.g. {@code minecraft:light_blue_stained_glass}), with a
     * glowing outline in {@code glowRgb} (no outline when negative): the evolved pillar's glass column, rings and
     * shards. Named by id, never a {@code Blocks} constant, so it reads the same on every version.
     */
    public static Entity glowBlock(ServerLevel level, String blockId, double x, double y, double z, float range,
                                   String wishTag, int glowRgb) {
        Entity d = net.minecraft.world.entity.EntityTypes.BLOCK_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        if (d == null) {
            return null;
        }
        d.snapTo(x, y, z, 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        CompoundTag state = new CompoundTag();
        state.putString("Name", blockId);
        tag.put("block_state", state);
        if (glowRgb >= 0) {
            tag.putBoolean("Glowing", true);
            tag.putInt("glow_color_override", glowRgb & 0xFFFFFF);
        }
        common(tag, range);
        // A born-hidden piece: zero scale until its first pose lands, so nothing pops in at full size.
        tag.put("transformation", hiddenPose());
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        return add(level, d, wishTag);
    }

    /** As {@link #glowBlock}, from a block state (a sampled part of a creature). */
    public static Entity stateBlock(ServerLevel level, BlockState state, double x, double y, double z, float range,
                                    String wishTag) {
        Entity d = block(level, state, x, y, z, range, wishTag);
        cube(d, 0f, 0f, 0f, new Quaternionf(), 0);
        return d;
    }

    private static CompoundTag hiddenPose() {
        CompoundTag t = new CompoundTag();
        net.minecraft.nbt.ListTag zero = new net.minecraft.nbt.ListTag();
        for (int i = 0; i < 3; i++) {
            zero.add(net.minecraft.nbt.FloatTag.valueOf(0f));
        }
        net.minecraft.nbt.ListTag rot = new net.minecraft.nbt.ListTag();
        for (float f : new float[]{0f, 0f, 0f, 1f}) {
            rot.add(net.minecraft.nbt.FloatTag.valueOf(f));
        }
        t.put("translation", zero.copy());
        t.put("scale", zero.copy());
        t.put("left_rotation", rot.copy());
        t.put("right_rotation", rot.copy());
        return t;
    }

    /**
     * A text display of two enchanting glyphs (the alt font) in {@code rgb}, with a dark shadow so it reads on a white
     * sky, standing upright at (x, y, z) and turned by its pose. The text is parsed from JSON, the one spelling every
     * version reads.
     */
    public static Entity glyph(ServerLevel level, String letters, int rgb, double x, double y, double z, float range,
                               String wishTag) {
        Entity d = net.minecraft.world.entity.EntityTypes.TEXT_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        if (d == null) {
            return null;
        }
        d.snapTo(x, y, z, 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        String json = "{\"text\":\"" + letters.replaceAll("[^a-z]", "") + "\",\"font\":\"minecraft:alt\",\"color\":\""
                + String.format("#%06X", rgb & 0xFFFFFF) + "\"}";
        tag.put("text", jsonText(json));
        tag.putString("billboard", "fixed");
        tag.putInt("background", 0);
        tag.putBoolean("shadow", true);
        common(tag, range);
        tag.put("transformation", hiddenPose());
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        d.addTag(GLYPH);
        return add(level, d, wishTag);
    }

    /**
     * A bar of light that always faces whoever looks at it ({@code billboard: center}): the item glint's star is two of
     * them. The bar is a GLYPH ({@link ItemGlint#STAR_GLYPH}, a full block) in {@code rgb}, never a text background:
     * its background is fully transparent ({@link ItemGlint#STAR_BACKGROUND}, 0, not the client's default grey), with no
     * default background, no shadow and not drawn through walls, so nothing but the bar shows (filmed 2026-12-10: a
     * background drew a translucent grey box round the star). Born hidden; pose it with {@link #barPose}.
     */
    public static Entity facingBar(ServerLevel level, double x, double y, double z, String wishTag, int rgb) {
        Entity d = net.minecraft.world.entity.EntityTypes.TEXT_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        if (d == null) {
            return null;
        }
        d.snapTo(x, y, z, 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        tag.put("text", jsonText("{\"text\":\"" + ItemGlint.STAR_GLYPH + "\",\"color\":\""
                + String.format("#%06X", rgb & 0xFFFFFF) + "\"}"));
        tag.putString("billboard", "center");
        tag.putInt("background", ItemGlint.STAR_BACKGROUND);
        tag.putBoolean("default_background", false);
        tag.putBoolean("see_through", false);
        tag.putBoolean("shadow", false);
        tag.putInt("line_width", 200);
        common(tag, 2f);
        tag.put("transformation", hiddenPose());
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        d.addTag(GLYPH);
        return add(level, d, wishTag);
    }

    /**
     * Pose a {@link #facingBar} as a bar {@code length} long and {@code thick} thick, centred on its display, turned
     * {@code turn} radians in the viewer's plane (0 across, π/2 upright), eased over {@code ease} ticks.
     */
    public static void barPose(Entity d, float length, float thick, float turn, int ease) {
        if (d == null) {
            return;
        }
        float sx = length / ItemGlint.GLYPH_W, sy = thick / ItemGlint.GLYPH_H;
        Quaternionf q = new Quaternionf().rotationZ(turn);
        // the glyph stands on the line's foot, one pixel below its top: centre it on the display
        Vector3f centre = q.transform(new Vector3f(0f, -(ItemGlint.GLYPH_FOOT + ItemGlint.GLYPH_H / 2f) * sy, 0f));
        pose(d, new Transformation(centre, q, new Vector3f(sx, sy, 1f), new Quaternionf()), ease);
    }

    /**
     * The box a creature fills: its own box, or the union of its parts for a creature made of several (an ender dragon,
     * a modded giant: NeoForge's {@code getParts}). {@code {width, height}}, the width the wider of x and z. Read from
     * the game's own data, the same for every creature.
     */
    public static double[] size(Entity e) {
        if (e == null) {
            return new double[] {0, 0};
        }
        net.minecraft.world.phys.AABB box = e.getBoundingBox();
        if (e.isMultipartEntity() && e.getParts() != null) {
            for (var part : e.getParts()) {
                if (part != null) {
                    box = box.minmax(part.getBoundingBox());
                }
            }
        }
        return new double[] {Math.max(box.getXsize(), box.getZsize()), box.getYsize()};
    }

    /** Is this creature's type a boss by the game's own signal (the {@code c:bosses} tag, or a boss's health)? */
    public static boolean gameBoss(Entity e) {
        return e != null && com.moddingfromamod.mob.GameBosses.isBoss(typeId(e));
    }

    /** The entity types that play an entrance of their own ({@code moddingfromamod:own_entrance}, data the owner edits). */
    static final net.minecraft.tags.TagKey<EntityType<?>> OWN_ENTRANCE = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ENTITY_TYPE,
            net.minecraft.resources.Identifier.fromNamespaceAndPath(com.moddingfromamod.ModdingFromAModMod.MODID,
                    "own_entrance"));

    /**
     * Does a creature that just joined play an entrance of its own (a mod boss's spawn animation, a warden emerging)?
     * Its type is in {@link #OWN_ENTRANCE}, or it joined in a pose that is not standing.
     */
    public static boolean ownEntrance(Entity e) {
        return e != null && (e.getType().builtInRegistryHolder().is(OWN_ENTRANCE) || e.getPose() != net.minecraft.world.entity.Pose.STANDING);
    }

    /** Does it fly (a flying path, a ghast or phantom, or no gravity)? */
    public static boolean flies(Entity e) {
        if (e instanceof net.minecraft.world.entity.Mob m) {
            if (m.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.FlyingPathNavigation
                    || com.moddingfromamod.compat.Mobs.isFlyingMob(m)) {
                return true;
            }
        }
        return e != null && e.isNoGravity();
    }

    /** Does it swim (a water-bound path)? */
    public static boolean swims(Entity e) {
        return e instanceof net.minecraft.world.entity.Mob m
                && m.getNavigation() instanceof net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation;
    }

    /** A pillar of dust of {@code state} (the ground rising), or none when 0 or less. */
    public static void dustPillar(ServerLevel level, BlockState state, double x, double y, double z, int count,
                                  double dx, double dy, double dz) {
        if (count <= 0 || state == null) {
            return;
        }
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                net.minecraft.core.particles.ParticleTypes.DUST_PILLAR, state), x, y, z, count, dx, dy, dz, 0);
    }

    /** One particle thrown along (vx, vy, vz) at {@code speed}: the game's directional form (a count of zero). */
    public static void fling(ServerLevel level, net.minecraft.core.particles.ParticleOptions type, double x, double y,
                             double z, double vx, double vy, double vz, double speed) {
        level.sendParticles(type, x, y, z, 0, vx, vy, vz, speed);
    }

    /** {@code text} on {@code player}'s action bar. */
    public static void actionBar(net.minecraft.server.level.ServerPlayer player, net.minecraft.network.chat.Component text) {
        if (player != null) {
            player.sendOverlayMessage(text);
        }
    }

    /**
     * A title and its subtitle for one player, in {@code rgb} (negative: white): the subtitle first, since a client shows
     * it with the next title, and the title is what starts both. Plain text, so a stock client draws it.
     */
    public static void title(net.minecraft.server.level.ServerPlayer player, String title, String subtitle, int rgb) {
        if (player == null || title == null) {
            return;
        }
        var t = net.minecraft.network.chat.Component.literal(title);
        if (rgb >= 0) {
            t = t.withStyle(s -> s.withColor(rgb & 0xFFFFFF));
        }
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(5, 40, 10));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                net.minecraft.network.chat.Component.literal(subtitle == null ? "" : subtitle)));
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(t));
    }

    /** A plain label (a stack's count under its item): {@code text} in {@code rgb} with a shadow, facing the viewer. */
    public static Entity label(ServerLevel level, String text, int rgb, double x, double y, double z, String wishTag) {
        Entity d = net.minecraft.world.entity.EntityTypes.TEXT_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        if (d == null) {
            return null;
        }
        d.snapTo(x, y, z, 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        String json = "{\"text\":\"" + text.replaceAll("[^0-9a-zA-Z× +]", "") + "\",\"bold\":true,\"color\":\""
                + String.format("#%06X", rgb & 0xFFFFFF) + "\"}";
        tag.put("text", jsonText(json));
        tag.putString("billboard", "center");
        tag.putInt("background", 0);
        tag.putBoolean("shadow", true);
        common(tag, 2f);
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        d.addTag(GLYPH);
        return add(level, d, wishTag);
    }

    /** On a text display that is words, not a band of light (a glyph, a label): {@code text} is not one space. */
    public static final String GLYPH = TAG + "_glyph";

    private static net.minecraft.nbt.Tag jsonText(String json) {
        var parsed = net.minecraft.network.chat.ComponentSerialization.CODEC
                .parse(com.mojang.serialization.JsonOps.INSTANCE, com.google.gson.JsonParser.parseString(json))
                .result().orElse(net.minecraft.network.chat.Component.literal(""));
        return net.minecraft.network.chat.ComponentSerialization.CODEC
                .encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, parsed).getOrThrow();
    }

    /** Does {@code e} carry {@code tag}? */
    public static boolean has(Entity e, String tag) {
        return e != null && e.entityTags().contains(tag);
    }

    /** The registry id of {@code e}'s type, as text ({@code minecraft:snow_golem}). */
    public static String typeId(Entity e) {
        return e == null ? "" : String.valueOf(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()));
    }

    /** The block state a block display shows, or null for any other entity. */
    public static BlockState shownState(Entity e) {
        if (!(e instanceof net.minecraft.world.entity.Display.BlockDisplay)) {
            return null;
        }
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(e);
        // 26.3: a display saves its state through BlockState.CODEC, which writes a block's DEFAULT state as the bare
        // block id (a string) and only any other state as a compound, so read it back with that codec, never as a
        // compound (a glowstone or a polished andesite piece read as nothing).
        var saved = tag.get("block_state");
        return saved == null ? null
                : BlockState.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, saved).result().orElse(null);
    }

    /**
     * Send {@code count} particles, or none at all when {@code count} is 0 or less. A count that comes from a spent
     * budget is 0, and {@code sendParticles} with 0 sends ONE particle flung at {@code speed} in a direction (the
     * vanilla meaning of a zero count): every budgeted burst goes through here.
     */
    public static void particles(ServerLevel level, net.minecraft.core.particles.ParticleOptions type, double x, double y,
                                 double z, int count, double dx, double dy, double dz, double speed) {
        if (count > 0) {
            level.sendParticles(type, x, y, z, count, dx, dy, dz, speed);
        }
    }

    /** The white flash: white on 1.21.8 (its only colour), which is what the commit wants anyway. */
    public static void flash(ServerLevel level, double x, double y, double z, int count, double spread) {
        level.sendParticles(net.minecraft.core.particles.ColorParticleOption.create(net.minecraft.core.particles.ParticleTypes.FLASH, 0xFFFFFFFF), x, y, z, count, spread, spread, spread, 0);
    }

    /** Coloured dust in {@code rgb}: the colour a Bedrock player (who may not see a display) still sees. */
    public static void dust(ServerLevel level, int rgb, float scale, double x, double y, double z, int count,
                            double dx, double dy, double dz) {
        if (count <= 0) {
            return;
        }
        level.sendParticles(new net.minecraft.core.particles.DustParticleOptions(rgb & 0xFFFFFF, scale), x, y, z, count,
                dx, dy, dz, 0);
    }

    /** The block named {@code id} ({@code minecraft:sand}), or null for none, a bad name or air. */
    public static BlockState blockNamed(String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        net.minecraft.resources.Identifier rl = net.minecraft.resources.Identifier.tryParse(id);
        if (rl == null) {
            return null;
        }
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(rl)
                .map(net.minecraft.world.level.block.Block::defaultBlockState)
                .filter(s -> !s.isAir()).orElse(null);
    }

    /** Crumbs of {@code state} (the ground jumping), {@code count} of them, or none when 0 or less. */
    public static void crumbs(ServerLevel level, BlockState state, double x, double y, double z, int count,
                              double dx, double dy, double dz) {
        if (count <= 0 || state == null) {
            return;
        }
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(
                net.minecraft.core.particles.ParticleTypes.BLOCK, state), x, y, z, count, dx, dy, dz, 0);
    }

    /** Pose a display as a box {@code sx × sy × sz} whose bottom centre is {@code foot} away from the display (a column). */
    public static void column(Entity d, float footY, float w, float h, int ease) {
        if (d == null) {
            return;
        }
        pose(d, new Transformation(new Vector3f(-w / 2f, footY, -w / 2f), new Quaternionf(), new Vector3f(w, h, w),
                new Quaternionf()), ease);
    }

    /**
     * Pose a glyph text display {@code radius} out from its own position at angle {@code a} (radians, about the
     * vertical), facing outward, {@code y} up, at {@code scale}. The translation is turned with the glyph, so a ring of
     * them orbits the display's position and the client eases each step.
     */
    public static void orbitPose(Entity d, double a, double radius, float y, float scale, int ease) {
        if (d == null) {
            return;
        }
        Quaternionf turn = new Quaternionf().rotationY((float) (-a + Math.PI / 2));
        Vector3f at = new Vector3f((float) (Math.cos(a) * radius), y, (float) (Math.sin(a) * radius));
        pose(d, new Transformation(at, turn, new Vector3f(scale, scale, scale), new Quaternionf()), ease);
    }

    /** Hide a display without removing it (zero scale), eased over {@code ease} ticks. */
    public static void vanish(Entity d, int ease) {
        if (d == null) {
            return;
        }
        pose(d, new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0f, 0f, 0f), new Quaternionf()), ease);
    }

    /** An item display of the real item, for the item reveal. */
    public static Entity item(ServerLevel level, ItemStack stack, double x, double y, double z, String wishTag) {
        Entity d = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        if (d == null || stack == null || stack.isEmpty()) {
            return null;
        }
        d.snapTo(x, y, z, 0f, 0f);
        CompoundTag tag = com.moddingfromamod.compat.EntityNbt.save(d);
        // Every client near it is sent this stack, so with a stock client on the server it is one a stock client can
        // read (StockClientStacks).
        ItemStack shown = com.moddingfromamod.item.StockClientStacks.clean(stack,
                com.moddingfromamod.item.StockClientStacks.anyStockClient(level.getServer()), level.registryAccess());
        tag.put("item", com.moddingfromamod.compat.EntityNbt.saveStack(shown, level.registryAccess()));
        common(tag, 2f);
        com.moddingfromamod.compat.EntityNbt.load(d, tag);
        return add(level, d, wishTag);
    }

    private static void common(CompoundTag tag, float range) {
        tag.putInt("teleport_duration", GLIDE);
        tag.putFloat("view_range", range);
        CompoundTag light = new CompoundTag();
        light.putInt("block", 15);
        light.putInt("sky", 15);
        tag.put("brightness", light);
    }

    private static Entity add(ServerLevel level, Entity d, String wishTag) {
        d.addTag(TAG);
        if (wishTag != null) {
            d.addTag(wishTag);
        }
        d.setNoGravity(true);
        level.addFreshEntity(d);
        FxVeil.hideNow(level, d);      //: never on a camera's connection, so never in a photo
        return d;
    }

    /**
     * Pose a display as a cube of {@code size} centred on its own position, turned by {@code spin},
     * eased over {@code ease} ticks. A display draws its block from its corner, so the translation
     * moves the corner back by half a size (after turning, so it turns about its centre).
     */
    public static void cube(Entity d, float sx, float sy, float sz, Quaternionf spin, int ease) {
        if (d == null) {
            return;
        }
        Vector3f corner = new Quaternionf(spin).transform(new Vector3f(-sx / 2f, -sy / 2f, -sz / 2f));
        pose(d, new Transformation(corner, new Quaternionf(spin), new Vector3f(sx, sy, sz), new Quaternionf()), ease);
    }

    /**
     * Pose a display as a box of {@code sx × sy × sz} centred {@code offset} away from the display's
     * own position, turned by {@code spin}. The display stays put and only its shape moves, so a
     * whole pillar of pieces can stand on one spot and still swirl (no position packets, and the
     * client eases the change over {@code ease} ticks).
     */
    public static void cubeAt(Entity d, Vector3f offset, float sx, float sy, float sz, Quaternionf spin,
                              int ease) {
        if (d == null) {
            return;
        }
        Vector3f corner = new Quaternionf(spin).transform(new Vector3f(-sx / 2f, -sy / 2f, -sz / 2f));
        pose(d, new Transformation(corner.add(offset), new Quaternionf(spin), new Vector3f(sx, sy, sz),
                new Quaternionf()), ease);
    }

    /** Pose an item display at a uniform scale, turned by {@code spin} (item displays are centred). */
    public static void itemPose(Entity d, float scale, Quaternionf spin, int ease) {
        if (d == null) {
            return;
        }
        pose(d, new Transformation(new Vector3f(), new Quaternionf(spin), new Vector3f(scale, scale, scale),
                new Quaternionf()), ease);
    }

    private static void pose(Entity d, Transformation t, int ease) {
        var p = (com.moddingfromamod.mixin.DisplayPoseInvoker) d;
        p.moddingfromamod$setTransformation(t);
        p.moddingfromamod$setTransformationInterpolationDuration(Math.max(0, ease));
        p.moddingfromamod$setTransformationInterpolationDelay(0);
    }

    /**
     * Remove every orb and reveal display in this level; returns how many. For restarts and tests.
     * Sees LOADED chunks only ({@code getAllEntities}); a display saved with an unloaded chunk is
     * refused when it loads instead ({@code WishOrbs.onJoin}).
     */
    public static int sweep(ServerLevel level, String tag) {
        // Found first, discarded after: a discard takes the entity out of the very map
        // getAllEntities() is iterating, and when that map shrinks mid-loop the iterator runs off its end.
        java.util.List<Entity> found = new java.util.ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (e != null && e.entityTags().contains(tag)) {
                found.add(e);
            }
        }
        found.forEach(Entity::discard);
        return found.size();
    }

    /** How many of them are alive in this level (Gate B's count). */
    public static int count(ServerLevel level, String tag) {
        int n = 0;
        for (Entity e : level.getAllEntities()) {
            if (e != null && e.isAlive() && e.entityTags().contains(tag)) {
                n++;
            }
        }
        return n;
    }
}
