package com.moddingfromamod.wish.reveal;

import java.util.List;
import java.util.UUID;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * <b>Gate B for the evolved wish pillar</b>: what a headless server can check. The timing of the
 * Apprentice's snap and the Magician's stacking rings, the speed budget, that every pillar and handoff leaves
 * nothing behind on every ending (done, cancel, a wisher leaving, a chunk reload), the kill switch, and the vanilla
 * snow golem built from its own parts before the real one takes over.
 *
 * <p>How it LOOKS is Gate C's (the film). Each test counts only displays carrying its own wish's tag, and drives the
 * pillar and the reveals with its own clock inside one tick, so nothing another test runs can move its numbers.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class PillarGameTest {

    private static final String BATCH = "pillar";

    private static double[] at(GameTestHelper helper, int x, int y, int z) {
        BlockPos p = helper.absolutePos(new BlockPos(x, y, z));
        return new double[]{p.getX() + 0.5, p.getY(), p.getZ() + 0.5};
    }

    /** How many of {@code wish}'s displays show {@code blockId}. */
    private static int showing(ServerLevel level, UUID wish, String blockId) {
        int n = 0;
        for (Entity e : level.getAllEntities()) {
            if (Fx.has(e, Fx.wishTag(wish)) && e.isAlive()) {
                var s = Fx.shownState(e);
                if (s != null && blockId.equals(String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock())))) {
                    n++;
                }
            }
        }
        return n;
    }

    private static int glyphs(ServerLevel level, UUID wish) {
        int n = 0;
        for (Entity e : level.getAllEntities()) {
            if (Fx.has(e, Fx.wishTag(wish)) && Fx.has(e, Fx.GLYPH) && e.isAlive()) {
                n++;
            }
        }
        return n;
    }

    /** The text display of {@code wish} whose background is exactly {@code argb} (a band of light), or null. */
    private static Entity lightOf(ServerLevel level, UUID wish, int argb) {
        for (Entity e : level.getAllEntities()) {
            if (Fx.has(e, Fx.wishTag(wish)) && e.isAlive() && e instanceof Display.TextDisplay
                    && com.moddingfromamod.compat.EntityNbt.save(e).getIntOr("background", 0) == argb) {
                return e;
            }
        }
        return null;
    }

    /** The evolved pillar's glow beam in {@code pal}'s colour (its core is {@link #coreOf}). */
    private static Entity columnOf(ServerLevel level, UUID wish, PillarPalette pal) {
        return lightOf(level, wish, PillarLook.glowArgb(pal));
    }

    private static Entity coreOf(ServerLevel level, UUID wish, PillarPalette pal) {
        return lightOf(level, wish, PillarLook.coreArgb(pal));
    }

    /** How tall a band of light stands, in blocks. */
    private static float heightOf(Entity beam) {
        CompoundTag t = com.moddingfromamod.compat.EntityNbt.save(beam).getCompound("transformation").orElse(new CompoundTag());
        return t.getList("scale").map(l -> l.getFloat(1).orElse(-1f)).orElse(-1f) * Fx.BEAM_UNIT_H;
    }

    // ---- timing --------------------------------------------------------------------------------------------------

    /**
     * The Apprentice: a beam of light that snaps down from a sliver in the sky to its full height (into the sky, no end
     * partway up), then three rings of eight click on, all within 0.4 s; its displays come from the pillars' own
     * allowance.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void theApprenticeSnapsAndThreeRingsClickOn(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID wish = UUID.randomUUID();
        double[] c = at(helper, 2, 1, 2);
        MockPlayerNetwork.afterTest(helper, () -> WishOrbs.drop(wish));
        int heldBefore = FxBudget.PILLARS.displays();
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 1, 0f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        helper.assertTrue(WishOrbs.displays(wish) == 3, Component.literal("a fresh pillar is a far beam, a glow and a core; saw "
                + WishOrbs.displays(wish)));
        Entity col = columnOf(level, wish, PillarPalette.CYAN), core = coreOf(level, wish, PillarPalette.CYAN);
        helper.assertTrue(col != null && core != null && heightOf(col) == 0f,
                Component.literal("the Apprentice's beam starts as a sliver of light"));
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 1, 0f, 2, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        helper.assertTrue(Math.abs(heightOf(col) - PillarLook.FAR_H) < 1e-3 && Math.abs(heightOf(core) - PillarLook.FAR_H) < 1e-3,
                Component.literal("the beam did not snap down the whole height of the sky beam: " + heightOf(col) + ", "
                        + heightOf(core)));
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 1, 0f, 4, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        helper.assertTrue(WishOrbs.displays(wish) == 3 + PillarLook.APP_TILES,
                Component.literal("one ring at 0.2 s; saw " + WishOrbs.displays(wish)));
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 1, 0f, 8, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        int full = WishOrbs.displays(wish);
        helper.assertTrue(full == 3 + PillarLook.APP_RINGS * PillarLook.APP_TILES,
                Component.literal("three rings by 0.4 s; saw " + full));
        for (long t = 10; t <= 400; t += 2) {
            WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 1, 0f, t, PillarLook.Style.EVOLVED,
                    PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        }
        helper.assertTrue(WishOrbs.displays(wish) == full, Component.literal("an Apprentice pillar grew while it waited"));
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == full, Component.literal("displays outside the pillar's own list"));
        helper.assertTrue(FxBudget.PILLARS.displays() - heldBefore == full,
                Component.literal("the pillar's displays are not counted in the pillars' allowance: "
                        + (FxBudget.PILLARS.displays() - heldBefore) + " of " + full));
        WishOrbs.drop(wish);
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0, Component.literal("a dropped pillar left displays"));
        helper.assertTrue(FxBudget.PILLARS.displays() == heldBefore,
                Component.literal("a dropped pillar did not give its displays back to the pillars' allowance"));
        helper.succeed();
    }

    /**
     * The Magician: the beam rises slowly into the sky while ten rings of glyphs stack up it from the foot, a ring at a
     * time, whatever his plan says; never more than ten; each plan step done sends a pulse up (the glyphs swell as it
     * passes); and it keeps turning for as long as the wait lasts (a 40 s wait and far longer), within the budget.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void theMagiciansColumnFillsWithTurningGlyphRingsAndPulsesEachStep(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID wish = UUID.randomUUID();
        double[] c = at(helper, 2, 1, 2);
        MockPlayerNetwork.afterTest(helper, () -> WishOrbs.drop(wish));
        PillarPalette violet = PillarPalette.PLAYERS.get(1);
        long t = 0;
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 4, 0f, t, PillarLook.Style.EVOLVED,
                PillarLook.Character.MAGICIAN, null, violet);
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 4, 0f, t += 2, PillarLook.Style.EVOLVED,
                PillarLook.Character.MAGICIAN, null, violet);
        helper.assertTrue(glyphs(level, wish) == PillarLook.GLYPHS,
                Component.literal("as the beam starts to rise: one glyph ring; saw " + glyphs(level, wish) + " glyphs"));
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 4, 0f, t += 2, PillarLook.Style.EVOLVED,
                PillarLook.Character.MAGICIAN, null, violet);
        helper.assertTrue(glyphs(level, wish) <= 2 * PillarLook.GLYPHS, Component.literal("rings stack one at a time"));
        // the plan has not moved, yet the column fills: all ten rings by the time the beam has risen
        for (; t <= 2 + PillarLook.MAG_RISE; t += 2) {
            WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 4, 0f, t, PillarLook.Style.EVOLVED,
                    PillarLook.Character.MAGICIAN, null, violet);
        }
        helper.assertTrue(glyphs(level, wish) == PillarLook.MAG_RINGS * PillarLook.GLYPHS,
                Component.literal("the column is not full of rings once the beam has risen; saw "
                        + glyphs(level, wish) / PillarLook.GLYPHS + " rings"));
        Entity col = columnOf(level, wish, violet);
        helper.assertTrue(col != null && Math.abs(heightOf(col) - PillarLook.FAR_H) < 1e-3,
                Component.literal("the beam does not reach into the sky beam: " + (col == null ? "none" : heightOf(col))));
        // a step done: a pulse runs up; the bottom ring swells first
        WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 4, 0.25f, t += 2, PillarLook.Style.EVOLVED,
                PillarLook.Character.MAGICIAN, null, violet);
        float swell = 0f;
        for (Entity e : level.getAllEntities()) {
            if (Fx.has(e, Fx.wishTag(wish)) && Fx.has(e, Fx.GLYPH)) {
                CompoundTag tf = com.moddingfromamod.compat.EntityNbt.save(e).getCompound("transformation").orElse(new CompoundTag());
                swell = Math.max(swell, tf.getList("scale").map(l -> l.getFloat(0).orElse(0f)).orElse(0f));
            }
        }
        helper.assertTrue(swell > PillarLook.GLYPH_SCALE * 1.05f,
                Component.literal("a plan step done sent no pulse up the glyphs: the largest glyph is " + swell));
        // eight steps, all done; a 40 s and a 5 min wait keep turning, never a ring more
        Entity probe = null;
        CompoundTag before = null;
        for (int i = 0; i < 3000; i++) {
            WishOrbs.showForTest(level, wish, c[0], c[1], c[2], 8, 1f, t += 2, PillarLook.Style.EVOLVED,
                    PillarLook.Character.MAGICIAN, null, violet);
            if (i == 2900) {
                for (Entity e : level.getAllEntities()) {
                    if (Fx.has(e, Fx.wishTag(wish)) && Fx.has(e, Fx.GLYPH)) {
                        probe = e;
                        break;
                    }
                }
                before = probe == null ? null : com.moddingfromamod.compat.EntityNbt.save(probe).getCompound("transformation").orElse(null);
            }
        }
        helper.assertTrue(glyphs(level, wish) == PillarLook.MAG_RINGS * PillarLook.GLYPHS,
                Component.literal("a long wait shows ten rings, never more; saw " + glyphs(level, wish) / PillarLook.GLYPHS));
        helper.assertTrue(WishOrbs.displays(wish) <= PillarLook.MAX_PILLAR_DISPLAYS,
                Component.literal("over the budget: " + WishOrbs.displays(wish)));
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == WishOrbs.displays(wish),
                Component.literal("displays outside the pillar's own list"));
        if (probe != null && before != null) {
            CompoundTag after = com.moddingfromamod.compat.EntityNbt.save(probe).getCompound("transformation").orElse(null);
            helper.assertTrue(after != null && !after.equals(before), Component.literal("after 5 minutes the glyph rings stopped turning"));
            int ease = com.moddingfromamod.compat.EntityNbt.save(probe).getIntOr("interpolation_duration", 0);
            helper.assertTrue(ease > PillarLook.MAG_POSE_EVERY, Component.literal("a glyph is eased over " + ease
                    + " ticks but reposed every " + PillarLook.MAG_POSE_EVERY + ": it would halt between poses"));
        }
        helper.assertTrue(columnOf(level, wish, violet) != null && coreOf(level, wish, violet) != null,
                Component.literal("the beam is the wisher's colour (violet), never recoloured"));
        WishOrbs.drop(wish);
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0, Component.literal("a dropped pillar left displays"));
        helper.succeed();
    }

    // ---- the kill switch -----------------------------------------------------------------------------------------

    /** {@code reveal.pillar=classic}: the pillar and the reveal are exactly the old ones (no glass column, no core). */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void theKillSwitchBringsBackTheClassicPillarAndReveal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID classic = UUID.randomUUID(), evolved = UUID.randomUUID();
        double[] c = at(helper, 2, 1, 2);
        double[] e = at(helper, 6, 1, 6);
        MockPlayerNetwork.afterTest(helper, () -> {
            WishOrbs.drop(classic);
            WishOrbs.drop(evolved);
            Reveals.cut(classic);
            Reveals.cut(evolved);
        });
        helper.assertTrue(PillarLook.styleOf(null, "classic") == PillarLook.Style.CLASSIC,
                Component.literal("the setting's classic value is not the classic style"));
        for (long t = 0; t <= 10; t += 2) {
            WishOrbs.showForTest(level, classic, c[0], c[1], c[2], 4, 0.5f, t, PillarLook.Style.CLASSIC,
                    PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
            WishOrbs.showForTest(level, evolved, e[0], e[1], e[2], 4, 0.5f, t, PillarLook.Style.EVOLVED,
                    PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        }
        helper.assertTrue(glyphs(level, classic) == 0 && columnOf(level, classic, PillarPalette.CYAN) == null
                        && showing(level, classic, "minecraft:light_blue_stained_glass") == 0,
                Component.literal("the classic pillar drew the evolved one's pieces"));
        helper.assertTrue(showing(level, classic, "minecraft:glowstone") > 0,
                Component.literal("the classic pillar's helix is missing"));
        helper.assertTrue(coreOf(level, evolved, PillarPalette.CYAN) != null && showing(level, evolved, "minecraft:sea_lantern") == 0,
                Component.literal("the evolved pillar has no bright core of light (or still the solid one)"));
        helper.assertTrue(showing(level, evolved, "minecraft:glowstone") == 0,
                Component.literal("the evolved pillar drew the classic helix"));
        // the reveal follows the pillar it took: the classic summoning circle, or the evolved commit
        double[] co = WishOrbs.release(classic), eo = WishOrbs.release(evolved);
        Reveals.play(level, Reveals.Look.CREATURE, classic, co, new double[]{c[0], c[1], c[2]}, null, ItemStack.EMPTY);
        Reveals.play(level, Reveals.Look.CREATURE, evolved, eo, new double[]{e[0], e[1], e[2]}, null, ItemStack.EMPTY);
        Reveals.tick(level.getServer());
        helper.assertTrue(showing(level, classic, "minecraft:gold_block") > 0 && showing(level, classic, "minecraft:sea_lantern") == 0,
                Component.literal("a classic pillar's reveal was not the classic summoning circle"));
        helper.assertTrue(coreOf(level, evolved, PillarPalette.CYAN) != null,
                Component.literal("an evolved pillar's reveal did not start with the commit"));
        Reveals.cut(classic);
        Reveals.cut(evolved);
        helper.assertTrue(Fx.count(level, Fx.wishTag(classic)) + Fx.count(level, Fx.wishTag(evolved)) == 0,
                Component.literal("a cut reveal left displays"));
        helper.succeed();
    }

    // ---- handoffs and cleanup ------------------------------------------------------------------------------------

    /**
     * Every evolved handoff draws, stays inside its budget, and ends with nothing left; so do the fizzle and the
     * blueprint (built, and dropped).
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void everyHandoffEndsWithNothingLeftAndStaysInBudget(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        double[] orb = at(helper, 2, 4, 2);
        double[] ground = at(helper, 2, 1, 2);
        Reveals.Look[] looks = Reveals.Look.values();
        UUID[] ids = new UUID[looks.length + 3];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = UUID.randomUUID();
        }
        MockPlayerNetwork.afterTest(helper, () -> {
            for (UUID id : ids) {
                Reveals.cut(id);
            }
        });
        for (int i = 0; i < looks.length; i++) {
            WishOrbs.showForTest(level, ids[i], ground[0], ground[1], ground[2], 1, 1f, 0, PillarLook.Style.EVOLVED,
                    PillarLook.Character.APPRENTICE, null, PillarPalette.PLAYERS.get(2));
            double[] from = WishOrbs.release(ids[i]);
            Reveals.play(level, looks[i], ids[i], from, ground, null, new ItemStack(Items.DIAMOND, 3));
        }
        UUID fizzled = ids[looks.length], built = ids[looks.length + 1], dropped = ids[looks.length + 2];
        Reveals.fizzle(level, fizzled, null, ground[0], ground[1], ground[2], PillarPalette.PLAYERS.get(3));
        Object builtKey = new Object(), droppedKey = new Object();
        helper.assertTrue(Reveals.blueprintFor(builtKey, level, built, ground[0], ground[1], ground[2], 3, 2),
                Component.literal("a small build got no blueprint"));
        helper.assertTrue(Reveals.blueprintFor(droppedKey, level, dropped, ground[0] + 4, ground[1], ground[2], 2, 2),
                Component.literal("a second build got no blueprint"));
        helper.assertFalse(Reveals.blueprintFor(new Object(), level, built, ground[0], ground[1], ground[2], 3, 2),
                Component.literal("an edit of a building that had its moment raised a second blueprint"));
        int[] peak = new int[ids.length];
        for (int t = 0; t < Math.max(120, PillarLook.EVENT_TICKS + 4); t++) {
            Reveals.tick(level.getServer());
            for (int i = 0; i < ids.length; i++) {
                peak[i] = Math.max(peak[i], Fx.count(level, Fx.wishTag(ids[i])));
            }
            if (t == PillarLook.BUILD_GRID + 4) {
                helper.assertTrue(Fx.count(level, Fx.wishTag(built)) > 0 && Reveals.blueprintUp(builtKey),
                        Component.literal("the blueprint grid is not up while the build goes up"));
                Reveals.dropDome(droppedKey);
                helper.assertTrue(Fx.count(level, Fx.wishTag(dropped)) == 0, Component.literal("a stopped build left its blueprint"));
                Reveals.shatter(builtKey);
            }
        }
        for (int i = 0; i < ids.length; i++) {
            String what = i < looks.length ? looks[i].name() : i == looks.length ? "fizzle" : "blueprint";
            helper.assertTrue(peak[i] > 0, Component.literal(what + " never drew anything"));
            helper.assertTrue(peak[i] <= PillarLook.MAX_HANDOFF_DISPLAYS,
                    Component.literal(what + " held " + peak[i] + " displays, over the budget"));
            int left = Fx.count(level, Fx.wishTag(ids[i]));
            helper.assertTrue(left == 0, Component.literal(what + " left " + left + " display(s) behind"));
        }
        helper.succeed();
    }

    /**
     * Pop, spin, then give: a stack a give handed over under the evolved pillar is taken back and
     * held, so it is NOT in his inventory while it pops, spins and flies; it lands in the very slot it came from when
     * the handoff reaches his hands. A handoff cut short (a stop, his leaving, a server stop) still gives it, and while
     * it is held a claim check still counts it as his.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void aGivenItemIsHisOnlyWhenItLandsAndACutStillGivesIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        net.minecraft.server.level.ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        child.getInventory().clearContent();
        UUID landed = UUID.randomUUID(), cut = UUID.randomUUID();
        double[] ground = at(helper, 2, 1, 2);
        MockPlayerNetwork.afterTest(helper, () -> {
            Reveals.cut(landed);
            Reveals.cut(cut);
            MockPlayerNetwork.remove(child);
        });
        var server = level.getServer();
        // as SummonWatch does right after the give: the handoff is queued, the stack taken back out and held
        WishOrbs.showForTest(level, landed, ground[0], ground[1], ground[2], 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        ItemStack sword = new ItemStack(Items.GOLDEN_SWORD);
        helper.assertTrue(Reveals.given(landed, child.getUUID(), sword), Component.literal("the give was not taken for a handoff"));
        Reveals.hold(landed, new Reveals.Held(child.getUUID(), sword.copy(), 3, false));
        for (int t = 0; t < PillarLook.ITEM_TICKS; t++) {
            Reveals.tick(server);
            helper.assertTrue(child.getInventory().countItem(Items.GOLDEN_SWORD) == 0,
                    Component.literal("the sword was in his inventory " + t + " ticks into the handoff, before it reached him"));
        }
        helper.assertTrue(Reveals.heldFor(child.getUUID()).stream().anyMatch(st -> st.is(Items.GOLDEN_SWORD)),
                Component.literal("a held sword is not counted as his (a claim check would call the wish a lie)"));
        Reveals.tick(server);
        Reveals.tick(server);
        helper.assertTrue(child.getInventory().getItem(3).is(Items.GOLDEN_SWORD),
                Component.literal("the sword did not land in the slot it came from: " + child.getInventory().getItem(3)));
        helper.assertTrue(Reveals.heldFor(child.getUUID()).isEmpty(), Component.literal("still held after it was given"));
        // cut short half way: still his
        WishOrbs.showForTest(level, cut, ground[0], ground[1], ground[2], 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        helper.assertTrue(Reveals.given(cut, child.getUUID(), new ItemStack(Items.APPLE, 5)),
                Component.literal("the second give was not taken for a handoff"));
        Reveals.hold(cut, new Reveals.Held(child.getUUID(), new ItemStack(Items.APPLE, 5), -1, false));
        for (int t = 0; t < 10; t++) {
            Reveals.tick(server);
        }
        helper.assertTrue(child.getInventory().countItem(Items.APPLE) == 0, Component.literal("the apples arrived early"));
        Reveals.cut(cut);
        helper.assertTrue(child.getInventory().countItem(Items.APPLE) == 5,
                Component.literal("a handoff cut short kept his apples: he has " + child.getInventory().countItem(Items.APPLE)));
        helper.succeed();
    }

    /**
     * A give that comes AFTER the item handoff has popped (a server that ticked the reveal past its pop before the
     * give's take-back ran): it is still taken back and held, the handoff swaps its stand-in for the real thing and
     * shows its name as a title, and the item is his only when it lands. Before this, the late give was refused: the
     * item sat in his slots while a nether star rose with no title.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void aGiveAfterThePopIsStillHeldAndTitled(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        net.minecraft.server.level.ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        child.getInventory().clearContent();
        UUID wish = UUID.randomUUID();
        double[] ground = at(helper, 2, 1, 2);
        MockPlayerNetwork.afterTest(helper, () -> {
            Reveals.cut(wish);
            MockPlayerNetwork.remove(child);
        });
        var server = level.getServer();
        WishOrbs.showForTest(level, wish, ground[0], ground[1], ground[2], 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        // the made item queues its handoff before its give runs
        Reveals.served(wish, child.getUUID(), java.util.List.of("give @p minecraft:golden_sword"));
        for (int t = 0; t < PillarLook.ITEM_POP + 3; t++) {
            Reveals.tick(server);
        }
        ItemStack sword = new ItemStack(Items.GOLDEN_SWORD);
        sword.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Zap Blade"));
        helper.assertTrue(Reveals.given(wish, child.getUUID(), sword),
                Component.literal("a give after the pop was refused: it would sit in his slots before the item landed"));
        Reveals.hold(wish, new Reveals.Held(child.getUUID(), sword.copy(), 3, false));
        for (int t = PillarLook.ITEM_POP + 3; t < PillarLook.ITEM_TICKS; t++) {
            Reveals.tick(server);
            helper.assertTrue(child.getInventory().countItem(Items.GOLDEN_SWORD) == 0,
                    Component.literal("the sword was in his inventory " + t + " ticks into the handoff, before it reached him"));
        }
        String title = Titles.lastSent(child.getUUID());
        helper.assertTrue(title != null && title.toUpperCase(java.util.Locale.ROOT).contains("ZAP BLADE"),
                Component.literal("the late sword's name was not shown as a title: " + title));
        Reveals.tick(server);
        Reveals.tick(server);
        helper.assertTrue(child.getInventory().getItem(3).is(Items.GOLDEN_SWORD),
                Component.literal("the sword did not land in the slot it came from: " + child.getInventory().getItem(3)));
        helper.succeed();
    }

    /**
     * The Apprentice's "no match": where the pillar would have stood, a brief snap in his colour,
     * then the fizzle, and nothing is left.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void anApprenticeNoMatchSnapsThenFizzles(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        net.minecraft.server.level.ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        String tag = Fx.wishTag(null) + "_nomatch";
        MockPlayerNetwork.afterTest(helper, () -> {
            Reveals.cutFor(child.getUUID());
            MockPlayerNetwork.remove(child);
        });
        Reveals.noMatch(child);
        var server = level.getServer();
        int peak = 0;
        for (int t = 0; t < PillarLook.NO_MATCH_LEAD + PillarLook.FIZZLE_TICKS + 3; t++) {
            Reveals.tick(server);
            int n = 0;
            for (Entity e : level.getAllEntities()) {
                if (Fx.has(e, tag) && e.isAlive()) {
                    n++;
                }
            }
            peak = Math.max(peak, n);
        }
        helper.assertTrue(peak >= 2, Component.literal("no snap was seen for a no-match: peak " + peak + " displays"));
        helper.assertTrue(Fx.count(level, tag) == 0, Component.literal("the no-match fizzle left displays"));
        helper.succeed();
    }

    /**
     * The event handoff plays where the event begins, and what plays there is the event's build-up:
     * an event staged for the wisher reports its origin and family, is held at its first tick, the
     * bolt fires and the build-up gathers and holds THERE (not over the pillar), and the event is let out at its pulse,
     * no sooner; nothing is left.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 300)
    public static void anEventsBuildUpPlaysWhereTheEventBeginsAndLetsItOutAtThePulse(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        net.minecraft.server.level.ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        UUID wish = UUID.randomUUID();
        double[] ground = at(helper, 2, 1, 2);
        String id = "gt_buildup_" + wish.toString().substring(0, 8);
        MockPlayerNetwork.afterTest(helper, () -> {
            Reveals.cut(wish);
            com.moddingfromamod.event.EventDirector.endForTest(level.getServer(), id);
            MockPlayerNetwork.remove(child);
        });
        var server = level.getServer();
        WishOrbs.showForTest(level, wish, ground[0], ground[1], ground[2], 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, child.getUUID(), PillarPalette.CYAN);
        Reveals.play(level, Reveals.Look.EVENT, wish, WishOrbs.release(wish), ground, child, ItemStack.EMPTY);
        for (int t = 0; t < PillarLook.COMMIT_TICKS + 2; t++) {
            Reveals.tick(server);
        }
        // the event is staged now, 20 blocks off on the ground (a crack 12 across), as a served wish's command does
        var e = com.moddingfromamod.event.EventDirector.start(level, id, child.getGameProfile().name(),
                com.moddingfromamod.event.EventScale.MEDIUM, com.moddingfromamod.event.EventGuard.Policy.INTO_OPEN, true,
                (w, age) -> true);
        double ox = ground[0] + 20, oy = ground[1], oz = ground[2];
        var origin = com.moddingfromamod.event.EventOrigin.flat(ox, oy, oz, 12, null);
        e.origin(origin);
        EventCue.staged(level, child, e);
        helper.assertTrue(e.held(System.currentTimeMillis()), Component.literal("an event staged for a waiting handoff was not held"));
        int there = 0, atOrigin = 0;
        boolean released = false;
        for (int t = 0; t < PillarLook.EVENT_TICKS; t++) {
            Reveals.tick(server);
            int n = 0;
            for (Entity d : level.getAllEntities()) {
                if (Fx.has(d, Fx.wishTag(wish)) && d instanceof Display.BlockDisplay && d.isAlive()
                        && Math.abs(d.getX() - ox) < 0.01 && Math.abs(d.getZ() - oz) < 0.01) {
                    n++;
                }
            }
            atOrigin = Math.max(atOrigin, n);
            if (!released && n > 0) {
                there++;
            }
            if (!released && !e.held(System.currentTimeMillis())) {
                released = true;
                helper.assertTrue(there >= BuildUp.PULSE, Component.literal("the event was let out after its build-up "
                        + "had played " + there + " ticks at its origin, before the pulse (" + BuildUp.PULSE + ")"));
            }
        }
        helper.assertTrue(atOrigin >= BuildUp.displays(origin, 1),
                Component.literal("the build-up's rings and core were not at the event's origin: at most " + atOrigin
                        + " displays there"));
        helper.assertTrue(released, Component.literal("the build-up never let the event out"));
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0, Component.literal("the event handoff left displays"));
        helper.succeed();
    }

    /**
     * An event staged with no pillar up (a schedule, a grown-up's {@code /moddyevent stage}) gets the same build-up
     * where it begins, without the bolt: a plain event, for the player it was staged for, is held, a ring closes in at
     * his feet, and the event is let out at its pulse; nothing is left.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 300)
    public static void anEventStagedWithNoPillarGetsItsBuildUpAloneAndIsLetOutAtThePulse(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        net.minecraft.server.level.ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        BlockPos spot = helper.absolutePos(new BlockPos(2, 0, 2));
        child.snapTo(spot.getX() + 0.5, spot.getY() + 1, spot.getZ() + 0.5, 0f, 0f);
        var server = level.getServer();
        var parsed = com.moddingfromamod.event.design.EventDesign.parse(
                "{\"name\":\"gt_alone\",\"motion\":\"none\",\"size\":\"little\",\"seconds\":5}");
        helper.assertTrue(parsed.ok(), Component.literal("the test's design: " + parsed.errors()));
        var r = com.moddingfromamod.event.design.EventBuild.stage(level, parsed.design(), spot, 0f, child,
                child.getGameProfile().name(), 0);
        helper.assertTrue(r.ok(), Component.literal("not staged: " + r.error()));
        MockPlayerNetwork.afterTest(helper, () -> {
            com.moddingfromamod.event.EventDirector.endForTest(server, r.id());
            MockPlayerNetwork.remove(child);
        });
        var e = com.moddingfromamod.event.EventDirector.get(server, r.id());
        helper.assertTrue(e != null && e.origin() != null && e.origin().atFeet(),
                Component.literal("a plain event reported no build-up at his feet"));
        helper.assertTrue(e.held(System.currentTimeMillis()), Component.literal("an event staged with no pillar was not held"));
        String tag = Reveals.aloneTag(e);
        int there = 0, atFeet = 0;
        boolean released = false;
        for (int t = 0; t < BuildUp.END + 4; t++) {
            Reveals.tick(server);
            int n = 0;
            for (Entity d : level.getAllEntities()) {
                if (Fx.has(d, tag) && d instanceof Display.BlockDisplay && d.isAlive()
                        && Math.abs(d.getX() - child.getX()) < 0.01 && Math.abs(d.getZ() - child.getZ()) < 0.01) {
                    n++;
                }
            }
            atFeet = Math.max(atFeet, n);
            if (!released && n > 0) {
                there++;
            }
            if (!released && !e.held(System.currentTimeMillis())) {
                released = true;
                helper.assertTrue(there >= BuildUp.PULSE, Component.literal("let out after " + there
                        + " ticks of its build-up, before the pulse (" + BuildUp.PULSE + ")"));
            }
        }
        helper.assertTrue(atFeet >= 2 * BuildUp.MIN_RING && atFeet <= BuildUp.FLAT_PANES,
                Component.literal("the rings at his feet had " + atFeet + " panes"));
        helper.assertTrue(released, Component.literal("the build-up never let the event out"));
        helper.assertTrue(Fx.count(level, tag) == 0, Component.literal("the build-up left displays"));
        helper.succeed();
    }

    /**
     * An item pops out whole: a mod item with its own data, and a stack of 64 shown as one item with its count, then
     * nothing is left.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void anItemWithItsDataAndAStackOf64PopOutWhole(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID wish = UUID.randomUUID();
        double[] ground = at(helper, 2, 1, 2);
        MockPlayerNetwork.afterTest(helper, () -> Reveals.cut(wish));
        ItemStack rockets = new ItemStack(Items.FIREWORK_ROCKET, 64);
        CompoundTag data = new CompoundTag();
        data.putString("mod_item_power", "6");
        rockets.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.of(data));
        WishOrbs.showForTest(level, wish, ground[0], ground[1], ground[2], 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        Reveals.play(level, Reveals.Look.ITEM, wish, WishOrbs.release(wish), ground, null, rockets);
        boolean sawItem = false, sawCount = false, sawData = false, sawGlint = false;
        for (int t = 0; t <= PillarLook.ITEM_TICKS + 2; t++) {
            Reveals.tick(level.getServer());
            for (Entity e : level.getAllEntities()) {
                if (!Fx.has(e, Fx.wishTag(wish)) || !e.isAlive()) {
                    continue;
                }
                if (e instanceof Display.ItemDisplay) {
                    sawItem = true;
                    String item = String.valueOf(com.moddingfromamod.compat.EntityNbt.save(e).get("item"));
                    sawData |= item.contains("mod_item_power");
                    sawGlint |= item.contains("enchantment_glint_override");
                    sawCount |= item.contains("64");
                }
            }
        }
        helper.assertTrue(sawItem, Component.literal("the item never popped out"));
        helper.assertTrue(sawData, Component.literal("the popped item lost its own data"));
        helper.assertTrue(sawGlint, Component.literal("the popped item has no glint"));
        helper.assertTrue(sawCount, Component.literal("a stack of 64 did not pop out as 64"));
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0, Component.literal("the item handoff left displays"));
        helper.succeed();
    }

    /**
     * A wisher who leaves takes everything of theirs: their pillar comes down and stays down while they are away,
     * a handoff flying to them ends; a cancelled wish's pillar and handoff go at once; and a wish display or a hidden
     * mob that comes back from disk is refused or shown.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void leavingCancellingAndAChunkReloadLeaveNothingBehind(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID owner = UUID.randomUUID(), pinned = UUID.randomUUID(), handing = UUID.randomUUID(), cancelled = UUID.randomUUID();
        double[] c = at(helper, 2, 1, 2);
        MockPlayerNetwork.afterTest(helper, () -> {
            WishOrbs.back(owner);
            WishOrbs.drop(pinned);
            WishOrbs.drop(cancelled);
            Reveals.cut(handing);
            Reveals.cut(cancelled);
        });
        long now = level.getServer().getTickCount() + 10_000L;
        WishOrbs.pinServed(level, pinned, c[0], c[1], c[2], 3, 1f, PillarPalette.PLAYERS.get(4), false, owner);
        WishOrbs.tick(level.getServer(), List.of(), now);
        helper.assertTrue(Fx.count(level, Fx.wishTag(pinned)) > 0, Component.literal("the pinned pillar never stood"));
        // (stood after the pass: a pass takes down a test pillar with no run or pin behind it)
        WishOrbs.showForTest(level, handing, c[0] + 3, c[1], c[2], 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, owner, PillarPalette.PLAYERS.get(4));
        Reveals.play(level, Reveals.Look.ITEM, handing, WishOrbs.release(handing), c, null, new ItemStack(Items.APPLE));
        Reveals.tick(level.getServer());
        helper.assertTrue(Fx.count(level, Fx.wishTag(handing)) > 0, Component.literal("the handoff never started"));
        WishOrbs.leave(owner);
        helper.assertTrue(Fx.count(level, Fx.wishTag(pinned)) == 0, Component.literal("a leaver's pillar stayed up"));
        helper.assertTrue(Fx.count(level, Fx.wishTag(handing)) == 0, Component.literal("a handoff flying to a leaver kept going"));
        WishOrbs.tick(level.getServer(), List.of(), now + 2);
        helper.assertTrue(Fx.count(level, Fx.wishTag(pinned)) == 0, Component.literal("a leaver's pillar came back while they were away"));
        WishOrbs.back(owner);
        WishOrbs.tick(level.getServer(), List.of(), now + 4);
        helper.assertTrue(Fx.count(level, Fx.wishTag(pinned)) > 0, Component.literal("the pillar did not come back with its wisher"));

        // a cancel: the served wish's pillar dropped and its handoff cut, at once
        WishOrbs.showForTest(level, cancelled, c[0], c[1], c[2] + 3, 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.MAGICIAN, null, PillarPalette.CYAN);
        Reveals.play(level, Reveals.Look.EVENT, cancelled, WishOrbs.release(cancelled), c, null, ItemStack.EMPTY);
        Reveals.tick(level.getServer());
        WishOrbs.drop(cancelled);
        Reveals.cut(cancelled);
        helper.assertTrue(Fx.count(level, Fx.wishTag(cancelled)) == 0, Component.literal("a cancelled wish left its light behind"));

        // back from disk: a wish display is refused, a mob saved hidden mid-assembly is shown
        Entity stale = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(net.minecraft.resources.Identifier.parse("minecraft:text_display")).orElseThrow()
                .create(level, EntitySpawnReason.COMMAND);
        Entity golem = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(net.minecraft.resources.Identifier.parse("minecraft:snow_golem")).orElseThrow()
                .create(level, EntitySpawnReason.COMMAND);
        helper.assertTrue(stale != null && golem instanceof Mob, Component.literal("could not make the stand-ins"));
        stale.snapTo(c[0], c[1] + 9, c[2], 0f, 0f);
        stale.addTag(Fx.TAG);
        golem.snapTo(c[0], c[1], c[2], 0f, 0f);
        golem.addTag(SummonWatch.HIDDEN_TAG);
        golem.setInvisible(true);
        ((Mob) golem).setNoAi(true);
        level.addLegacyChunkEntities(java.util.stream.Stream.of(stale, golem));
        helper.assertTrue(level.getEntity(stale.getUUID()) == null,
                Component.literal("a wish display came back from disk and was let in"));
        helper.assertTrue(!golem.isInvisible() && !((Mob) golem).isNoAi() && !Fx.has(golem, SummonWatch.HIDDEN_TAG),
                Component.literal("a mob saved while it waited for its assembly came back still hidden"));
        golem.discard();
        helper.succeed();
    }

    // ---- a summoned vanilla mob --------------------------------------------------------------------------------

    /**
     * A vanilla mob a wish summons gets the plain handoff, the same for every kind: it is hidden as it arrives, the
     * pillar's shards orbit and close in, and the real mob is shown at the lock with its own AI. A snow golem, which
     * once had a hand-written recipe of snow blocks and a pumpkin, gets no parts at all: there is no special case for
     * any mob. Nothing of the handoff is left, and the mob is never left hidden.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void aSummonedMobGetsThePlainShardsThenTheRealOneTakesOver(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        UUID owner = UUID.randomUUID(), wish = UUID.randomUUID();
        double[] c = at(helper, 3, 1, 3);
        Entity[] golem = new Entity[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            SummonWatch.disarm(wish);
            WishOrbs.drop(wish);
            Reveals.cut(wish);
            if (golem[0] != null) {
                golem[0].discard();
            }
        });
        if (!PillarLook.evolved()) {
            helper.succeed();      // a server running the classic pillar: nothing is hidden or assembled (by design)
            return;
        }
        WishOrbs.pinServed(level, wish, c[0], c[1], c[2], 3, 1f, PillarPalette.PLAYERS.get(2), false, owner);
        WishOrbs.tick(level.getServer(), List.of(), level.getServer().getTickCount() + 20_000L);
        SummonWatch.arm(wish, owner, level, c[0], c[1], c[2], List.of("summon minecraft:snow_golem ~ ~ ~"));
        // what the make's run_command does: a fresh snow golem joins the world at the spot
        golem[0] = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(net.minecraft.resources.Identifier.parse("minecraft:snow_golem")).orElseThrow()
                .create(level, EntitySpawnReason.COMMAND);
        helper.assertTrue(golem[0] instanceof Mob, Component.literal("no snow golem"));
        golem[0].snapTo(c[0], c[1], c[2], 0f, 0f);
        level.addFreshEntity(golem[0]);
        helper.assertTrue(SummonWatch.hidden(golem[0]) && ((Mob) golem[0]).isNoAi(),
                Component.literal("the summoned golem was not hidden for its assembly"));
        // its own first tick recomputes invisibility from its effects: it must stay hidden through it (filmed: it did not)
        golem[0].tick();
        helper.assertTrue(SummonWatch.hidden(golem[0]),
                Component.literal("the golem showed itself on its own first tick, in the middle of its parts"));
        int snow = 0, pumpkin = 0, peak = 0;
        boolean hiddenUntilLock = true;
        for (int t = 0; t <= PillarLook.CREATURE_TICKS + 4; t++) {
            Reveals.tick(level.getServer());
            snow = Math.max(snow, showing(level, wish, "minecraft:snow_block"));
            pumpkin = Math.max(pumpkin, showing(level, wish, "minecraft:carved_pumpkin"));
            peak = Math.max(peak, Fx.count(level, Fx.wishTag(wish)));
            if (t < PillarLook.CREATURE_LOCK - 1 && !SummonWatch.hidden(golem[0])) {
                hiddenUntilLock = false;
            }
        }
        helper.assertTrue(hiddenUntilLock, Component.literal("the real golem showed before its parts locked"));
        helper.assertTrue(snow == 0 && pumpkin == 0,
                Component.literal("a summoned mob was built from a hand-written recipe: " + snow + " snow blocks and "
                        + pumpkin + " pumpkins"));
        helper.assertTrue(peak > 0, Component.literal("the summoned mob had no handoff at all"));
        helper.assertTrue(peak <= PillarLook.MAX_HANDOFF_DISPLAYS, Component.literal("over the budget: " + peak));
        helper.assertTrue(!golem[0].isInvisible() && !((Mob) golem[0]).isNoAi() && !SummonWatch.hidden(golem[0])
                        && !((Mob) golem[0]).hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY),
                Component.literal("the real snow golem did not take over with its own AI"));
        golem[0].tick();
        helper.assertTrue(!golem[0].isInvisible(), Component.literal("the shown golem hid again on its next tick"));
        helper.assertTrue(golem[0].isAlive(), Component.literal("the real golem is gone"));
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0, Component.literal("the creature handoff left displays"));
        helper.succeed();
    }

    /**
     * The same, end to end through a served wish (a watch button, a staged film wish): its plan's
     * {@code summon minecraft:snow_golem} runs at the reveal's climax, the golem is hidden as it arrives, the handoff's
     * shards orbit with no parts of any recipe, and it is shown at the lock with its AI. Nothing of the handoff is left.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 400)
    public static void aServedSummonedMobGetsThePlainShardsThenTakesOver(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();      // the classic pillar hides and assembles nothing (by design)
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        net.minecraft.server.level.ServerPlayer child = MockPlayerNetwork.inLevel(helper);
        BlockPos here = helper.absolutePos(new BlockPos(1, 2, 1));
        child.connection.teleport(here.getX() + 0.5, here.getY(), here.getZ() + 0.5, 0f, 0f);
        BlockPos spot = helper.absolutePos(new BlockPos(5, 2, 5));
        com.moddingfromamod.wish.Wish w = com.moddingfromamod.wish.Wish.create("snow golems",
                com.moddingfromamod.wish.WishSource.PRESET, System.currentTimeMillis(), child.getUUID(),
                child.getGameProfile().name(), level.dimension().identifier().toString(),
                child.getX(), child.getY(), child.getZ());
        Mob[] golem = new Mob[1];
        boolean[] sawHidden = new boolean[1], sawShards = new boolean[1], sawRecipe = new boolean[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            if (golem[0] != null) {
                golem[0].discard();
            }
            WishOrbs.drop(w.id());
            Reveals.cut(w.id());
            MockPlayerNetwork.remove(child);
        });
        com.moddingfromamod.wish.ServedFanfare.stageNext(child.getUUID(), spot, false);
        com.moddingfromamod.wish.WishExecutor.submit(child, w,
                new com.moddingfromamod.wish.CommandPlan(List.of("summon minecraft:snow_golem ~ ~ ~"), "Brr!", 1));
        // what lives a few ticks is watched on every tick
        helper.onEachTick(() -> {
            for (Mob m : level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(spot).inflate(4))) {
                if ("minecraft:snow_golem".equals(Fx.typeId(m))) {
                    golem[0] = m;
                    sawHidden[0] |= SummonWatch.hidden(m);
                }
            }
            sawShards[0] |= Fx.count(level, Fx.wishTag(w.id())) > 0;
            sawRecipe[0] |= showing(level, w.id(), "minecraft:carved_pumpkin") > 0
                    || showing(level, w.id(), "minecraft:snow_block") > 0;
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(golem[0] != null && sawShards[0] && !SummonWatch.hidden(golem[0])
                                && Fx.count(level, Fx.wishTag(w.id())) == 0,
                        Component.literal("the served snow golem never had its handoff and was shown: golem "
                                + (golem[0] != null) + ", shards " + sawShards[0] + ", displays "
                                + Fx.count(level, Fx.wishTag(w.id())))))
                .thenExecute(() -> {
                    helper.assertTrue(!sawRecipe[0], Component.literal("the served golem was built from a recipe"));
                    helper.assertTrue(sawHidden[0], Component.literal("the served golem was never hidden for its assembly"));
                    helper.assertTrue(!golem[0].isNoAi() && !golem[0].isInvisible() && golem[0].isAlive(),
                            Component.literal("the served golem did not take over with its own AI"));
                })
                .thenSucceed();
    }
}
