package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * {@link NumpyRandom} draw for draw against numpy itself ({@code src/test/resources/mesh/numpy-random.json},
 * made by numpy 2.x): the legacy RandomState(7) scipy's k-means seeds with, default_rng(3)'s PCG64 through
 * SeedSequence, its weighted choice without replacement, and numpy's pairwise summation.
 */
class NumpyRandomTest {

    static JsonObject fix() throws IOException {
        return JsonParser.parseString(Files.readString(MeshShaderPackTest.repo()
                .resolve("src/test/resources/mesh/numpy-random.json"))).getAsJsonObject();
    }

    @Test
    void randomStateIsNumpys() throws IOException {
        JsonObject o = fix();
        NumpyRandom.RandomState rs = new NumpyRandom.RandomState(7);
        JsonArray u = o.getAsJsonArray("rs7_uniform");
        for (int i = 0; i < u.size(); i++) {
            assertEquals(u.get(i).getAsDouble(), rs.uniform(), 0.0, "uniform " + i);
        }
        rs = new NumpyRandom.RandomState(7);
        long[] ns = {1, 2, 3, 7, 100, 1000, 94442, 46710, (1L << 31) + 5, 5000};
        JsonArray r = o.getAsJsonArray("rs7_randint");
        for (int i = 0; i < ns.length; i++) {
            assertEquals(r.get(i).getAsLong(), rs.randint(ns[i]), "randint(0, " + ns[i] + ")");
        }
        rs = new NumpyRandom.RandomState(7);
        JsonArray m = o.getAsJsonArray("rs7_mixed");
        assertEquals(m.get(0).getAsLong(), rs.randint(94442));
        assertEquals(m.get(1).getAsDouble(), rs.uniform(), 0.0);
        assertEquals(m.get(2).getAsDouble(), rs.uniform(), 0.0);
        assertEquals(m.get(3).getAsLong(), rs.randint(17));
    }

    @Test
    void seedSequenceIsNumpys() throws IOException {
        JsonObject o = fix();
        for (String k : new String[]{"ss3", "ss0"}) {
            long[] got = NumpyRandom.seedState(Long.parseLong(k.substring(2)), 4);
            JsonArray w = o.getAsJsonArray(k);
            for (int i = 0; i < 4; i++) {
                assertEquals(w.get(i).getAsString(), Long.toUnsignedString(got[i]), k + "[" + i + "]");
            }
        }
    }

    @Test
    void defaultRngIsNumpys() throws IOException {
        JsonObject o = fix();
        NumpyRandom.Generator g = new NumpyRandom.Generator(3);
        JsonArray r = o.getAsJsonArray("g3_random");
        for (int i = 0; i < r.size(); i++) {
            assertEquals(r.get(i).getAsDouble(), g.random(), 0.0, "random " + i);
        }
        g = new NumpyRandom.Generator(3);
        JsonArray pj = o.getAsJsonArray("g3_p");
        double[] p = new double[pj.size()];
        int[] cand = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            p[i] = pj.get(i).getAsDouble();
            cand[i] = 1000 + i;
        }
        int[] got = g.choice(cand, 300, p);
        JsonArray c = o.getAsJsonArray("g3_choice");
        for (int i = 0; i < c.size(); i++) {
            assertEquals(c.get(i).getAsInt(), got[i], "choice " + i);
        }
        assertEquals(o.get("g3_after_choice").getAsDouble(), g.random(), 0.0, "the draw after the choice");
    }

    @Test
    void sumIsNumpysPairwiseSum() throws IOException {
        JsonObject sums = fix().getAsJsonObject("sums");
        for (String k : sums.keySet()) {
            int n = Integer.parseInt(k);
            double[] a = new double[n];
            for (int i = 0; i < n; i++) {
                a[i] = ((i * 7919L) % 10007) / 997.0 * (n % 2 == 1 ? 1e-3 : 1e3) + 1.0 / 3.0;
            }
            assertEquals(sums.get(k).getAsDouble(), NumpyRandom.sum(a), 0.0, "sum of " + n);
        }
    }
}
