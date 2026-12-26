package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link MeshCreature#build} against the prototype's {@code j3pack.creature} (the placement, weld, part labels, limb
 * weights, smoothing, the triangle each limb draws, and each limb's axis and clips), fed the PYTHON'S OWN V9 triangles so
 * only this step is under test: the unnamed fox of 2026-12-23 ({@code creature_fox.zip}: the job's work files, the
 * motion step's frames, the Python's V9 triangles and the job's {@code fox_hq1_creature.json}).
 */
class MeshCreatureTest {

    static Path unzip(Path tmp) throws IOException {
        try (ZipFile z = new ZipFile(MeshModelTest.res("creature_fox.zip").toFile())) {
            for (ZipEntry e : java.util.Collections.list(z.entries())) {
                Files.write(tmp.resolve(e.getName()), z.getInputStream(e).readAllBytes());
            }
        }
        return tmp;
    }

    @Test
    void theCreatureIsThePrototypes(@TempDir Path tmp) throws IOException {
        Path d = unzip(tmp);
        JsonObject v9 = JsonParser.parseString(Files.readString(d.resolve("v9.json"))).getAsJsonObject();
        JsonArray tj = v9.getAsJsonArray("tris");
        JsonArray cj = v9.getAsJsonArray("cols");
        int n = tj.size() / 9;
        double[][][] tris = new double[n][3][3];
        int[][] cols = new int[n][3];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 9; k++) {
                tris[i][k / 3][k % 3] = tj.get(i * 9 + k).getAsDouble();
            }
            for (int k = 0; k < 3; k++) {
                cols[i][k] = cj.get(i * 3 + k).getAsInt();
            }
        }
        MeshPacks.Creature c = MeshCreature.build("HQ-fox_hq1", tris, cols, d, d.resolve("rig.json"));
        JsonObject e = JsonParser.parseString(Files.readString(d.resolve("expected_creature.json"))).getAsJsonObject();
        JsonArray etv = e.getAsJsonArray("tri_v");
        assertEquals(etv.size(), c.tri().length, "triangles");
        for (int i = 0; i < etv.size(); i++) {
            for (int k = 0; k < 3; k++) {
                assertEquals(etv.get(i).getAsJsonArray().get(k).getAsInt(), c.tri()[i][k], "tri_v " + i);
            }
        }
        JsonArray ewv = e.getAsJsonArray("wv");
        assertEquals(ewv.size(), c.wv().length, "vertices");
        for (int i = 0; i < ewv.size(); i++) {
            for (int k = 0; k < 3; k++) {
                assertEquals(ewv.get(i).getAsJsonArray().get(k).getAsDouble(), c.wv()[i][k], 1e-12, "wv " + i);
            }
        }
        JsonArray ewt = e.getAsJsonArray("wt");
        int partsOff = 0;
        for (int i = 0; i < ewt.size(); i++) {
            JsonObject w = ewt.get(i).getAsJsonObject();
            Map<String, Double> got = c.wt().get(i);
            if (!w.keySet().equals(got.keySet())) {
                partsOff++;
                continue;
            }
            for (String p : w.keySet()) {
                assertEquals(w.get(p).getAsDouble(), got.get(p), 1e-9, "wt " + i + " " + p);
            }
        }
        // a surface vertex just outside the solid takes the nearest labelled voxel; with integer voxel distances a tie
        // is broken by scipy's tree, here by index order, so a handful of vertices may name another part
        assertTrue(partsOff <= ewt.size() / 200, partsOff + " vertices weighted by other parts");
        JsonArray ed = e.getAsJsonArray("disp");
        int dispOff = 0;
        for (int i = 0; i < ed.size(); i++) {
            dispOff += ed.get(i).getAsString().equals(c.disp()[i]) ? 0 : 1;
        }
        assertTrue(dispOff <= ed.size() / 200, dispOff + " triangles drawn by another limb");
        System.out.println("MeshCreatureTest: " + partsOff + " of " + ewt.size() + " vertices weighted by other parts, "
                + dispOff + " of " + ed.size() + " triangles drawn by another limb");
        JsonArray el = e.getAsJsonArray("limbs");
        assertEquals(el.size(), c.limbs().size());
        for (int i = 0; i < el.size(); i++) {
            assertEquals(el.get(i).getAsString(), c.limbs().get(i));
        }
        for (String p : e.getAsJsonObject("axes").keySet()) {
            JsonArray ax = e.getAsJsonObject("axes").getAsJsonArray(p);
            for (int k = 0; k < 3; k++) {
                assertEquals(ax.get(k).getAsDouble(), c.axes().get(p)[k], 1e-9, "axis " + p);
            }
        }
        MeshPacksTest.sameJsonNear(e.get("clips"), c.clips(), "clips", 0.011);
        assertEquals(e.get("roots"), c.roots(), "roots");
        assertEquals(e.getAsJsonArray("centre").get(0).getAsDouble(), c.centre()[0], 1e-12);
        assertEquals(e.getAsJsonArray("centre").get(1).getAsDouble(), c.centre()[1], 1e-12);
        assertEquals(e.get("floor").getAsDouble(), c.floor(), 1e-12);
    }
}
