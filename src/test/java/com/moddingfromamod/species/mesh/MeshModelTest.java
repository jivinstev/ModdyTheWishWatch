package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshModel} against the prototype ({@code trimesh24.load}, {@code face_colours}, {@code joined},
 * {@code smooth}) on a GLB written by trimesh's own exporter, as the job's {@code mesh_main.glb} is: the unnamed fox's
 * first 2,000 faces with a 64 px texture ({@code src/test/resources/mesh/fox_part.glb}; the Python's outputs
 * in {@code fox_part_prep.json}). Loading, colours and welding are exact; smoothing differs only in the order of its
 * sums. Measured once on the full fox too (94,442 faces): the same, smoothing within 3.6e-14.
 */
class MeshModelTest {

    static Path res(String name) {
        return MeshShaderPackTest.repo().resolve("src/test/resources/mesh").resolve(name);
    }

    static void same(JsonObject o, String key, double[] got, double tol) {
        JsonArray a = o.getAsJsonArray(key);
        assertEquals(a.size(), got.length, key + ": length");
        for (int i = 0; i < got.length; i++) {
            assertEquals(a.get(i).getAsDouble(), got[i], tol, key + "[" + i + "]");
        }
    }

    static void same(JsonObject o, String key, int[] got) {
        JsonArray a = o.getAsJsonArray(key);
        assertEquals(a.size(), got.length, key + ": length");
        for (int i = 0; i < got.length; i++) {
            assertEquals(a.get(i).getAsInt(), got[i], key + "[" + i + "]");
        }
    }

    @Test
    void theFirstStepsAreThePrototypes() throws IOException {
        JsonObject o = JsonParser.parseString(Files.readString(res("fox_part_prep.json"))).getAsJsonObject();
        MeshModel.Mesh m = MeshModel.load(res("fox_part.glb"), 32);
        same(o, "loaded_v", m.v, 0.0);
        same(o, "loaded_f", m.f);
        double[][] cols = MeshModel.faceColours(m);
        double[] c = new double[cols.length * 3];
        for (int i = 0; i < cols.length; i++) {
            System.arraycopy(cols[i], 0, c, i * 3, 3);
        }
        same(o, "cols", c, 0.0);
        MeshModel.Mesh g = MeshModel.joined(m);
        same(o, "joined_v", g.v, 0.0);
        same(o, "joined_f", g.f);
        MeshModel.smooth(g, 0.5, 0.53, 12);
        same(o, "smooth_v", g.v, 1e-9);
    }
}
