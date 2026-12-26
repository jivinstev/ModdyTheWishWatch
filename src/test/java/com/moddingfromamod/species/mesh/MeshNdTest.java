package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshNd}'s ports held to the libraries themselves, exactly ({@code fit/nd.zip}, made by
 * {@code fit/make-nd.py} with numpy 2.5.5, scipy 1.18.1, scikit-image 0.26.0): numpy's argsort on an array full of
 * ties (its order among equals is what the fit's decal cut-off follows), scikit-image's 3D skeleton, scipy's feature
 * transform indices, 26-connected labels, hole filling and the 5^3 uniform filter, on four random blobs; and
 * {@code Generator.integers}.
 */
class MeshNdTest {

    static JsonObject nd() throws IOException {
        try (ZipFile z = new ZipFile(MeshModelTest.res("fit/nd.zip").toFile())) {
            return JsonParser.parseString(new String(z.getInputStream(z.getEntry("nd.json")).readAllBytes(),
                    StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    static int[] ints(JsonArray a) {
        int[] o = new int[a.size()];
        for (int i = 0; i < o.length; i++) {
            o[i] = a.get(i).getAsInt();
        }
        return o;
    }

    static boolean[] bools(JsonArray a) {
        boolean[] o = new boolean[a.size()];
        for (int i = 0; i < o.length; i++) {
            o[i] = a.get(i).getAsInt() != 0;
        }
        return o;
    }

    @Test
    void argsortBreaksTiesAsNumpy() throws IOException {
        JsonObject o = nd();
        JsonArray in = o.getAsJsonArray("argsort_in");
        double[] v = new double[in.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = in.get(i).getAsDouble();
        }
        assertArrayEquals(ints(o.getAsJsonArray("argsort_out")), MeshNd.argsort(v));
    }

    @Test
    void blobsAsScipyAndSkimage() throws IOException {
        for (var e : nd().getAsJsonArray("blobs")) {
            JsonObject b = e.getAsJsonObject();
            int[] sh = ints(b.getAsJsonArray("shape"));
            boolean[] in = bools(b.getAsJsonArray("in"));
            assertArrayEquals(bools(b.getAsJsonArray("skel")), MeshNd.skeletonize3d(in, sh), "skeleton");
            assertArrayEquals(bools(b.getAsJsonArray("fill")), MeshNd.fillHoles(in, sh), "fill holes");
            int[] n = new int[1];
            assertArrayEquals(ints(b.getAsJsonArray("label26")), MeshNd.label(in, sh, true, n), "labels");
            assertEquals(b.get("n").getAsInt(), n[0]);
            int[][] ft = MeshNd.featureTransform(in, sh);
            JsonArray want = b.getAsJsonArray("ft");
            for (int a = 0; a < 3; a++) {
                assertArrayEquals(ints(want.get(a).getAsJsonArray()), ft[a], "feature transform axis " + a);
            }
            double[] d = new double[in.length];
            for (int i = 0; i < d.length; i++) {
                d[i] = in[i] ? 1.0 : 0.0;
            }
            JsonArray uf = b.getAsJsonArray("uniform5");
            double[] got = MeshNd.uniformFilter(d, sh, 5);
            for (int i = 0; i < got.length; i++) {
                assertEquals(uf.get(i).getAsDouble(), got[i], 0.0, "uniform_filter at " + i);
            }
        }
    }

    @Test
    void generatorIntegersAsNumpy() throws IOException {
        int[] want = ints(nd().getAsJsonArray("integers_40000"));
        for (int s = 0; s < want.length; s++) {
            assertEquals(want[s], new NumpyRandom.Generator(s).integers(40000), "default_rng(" + s + ").integers");
        }
    }

    @Test
    void pythonRoundAndRepr() {
        assertEquals("-0.0", MeshNd.repr(MeshNd.round(-0.0001, 2)));
        assertEquals("0.12", MeshNd.repr(MeshNd.round(0.125, 2)));
        assertEquals("1e-05", MeshNd.repr(0.00001));
        assertEquals("0.0001", MeshNd.repr(0.0001));
        assertEquals("14.304", MeshNd.repr(14.304));
        assertEquals("-3.0", MeshNd.repr(-3.0));
        assertEquals("1e+16", MeshNd.repr(1e16));
        assertEquals("123456789012345.0", MeshNd.repr(123456789012345.0));
    }
}
