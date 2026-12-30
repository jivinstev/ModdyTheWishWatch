package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link MeshTriangles#v9}, shape first and colour after, judged by the properties the cut promises rather than by a
 * golden: the body is cut once to at most {@link MeshTriangles#BODY} triangles, every feature face (an eye, a button) is
 * kept, a closed body stays closed against the kept patches, and every triangle carries the colour of some original
 * face. (Until 2026-12 this test held the Python prototype's colour-region cut by tolerance; that cut is gone.)
 *
 * <p>Fixtures: {@code fox_part.glb} (an open piece, its body about 1,600 triangles, so it is cut at {@link #SHARE}
 * through {@link MeshTriangles#cut}), the three whole creatures in {@code fit/} (closed, with feature patches) and the
 * snail from {@code parts_creatures.zip} (closed and manifold, no patches), all four cut at the shipped share.
 */
class MeshTrianglesTest {

    static final double WELD = 1e-4;

    /** {@code fox_part}'s body is under {@link MeshTriangles#BODY}, so its cut is driven at this share. */
    static final int SHARE = 1000;

    /** The input exactly as {@code v9} prepares it before its cut, so a test knows its features and colours. */
    record Case(MeshModel.Mesh input, double[][] cols, boolean[] feat, int share, MeshTriangles.Result out) {

        int features() {
            int n = 0;
            for (boolean b : feat) {
                n += b ? 1 : 0;
            }
            return n;
        }
    }

    /** A fixture path; {@code parts:NAME} is that creature's model out of {@code parts_creatures.zip}. */
    static Path fixture(String name) throws IOException {
        if (!name.startsWith("parts:")) {
            return MeshModelTest.res(name);
        }
        String entry = name.substring(6) + "/mesh_main.glb";
        Path out = Files.createTempFile("mesh-" + name.substring(6), ".glb");
        out.toFile().deleteOnExit();
        try (ZipFile z = new ZipFile(MeshModelTest.res("parts_creatures.zip").toFile())) {
            try (InputStream in = z.getInputStream(z.getEntry(entry))) {
                Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return out;
    }

    static Case run(String fixture) throws IOException {
        Path p = fixture(fixture);
        MeshModel.Mesh m = MeshModel.load(p, 32);
        double[][] cols = MeshModel.faceColours(m);
        MeshModel.Mesh g = MeshModel.joined(m);
        MeshModel.smooth(g, 0.5, 0.53, 12);
        MeshPlanes.snapPlanes(g, cols, 15.0);
        boolean[] feat = MeshPlanes.features(g, cols);
        boolean part = fixture.equals("fox_part.glb");
        MeshTriangles.Result r = part ? MeshTriangles.cut(p, SHARE) : MeshTriangles.v9(p, 1000);
        return new Case(g, cols, feat, part ? SHARE : MeshTriangles.BODY, r);
    }

    static String key(double[] p) {
        return Math.round(p[0] / WELD) + "," + Math.round(p[1] / WELD) + "," + Math.round(p[2] / WELD);
    }

    /**
     * Each corner welded to the first corner seen within {@link #WELD} of it. The weld looks in the neighbouring grid
     * cells too: the cut rounds the body's corners to float while the kept patches stay double, so a corner and its
     * twin can sit a millionth apart on either side of a cell edge.
     */
    static final class Welder {
        final Map<String, List<double[]>> grid = new HashMap<>();
        final Map<double[], Integer> idOf = new IdentityHashMap<>();
        int next;

        int id(double[] p) {
            long cx = Math.round(p[0] / WELD), cy = Math.round(p[1] / WELD), cz = Math.round(p[2] / WELD);
            for (long dx = -1; dx <= 1; dx++) {
                for (long dy = -1; dy <= 1; dy++) {
                    for (long dz = -1; dz <= 1; dz++) {
                        for (double[] q : grid.getOrDefault((cx + dx) + "," + (cy + dy) + "," + (cz + dz), List.of())) {
                            if (Math.abs(p[0] - q[0]) <= WELD && Math.abs(p[1] - q[1]) <= WELD
                                    && Math.abs(p[2] - q[2]) <= WELD) {
                                return idOf.get(q);
                            }
                        }
                    }
                }
            }
            idOf.put(p, next);
            grid.computeIfAbsent(cx + "," + cy + "," + cz, k -> new ArrayList<>()).add(p);
            return next++;
        }
    }

    /** How many triangles use each edge, after welding. */
    static Map<String, Integer> edgeUses(List<double[][]> tris) {
        Welder w = new Welder();
        Map<String, Integer> uses = new HashMap<>();
        for (double[][] t : tris) {
            int[] id = {w.id(t[0]), w.id(t[1]), w.id(t[2])};
            for (int a = 0; a < 3; a++) {
                int p = id[a], q = id[(a + 1) % 3];
                if (p != q) {
                    uses.merge(Math.min(p, q) + "/" + Math.max(p, q), 1, Integer::sum);
                }
            }
        }
        return uses;
    }

    static int openEdges(List<double[][]> tris) {
        return (int) edgeUses(tris).values().stream().filter(n -> n == 1).count();
    }

    static List<double[][]> inputTriangles(Case c, boolean onlyFeatures) {
        double[][][] all = MeshTriangles.triangles(c.input().v, c.input().f);
        List<double[][]> out = new ArrayList<>();
        for (int i = 0; i < all.length; i++) {
            if (c.feat()[i] || !onlyFeatures) {
                out.add(all[i]);
            }
        }
        return out;
    }

    @ParameterizedTest
    @ValueSource(strings = {"fox_part.glb", "fit/fox.glb", "fit/wolf.glb", "fit/tortoise.glb", "parts:snail"})
    void theBodyIsCutToItsShare(String fixture) throws IOException {
        Case c = run(fixture);
        int inputBody = c.input().faceCount() - c.features();
        assertTrue(inputBody > c.share(), fixture + ": the body (" + inputBody + ") must be big enough to be cut");
        assertEquals(c.features(), c.out().featureFaces(), fixture + ": feature faces reported");
        int body = c.out().tris().length - c.out().featureFaces();
        if (fixture.equals("fit/fox.glb")) {
            // the known gap: 1,052 feature faces in many small patches lock so many outline corners that the simplifier
            // runs out of edges it may collapse; measured 2026-12-27 at 3,396 of 4,948. A rise is a regression.
            assertTrue(body < inputBody && body <= 3396, fixture + ": body triangles " + body + " (known gap, ceiling 3,396)");
        } else {
            assertTrue(body <= c.share(), fixture + ": body triangles " + body + " over " + c.share());
        }
    }

    /** The shipped share: a body already under {@link MeshTriangles#BODY} is not cut at all. */
    @Test
    void aBodyUnderTheShareIsKeptWhole() throws IOException {
        Case c = run("fox_part.glb");
        int inputBody = c.input().faceCount() - c.features();
        assertTrue(inputBody <= MeshTriangles.BODY, "this check needs a fixture under BODY, it has " + inputBody);
        MeshTriangles.Result whole = MeshTriangles.v9(MeshModelTest.res("fox_part.glb"), 1000);
        assertEquals(c.features(), whole.featureFaces());
        assertEquals(c.input().faceCount(), whole.tris().length, "triangles of an uncut body");
    }

    @ParameterizedTest
    @ValueSource(strings = {"fox_part.glb", "fit/fox.glb", "fit/wolf.glb", "fit/tortoise.glb", "parts:snail"})
    void everyFeatureFaceIsKept(String fixture) throws IOException {
        Case c = run(fixture);
        Set<String> out = new HashSet<>();
        for (double[][] t : c.out().tris()) {
            out.add(triKey(t));
        }
        List<double[][]> feat = inputTriangles(c, true);
        int missing = 0;
        for (double[][] t : feat) {
            missing += out.contains(triKey(t)) ? 0 : 1;
        }
        assertEquals(0, missing, fixture + ": feature faces missing from the cut, of " + feat.size());
    }

    static String triKey(double[][] t) {
        String[] k = {key(t[0]), key(t[1]), key(t[2])};
        Arrays.sort(k);
        return String.join("|", k);
    }

    /**
     * The body's outline against the kept patches stays sealed. A closed, manifold input (every edge used by exactly
     * two triangles) must come out with no open edge. The three {@code fit/} creatures are closed but NOT manifold:
     * edges three or more triangles share, which the simplifier does not see as an outline, so a few collapses where a
     * feature patch meets the body there can open a seam. Their counts are a ceiling, measured 2026-12-27 (fox 0, wolf
     * 3, tortoise 5; the old region cut left 73, 4 and 38): a rise is a regression, a fall is welcome.
     */
    @ParameterizedTest
    @ValueSource(strings = {"fox_part.glb", "fit/fox.glb", "fit/wolf.glb", "fit/tortoise.glb", "parts:snail"})
    void aClosedBodyStaysClosed(String fixture) throws IOException {
        Case c = run(fixture);
        Map<String, Integer> in = edgeUses(inputTriangles(c, false));
        int openBefore = (int) in.values().stream().filter(n -> n == 1).count();
        boolean manifold = in.values().stream().allMatch(n -> n == 2);
        int after = openEdges(List.of(c.out().tris()));
        Map<String, Integer> ceiling = Map.of("fit/fox.glb", 0, "fit/wolf.glb", 3, "fit/tortoise.glb", 5);
        if (manifold) {
            assertEquals(0, after, fixture + ": open edges after the cut of a closed manifold input");
        } else if (openBefore == 0) {
            assertTrue(ceiling.containsKey(fixture), fixture + ": closed but not manifold; give it a measured ceiling");
            assertTrue(after <= ceiling.get(fixture), fixture + ": open edges " + after + " over " + ceiling.get(fixture));
        } else {
            // an open piece: the cut keeps every outline, so it opens nothing new
            assertTrue(after <= openBefore, fixture + ": open edges " + after + " after the cut, " + openBefore + " before");
        }
    }

    /** The closed-manifold branch above must be exercised by a fixture that is really cut, or it guards nothing. */
    @Test
    void aClosedManifoldFixtureIsCovered() throws IOException {
        Case c = run("parts:snail");
        assertTrue(edgeUses(inputTriangles(c, false)).values().stream().allMatch(n -> n == 2), "the snail is closed and manifold");
        assertTrue(c.input().faceCount() > MeshTriangles.BODY, "the snail is big enough to be cut");
    }

    @ParameterizedTest
    @ValueSource(strings = {"fox_part.glb", "fit/fox.glb", "fit/wolf.glb", "fit/tortoise.glb", "parts:snail"})
    void everyTriangleTakesAnOriginalColour(String fixture) throws IOException {
        Case c = run(fixture);
        Set<String> palette = new HashSet<>();
        for (double[] col : c.cols()) {
            palette.add((int) col[0] + "," + (int) col[1] + "," + (int) col[2]);
        }
        Set<String> used = new HashSet<>();
        assertEquals(c.out().tris().length, c.out().cols().length);
        for (int[] col : c.out().cols()) {
            for (int k = 0; k < 3; k++) {
                assertTrue(col[k] >= 0 && col[k] <= 255, fixture + ": channel " + col[k]);
            }
            String s = col[0] + "," + col[1] + "," + col[2];
            assertTrue(palette.contains(s), fixture + ": colour " + s + " is no input face's colour");
            used.add(s);
        }
        if (palette.size() > 1) {
            assertTrue(used.size() > 1, fixture + ": a multi-colour fixture came out one colour");
        }
    }
}
