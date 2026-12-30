package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.runtime.SculptSpec;
import com.moddingfromamod.species.DetailedCreatures;
import com.moddingfromamod.species.DetailedSculpt;
import org.junit.jupiter.api.Test;

/**
 * Gate A: <b>a detailed creature whose maker hangs six bones of a large shape gets the carrier the shape gives.</b>
 *
 * <p>A {@link DetailedCreatures} maker that draws its creature by other means answers with a few bones as
 * {@code parts} and the whole shape as {@link DetailedSculpt#FULL_SHAPE}. Here the answer goes the way the core
 * takes it: merged into the call ({@link DetailedSculpt#merged}, what {@code DetailedSculptRun} does with a made
 * answer), saved as the creature's {@code sculpt.json} ({@link SculptSpec#editable}), read back past the 64-part cap
 * ({@link CreatureSculpt#parseShapeParts}, what {@code ModelRepository.drawnShape} reads), and its carrier asked through
 * the same pure decision a spawn and a reload make ({@link DisplayRig#shaped}, {@link DisplayRig#planFor}).
 */
class DetailedShapeCarrierTest {

    /** A big creature, so six small bones alone would be fitted a much smaller carrier. */
    static final double SCALE = 3.0;

    /** The trex starter, each part cut into eight: a shape far over the 64 parts a rig hangs. */
    static List<CreatureSculpt.Part> bigShape() throws Exception {
        List<CreatureSculpt.Part> trex = RigShapeCarrierTest.starter("trex").shape();
        List<CreatureSculpt.Part> out = new ArrayList<>();
        for (CreatureSculpt.Part p : trex) {
            float[] lo = p.from();
            float[] hi = p.to();
            float[] mid = {(lo[0] + hi[0]) / 2f, (lo[1] + hi[1]) / 2f, (lo[2] + hi[2]) / 2f};
            int i = 0;
            for (int x = 0; x < 2; x++) {
                for (int y = 0; y < 2; y++) {
                    for (int z = 0; z < 2; z++) {
                        out.add(new CreatureSculpt.Part(p.name() + "_" + (i++), null, p.pivot(),
                                new float[]{x == 0 ? lo[0] : mid[0], y == 0 ? lo[1] : mid[1], z == 0 ? lo[2] : mid[2]},
                                new float[]{x == 0 ? mid[0] : hi[0], y == 0 ? mid[1] : hi[1], z == 0 ? mid[2] : hi[2]},
                                p.colour()));
                    }
                }
            }
        }
        return out;
    }

    static JsonArray json(List<CreatureSculpt.Part> parts) {
        JsonArray a = new JsonArray();
        for (CreatureSculpt.Part p : parts) {
            JsonObject o = new JsonObject();
            o.addProperty("name", p.name());
            o.add("from", vec(p.from()));
            o.add("to", vec(p.to()));
            o.addProperty("colour", String.format("#%06X", p.colour() & 0xFFFFFF));
            a.add(o);
        }
        return a;
    }

    static JsonArray vec(float[] v) {
        JsonArray a = new JsonArray();
        for (float f : v) {
            a.add(f);
        }
        return a;
    }

    @Test
    void sixBonesOfALargeShapeGetTheShapesCarrier() throws Exception {
        // as the maker's JSON reads (a half too thin to draw is dropped, as for any part)
        List<CreatureSculpt.Part> shape = CreatureSculpt.parseShapeParts(json(bigShape()));
        assertTrue(shape.size() > CreatureSculpt.MAX_PARTS, "the shape is over the rig's cap: " + shape.size());
        List<CreatureSculpt.Part> bones = RigShapeCarrierTest.skeleton(RigShapeCarrierTest.starter("trex").shape());
        assertTrue(bones.size() >= 6, "trex has six root parts to make bones of");
        bones = List.copyOf(bones.subList(0, 6));

        // THE MAKER'S ANSWER: six bones as parts, the whole shape beside them
        JsonObject answer = new JsonObject();
        answer.add("parts", json(bones));
        answer.add(DetailedSculpt.FULL_SHAPE, json(shape));
        DetailedCreatures.Answer made = DetailedCreatures.Answer.made(answer);
        JsonObject call = JsonParser.parseString("{\"id\":\"big_rex\",\"name\":\"Big Rex\",\"quality\":\"high\","
                + "\"parts\":[{\"name\":\"body\",\"from\":[0,0,0],\"to\":[8,8,8]}]}").getAsJsonObject();
        JsonObject args = DetailedSculpt.merged(call, made.shape().orElseThrow());

        // built from the six bones; the shape travels with them and is saved in sculpt.json
        assertEquals(6, CreatureSculpt.parseParts(args.getAsJsonArray("parts")).size());
        JsonObject saved = JsonParser.parseString(SculptSpec.editable(args, "big_rex")).getAsJsonObject();
        assertTrue(saved.has(DetailedSculpt.FULL_SHAPE), "the shape is saved, so a reload has it");
        List<CreatureSculpt.Part> reread = CreatureSculpt.parseShapeParts(saved.getAsJsonArray(DetailedSculpt.FULL_SHAPE));
        assertEquals(shape.size(), reread.size(), "the shape is read back whole, past the 64-part cap");
        assertEquals(CreatureSculpt.MAX_PARTS,
                CreatureSculpt.parseParts(saved.getAsJsonArray(DetailedSculpt.FULL_SHAPE)).size(),
                "the control: a rig's own parse stops at the cap");

        // THE CARRIER: the shape's, on spawn and on reload (both ask the same decision of the same two lists)
        CarrierPool.Move move = CarrierPool.movementOf(null, reread, "big_rex");
        DisplayRig.Planned full = RigShapeCarrierTest.carrier(reread, reread, SCALE, move);
        DisplayRig.Planned detailed = RigShapeCarrierTest.carrier(bones, reread, SCALE, move);
        assertNotNull(full.hits(), "the shape has a carrier");
        assertNotNull(detailed.hits(), "the detailed creature has a carrier");
        assertEquals(full.hits().core().id(), detailed.hits().core().id(), "the shape's carrier");
        assertEquals(full.hits().core().scale(), detailed.hits().core().scale(), 1e-9, "the shape's carrier size");
        assertEquals(full.hits().proxies().size(), detailed.hits().proxies().size(), "the shape's hit boxes");

        // the control: the six bones on their own (the one-list spawn this replaces) are fitted another carrier
        DisplayRig.Planned alone = RigShapeCarrierTest.carrier(bones, bones, SCALE,
                CarrierPool.movementOf(null, bones, "big_rex"));
        assertFalse(alone.hits() != null && alone.hits().core().id().equals(full.hits().core().id())
                        && Math.abs(alone.hits().core().scale() - full.hits().core().scale()) < 1e-6,
                "six small bones alone should not get the big shape's carrier");
    }

    @Test
    void onlyAMakerGivesAShape() {
        JsonObject call = JsonParser.parseString("{\"id\":\"rex\",\"quality\":\"high\",\"parts\":[],"
                + "\"" + DetailedSculpt.FULL_SHAPE + "\":[]}").getAsJsonObject();
        assertFalse(DetailedSculpt.plain(call).has(DetailedSculpt.FULL_SHAPE), "a fast call's own is dropped");
        assertFalse(DetailedSculpt.merged(call, null).has(DetailedSculpt.FULL_SHAPE), "the fast one keeps none");
        JsonObject noParts = new JsonObject();
        noParts.add(DetailedSculpt.FULL_SHAPE, new JsonArray());
        assertFalse(DetailedSculpt.merged(call, noParts).has(DetailedSculpt.FULL_SHAPE),
                "a shape without the bones to hang is not read");
    }
}
