package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import com.moddingfromamod.runtime.CreatureSculpt;
import org.junit.jupiter.api.Test;

/**
 * Gate A: <b>a rig that hangs only a few bones of a larger shape gets the carrier the whole shape gets.</b>
 *
 * <p>A creature drawn by other means needs only a few bones to animate: one box per moving part.
 * {@link DisplayRig#spawn(net.minecraft.server.level.ServerLevel, net.minecraft.world.phys.Vec3, float,
 * List, List, double, String, CarrierPool.Move)} hangs those bones and decides the carrier (the mob that
 * walks, collides and is hit), its size and its seat from the shape. Before it, the carrier was fitted
 * to whatever was hung, so a creature reduced to a few small bones was given a carrier for a creature
 * of that size: a frog for a llama, which then did not walk with it.
 *
 * <p>Here, every starter creature is reduced to a skeleton (one small cube at the middle of each part
 * that has no parent) and asked, through the same pure decision a spawn makes
 * ({@link DisplayRig#shaped}, {@link DisplayRig#planFor}), for its carrier both ways.
 */
class RigShapeCarrierTest {

    static final String[] STARTERS = {"sheep", "trex", "wolf", "pet_dragon", "cat", "chicken", "frog",
            "turtle", "snail", "fire_imp"};

    /** Half a bone's edge, in sculpt units: a skeleton bone is a 2x2x2 cube. */
    static final float BONE = 1f;

    record Starter(String name, List<CreatureSculpt.Part> shape, double scale) {
    }

    static Starter starter(String name) throws Exception {
        String sculpt = resource("/starter-library/species/" + name + "/sculpt.json");
        double scale = JsonParser.parseString(resource("/starter-library/species/" + name + "/species.json"))
                .getAsJsonObject().get("scale").getAsDouble();
        return new Starter(name, CreatureSculpt.parseParts(
                JsonParser.parseString(sculpt).getAsJsonObject().getAsJsonArray("parts")), scale);
    }

    /** One small cube at the middle of each root part: what a few bones to animate look like. */
    static List<CreatureSculpt.Part> skeleton(List<CreatureSculpt.Part> shape) {
        List<CreatureSculpt.Part> out = new ArrayList<>();
        for (CreatureSculpt.Part p : shape) {
            if (p.parent() != null && !p.parent().isBlank()) {
                continue;
            }
            float[] c = centre(p);
            out.add(new CreatureSculpt.Part(p.name(), null, p.pivot(),
                    new float[]{c[0] - BONE, c[1] - BONE, c[2] - BONE},
                    new float[]{c[0] + BONE, c[1] + BONE, c[2] + BONE}, p.colour()));
        }
        return out;
    }

    static float[] centre(CreatureSculpt.Part p) {
        return new float[]{(p.from()[0] + p.to()[0]) / 2f, (p.from()[1] + p.to()[1]) / 2f,
                (p.from()[2] + p.to()[2]) / 2f};
    }

    /** The carrier a spawn would choose for these lists, on land, for a creature with no instincts. */
    static DisplayRig.Planned carrier(List<CreatureSculpt.Part> rig, List<CreatureSculpt.Part> shape,
                                      double scale, CarrierPool.Move move) {
        DisplayRig.Shaped shaped = DisplayRig.shaped(rig, shape);
        return DisplayRig.planFor(RigFit.atoms(shaped.shapeGroups(), scale), CarrierPool.candidates(), move,
                false, false, false, false, false);
    }

