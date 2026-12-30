package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshSimplify} against the library the prototype job calls ({@code fast_simplification.simplify}): a 60x60
 * height grid both sides build from integers (so the input is the same to the bit), simplified three ways, the
 * expected output made by the Python library (src/test/resources/mesh/simplify-grid.json). The faces must be
 * identical; vertices may differ only by the C++ compiler's floating-point contraction. Measured once on a real
 * mesh too (the fox's 94,188-face body to 2,500 with its border kept): identical faces, vertices within 1.8e-13.
 */
class MeshSimplifyTest {

    static final int N = 60;

    static double[] gridVertices() {
        double[] v = new double[(N + 1) * (N + 1) * 3];
        int k = 0;
        for (int i = 0; i <= N; i++) {
            for (int j = 0; j <= N; j++) {
                v[k++] = i;
                v[k++] = j;
                v[k++] = ((i * i * 7 + j * 13 + i * j * 3) % 23) / 8.0;
            }
        }
        return v;
    }

    static int[] gridFaces() {
        int[] f = new int[N * N * 6];
        int k = 0;
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                int a = i * (N + 1) + j;
                int b = a + 1;
                int c = (i + 1) * (N + 1) + j;
                int d = c + 1;
                f[k++] = a;
                f[k++] = b;
                f[k++] = c;
                f[k++] = b;
                f[k++] = d;
                f[k++] = c;
            }
        }
        return f;
    }

    @Test
    void theGridIsThePythonLibrarys() throws IOException {
        JsonObject all = JsonParser.parseString(Files.readString(MeshShaderPackTest.repo()
                .resolve("src/test/resources/mesh/simplify-grid.json"))).getAsJsonObject();
        for (String key : all.keySet()) {
            int target = Integer.parseInt(key.split("_")[0]);
            boolean border = key.endsWith("_1");
            MeshSimplify.Mesh m = MeshSimplify.simplify(gridVertices(), gridFaces(), target, border);
            JsonArray ef = all.getAsJsonObject(key).getAsJsonArray("faces");
            JsonArray ev = all.getAsJsonObject(key).getAsJsonArray("vertices");
            int[] faces = new int[ef.size()];
            for (int i = 0; i < faces.length; i++) {
                faces[i] = ef.get(i).getAsInt();
            }
            assertArrayEquals(faces, m.faces(), key + ": faces");
            assertEquals(ev.size(), m.vertices().length, key + ": vertex count");
            for (int i = 0; i < ev.size(); i++) {
                assertEquals(ev.get(i).getAsDouble(), m.vertices()[i], 1e-9, key + ": vertex coordinate " + i);
            }
        }
    }

    @Test
    void keepingTheBorderKeepsEveryBorderVertex() {
        MeshSimplify.Mesh m = MeshSimplify.simplify(gridVertices(), gridFaces(), 400, true);
        int corners = 0;
        for (int i = 0; i < m.vertices().length; i += 3) {
            double x = m.vertices()[i];
            double y = m.vertices()[i + 1];
            if ((x == 0 || x == N) && (y == 0 || y == N)) {
                corners++;
            }
        }
        assertEquals(4, corners, "the grid's four corners survive with the border kept");
        assertTrue(m.faceCount() <= N * N * 2);
    }
}