    @Test
    void aSkeletonOfTheShapeGetsTheShapesCarrierAndMovement() throws Exception {
        List<String> differsAlone = new ArrayList<>();
        for (String name : STARTERS) {
            Starter s = starter(name);
            List<CreatureSculpt.Part> bones = skeleton(s.shape());
            assertTrue(bones.size() < s.shape().size(), name + ": the skeleton is smaller than the shape");

            // The movement class is the SHAPE's: the caller asks CarrierPool of the shape.
            CarrierPool.Move move = CarrierPool.movementOf(null, s.shape(), name);

            DisplayRig.Planned full = carrier(s.shape(), s.shape(), s.scale(), move);
            DisplayRig.Planned reduced = carrier(bones, s.shape(), s.scale(), move);
            assertNotNull(full.hits(), name + ": the shape has a carrier");
            assertNotNull(reduced.hits(), name + ": the skeleton has a carrier");
            assertEquals(full.hits().core().id(), reduced.hits().core().id(), name + ": same carrier");
            assertEquals(full.hits().core().scale(), reduced.hits().core().scale(), 1e-9,
                    name + ": same carrier size");
            assertEquals(full.hits().proxies().size(), reduced.hits().proxies().size(), name + ": same proxies");

            // and what the skeleton alone would have got, the defect this replaces
            DisplayRig.Planned alone = carrier(bones, bones, s.scale(), move);
            if (alone.hits() == null || !alone.hits().core().id().equals(full.hits().core().id())
                    || Math.abs(alone.hits().core().scale() - full.hits().core().scale()) > 1e-6) {
                differsAlone.add(name);
            }
        }
        // the control: the skeleton on its own is fitted a different carrier, so the test can fail
        assertTrue(differsAlone.size() >= STARTERS.length / 2,
                "a skeleton on its own should usually be fitted another carrier; differed: " + differsAlone);
    }

    @Test
    void theBonesStandWhereTheShapesOwnPartsStand() throws Exception {
        for (String name : STARTERS) {
            Starter s = starter(name);
            List<CreatureSculpt.Part> bones = skeleton(s.shape());
            Map<String, float[]> shapeCentres = new HashMap<>();
            for (CreatureSculpt.Part p : RigFit.intoRigSpace(s.shape())) {
                shapeCentres.put(p.name(), centre(p));
            }
            for (CreatureSculpt.Part b : RigFit.intoRigSpace(bones, s.shape())) {
                float[] want = shapeCentres.get(b.name());
                float[] got = centre(b);
                for (int i = 0; i < 3; i++) {
                    assertEquals(want[i], got[i], 1e-4, name + "." + b.name() + " axis " + i
                            + ": a bone is slid by the shape's middle, not its own");
                }
            }
        }
    }

    @Test
    void theOldSpawnIsTheShapeOfItsOwnParts() throws Exception {
        Starter s = starter("trex");
        // the same list, or none, is the old path exactly: one set of groups for both
        DisplayRig.Shaped same = DisplayRig.shaped(s.shape(), s.shape());
        assertTrue(same.groups() == same.shapeGroups());
        DisplayRig.Shaped none = DisplayRig.shaped(s.shape(), null);
        assertTrue(none.groups() == none.shapeGroups());
        List<CreatureSculpt.Part> a = RigFit.intoRigSpace(s.shape(), s.shape());
        List<CreatureSculpt.Part> b = RigFit.intoRigSpace(s.shape());
        assertEquals(b.size(), a.size());
        for (int i = 0; i < a.size(); i++) {
            assertEquals(centre(b.get(i))[0], centre(a.get(i))[0], 0f);
            assertEquals(centre(b.get(i))[2], centre(a.get(i))[2], 0f);
        }
    }

    /**
     * The movement class is read from the shape by the caller, because a skeleton's bone names can
     * miss what makes a creature swim: a fish whose fins were folded into its body bone.
     */
    @Test
    void movementIsTheShapesNotTheSkeletons() {
        List<CreatureSculpt.Part> fish = List.of(
                part("body", -4, 2, -8, 4, 8, 8),
                part("finL", 4, 4, -2, 8, 5, 2),
                part("finR", -8, 4, -2, -4, 5, 2),
                part("tail", -1, 3, 8, 1, 7, 14));
        List<CreatureSculpt.Part> bones = List.of(
                part("body", -1, 4, -1, 1, 6, 1),
                part("tail", -1, 4, 10, 1, 6, 12));
        CarrierPool.Move move = CarrierPool.movementOf(null, fish, null);
        assertEquals(CarrierPool.Move.SWIM, move);
        assertNotEquals(move, CarrierPool.movementOf(null, bones, null), "the control: bones alone walk");
        DisplayRig.Planned full = carrier(fish, fish, 1.0, move);
        DisplayRig.Planned reduced = carrier(bones, fish, 1.0, move);
        assertNotNull(full.hits());
        assertEquals(full.hits().core().id(), reduced.hits().core().id());
        assertTrue(CarrierPool.allowed(CarrierPool.Move.SWIM, false).contains(reduced.hits().core().id()),
                "a swimmer's carrier: " + reduced.hits().core().id());
    }

    /**
     * <b>A shape over the 64-part drawing budget is fitted whole.</b> Large fitted shapes run to hundreds of
     * boxes, and the parser a drawn sculpt goes through keeps the first 64. Here the first 70 boxes are
     * small scales on the head, and the body, neck, legs and tail come after them: cut at 64, the shape is
     * a cluster of scales in the air and is fitted that carrier; read whole, it is a long four-legged body.
     */
    @Test
    void aShapeOverTheDrawingBudgetIsFittedWhole() {
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        arr.add(box("head", null, -4, 18, -26, 4, 26, -18));
        for (int i = 0; i < 70; i++) {
            float x = -4 + (i % 8);
            float y = 26 + (i / 8) % 2;
            float z = -26 + (i / 16);
            arr.add(box("scale" + i, "head", x, y, z, x + 1, y + 1, z + 1));
        }
        arr.add(box("neck", null, -3, 14, -20, 3, 22, -12));
        arr.add(box("body", null, -8, 8, -14, 8, 20, 22));
        arr.add(box("legFL", null, -8, 0, -12, -3, 8, -7));
        arr.add(box("legFR", null, 3, 0, -12, 8, 8, -7));
        arr.add(box("legBL", null, -8, 0, 15, -3, 8, 20));
        arr.add(box("legBR", null, 3, 0, 15, 8, 8, 20));
        arr.add(box("tail", null, -2, 12, 22, 2, 16, 40));

        List<CreatureSculpt.Part> capped = CreatureSculpt.parseParts(arr);
        List<CreatureSculpt.Part> whole = CreatureSculpt.parseShapeParts(arr);
        assertEquals(CreatureSculpt.MAX_PARTS, capped.size(), "the drawing parser keeps 64");
        assertEquals(arr.size(), whole.size(), "the shape parser keeps every box");
        assertEquals(capped.stream().map(CreatureSculpt.Part::name).toList(),
                whole.subList(0, capped.size()).stream().map(CreatureSculpt.Part::name).toList(),
                "the same parse, in the same order, for the boxes both keep");
        List<CreatureSculpt.Part> bones = skeleton(whole);
        CarrierPool.Move move = CarrierPool.movementOf(null, whole, null);

        DisplayRig.Planned right = carrier(whole, whole, 1.0, move);
        DisplayRig.Planned cut = carrier(bones, capped, 1.0, move);
        DisplayRig.Planned reduced = carrier(bones, whole, 1.0, move);
        assertNotNull(right.hits());
        assertNotNull(reduced.hits());
        // the control: cut at 64, the carrier is another one
        assertTrue(cut.hits() == null || !cut.hits().core().id().equals(right.hits().core().id())
                        || Math.abs(cut.hits().core().scale() - right.hits().core().scale()) > 1e-6,
                "the capped shape got the whole shape's carrier, so this test proves nothing: "
                        + right.hits().core());
        assertEquals(right.hits().core().id(), reduced.hits().core().id(), "the bones get the whole shape's carrier");
        assertEquals(right.hits().core().scale(), reduced.hits().core().scale(), 1e-9);
    }

    static com.google.gson.JsonObject box(String name, String parent,
                                          float x0, float y0, float z0, float x1, float y1, float z1) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("name", name);
        if (parent != null) {
            o.addProperty("parent", parent);
        }
        com.google.gson.JsonArray from = new com.google.gson.JsonArray();
        from.add(x0);
        from.add(y0);
        from.add(z0);
        com.google.gson.JsonArray to = new com.google.gson.JsonArray();
        to.add(x1);
        to.add(y1);
        to.add(z1);
        o.add("from", from);
        o.add("to", to);
        o.addProperty("colour", "green");
        return o;
    }

    static CreatureSculpt.Part part(String name, float x0, float y0, float z0, float x1, float y1, float z1) {
        return new CreatureSculpt.Part(name, null, new float[]{0, 0, 0}, new float[]{x0, y0, z0},
                new float[]{x1, y1, z1}, 0x888888);
    }

    static String resource(String path) throws Exception {
        try (InputStream in = RigShapeCarrierTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
