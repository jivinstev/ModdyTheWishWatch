package com.moddingfromamod.species.mesh;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * <b>The parts step of a detailed creature</b>: which voxels of the 3D model are its body, head, legs, arms,
 * wings and tail, where each joins, and which part each box of the fit moves with. A port of the prototype's
 * the prototype's {@code seg24g.run} and what it runs of {@code seg24f}, {@code seg24} and {@code labels2}, decision for
 * decision, held to the Python's own output on every spike creature by {@code MeshPartsTest}.
 *
 * <p>The rule the spike settled on (docs/MESH_CREATURES.md): Ember only DESCRIBES the body ({@link MeshDescribe}: how
 * many legs, arms, wings, a tail, legs hidden by clothing, a shell); the geometry finds the limb candidates and logic
 * assigns them (mirror pairs, never a lone leg, ground contact, height, symmetry).
 *
 * <ul>
 *   <li><b>solid</b> the mesh as the fit places it (32 tall, at most 56 long, its mirror plane on x = 0), voxelised at
 *       0.5 px and filled;</li>
 *   <li><b>tree</b> its skeleton rooted at the thickest point, each voxel given to its nearest skeleton point, limbs
 *       where a branch holds little of the body and is thin against what it hangs from; mirrored twins;</li>
 *   <li><b>search</b> when the description wants more arms, legs or a tail than were found: relaxed thresholds, then the
 *       solid opened (radius 1, 2); arms are re-cut at the shoulder jump (seg24g F1);</li>
 *   <li><b>assign</b> wings, legs, arms by pairs, a tail, a head cut at the neck or above the shoulders;</li>
 *   <li><b>boxes</b> each box of the proxy fit takes the part its voxels vote for; a part with fewer than 3 boxes gets
 *       boxes filled from its voxels; legs hidden under a dress get small boxes of their own.</li>
 * </ul>
 *
 * <p>Writes {@code seg.sculpt.json}, {@code seg.json} and {@code parts_field.npz} (the prototype's {@code parts.png},
 * a picture for people, is not drawn).
 */
public final class MeshParts {

    static final double PITCH = 0.5;
    static final double LONG = 56.0;
    static final double NECK = 0.6;
    static final double LIMB_FRAC = 0.2;
    static final double SUBST = 0.02;
    static final double MIN_LIMB = 0.005;
    static final double THIN = 0.7;
    static final int UP = 6;
    static final double MIR_FRAC = 0.35;
    static final double JUMP_G = 1.35;
    static final int EXT = 16;

    private MeshParts() {
    }

    // ============================================================================================ the plans (labels2)

    static final Map<String, List<String>> PLANS = new LinkedHashMap<>();

    static {
        List<String> core4 = List.of("head", "body", "tail");
        List<String> legs4 = List.of("leg_fl", "leg_fr", "leg_bl", "leg_br");
        List<String> wings = List.of("wing_l", "wing_r");
        List<String> arms = List.of("arm_l", "arm_r");
        List<String> legs2 = List.of("leg_l", "leg_r");
        PLANS.put("quadruped", cat(core4, legs4));
        PLANS.put("winged", cat(core4, legs4, wings));
        PLANS.put("biped", cat(core4, arms, legs2));
        PLANS.put("bird", cat(core4, wings, legs2));
        PLANS.put("serpent", List.of("head", "body1", "body2", "tail"));
        PLANS.put("fish", List.of("head", "body", "tail", "fin_l", "fin_r"));
        PLANS.put("manylegs8", cat(List.of("head", "body"), spider(4)));
        PLANS.put("manylegs6", cat(List.of("head", "body"), spider(3)));
    }

    @SafeVarargs
    private static List<String> cat(List<String>... ls) {
        List<String> out = new ArrayList<>();
        for (List<String> l : ls) {
            out.addAll(l);
        }
        return out;
    }

    private static List<String> spider(int n) {
        List<String> out = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            out.add("leg_l" + i);
            out.add("leg_r" + i);
        }
        return out;
    }

    /** The body plan Ember's description picks ({@code seg24f.plan_of}). */
    static String planOf(MeshDescribe.Desc d) {
        if (d.legs() >= 8) {
            return "manylegs8";
        }
        if (d.legs() >= 6) {
            return "manylegs6";
        }
        if (d.legs() >= 4) {
            return d.wings() >= 2 ? "winged" : "quadruped";
        }
        if (d.legs() >= 2 || d.legsHidden()) {
            return d.wings() >= 2 && d.arms() == 0 ? "bird" : "biped";
        }
        return "swims".equals(d.stands()) ? "fish" : "serpent";
    }

    /** The parts the description says the plan should have ({@code seg24g.expected}). */
    static Set<String> expected(MeshDescribe.Desc d, String plan) {
        Set<String> pp = new LinkedHashSet<>(PLANS.get(plan));
        Set<String> e = new TreeSet<>();
        if (d.arms() >= 2 && pp.contains("arm_l")) {
            e.addAll(List.of("arm_l", "arm_r"));
        }
        if (d.wings() >= 2 && pp.contains("wing_l")) {
            e.addAll(List.of("wing_l", "wing_r"));
        }
        if (!d.legsHidden()) {
            if (d.legs() >= 4 && pp.contains("leg_fl")) {
                e.addAll(List.of("leg_fl", "leg_fr", "leg_bl", "leg_br"));
            } else if (d.legs() >= 2 && pp.contains("leg_l")) {
                e.addAll(List.of("leg_l", "leg_r"));
            }
        }
        if (d.tail() && pp.contains("tail")) {
            e.add("tail");
        }
        return e;
    }

    // ============================================================================================ placing and the solid

    /**
     * The mesh exactly as the fit places it ({@code seg24.placed}): {@code meshlib.load_glb(path, 32)}, scaled down so
     * its longest side is at most 56, then moved so its mirror plane is x = 0 ({@code sculptfit2.mirror_plane}).
     */
    static MeshModel.Mesh placed(Path glb) throws IOException {
        MeshModel.Mesh m = MeshModel.load(glb, 32.0);
        double[] lo = new double[3];
        double[] hi = new double[3];
        bounds(m, lo, hi);
        double ext = Math.max(hi[0] - lo[0], Math.max(hi[1] - lo[1], hi[2] - lo[2]));
        double rescale = Math.min(1.0, LONG / ext);
        if (rescale < 1.0 && Math.abs(rescale - 1.0) >= 1e-8) {
            for (int i = 0; i < m.v.length; i++) {
                m.v[i] = m.v[i] * rescale;
            }
        }
        double x0 = mirrorPlane(m);
        if (Math.abs(x0) >= 1e-8) {                        // trimesh skips a transform within 1e-8 of identity
            for (int i = 0; i < m.v.length; i += 3) {
                m.v[i] = m.v[i] + -x0;
            }
        }
        return m;
    }

    private static void bounds(MeshModel.Mesh m, double[] lo, double[] hi) {
        Arrays.fill(lo, Double.POSITIVE_INFINITY);
        Arrays.fill(hi, Double.NEGATIVE_INFINITY);
        boolean[] used = new boolean[m.vertexCount()];
        for (int id : m.f) {
            used[id] = true;
        }
        for (int i = 0; i < m.vertexCount(); i++) {
            if (!used[i]) {
                continue;
            }
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], m.v[i * 3 + a]);
                hi[a] = Math.max(hi[a], m.v[i * 3 + a]);
            }
        }
    }

    /**
     * {@code sculptfit2.mirror_plane}: 20000 surface samples (trimesh's {@code sample_surface}, numpy's
     * {@code default_rng(2)}), and the x offset whose mirror image of every fourth sample lies nearest the surface
     * (median distance), coarse (0.5) then fine (0.05).
     */
    static double mirrorPlane(MeshModel.Mesh m) {
        int nf = m.faceCount();
        double[] area = new double[nf];
        for (int i = 0; i < nf; i++) {
            int a = m.f[i * 3] * 3;
            int b = m.f[i * 3 + 1] * 3;
            int c = m.f[i * 3 + 2] * 3;
            // trimesh.triangles.cross: (v1 - v0) x (v2 - v1)
            double ax = m.v[b] - m.v[a];
            double ay = m.v[b + 1] - m.v[a + 1];
            double az = m.v[b + 2] - m.v[a + 2];
            double bx = m.v[c] - m.v[b];
            double by = m.v[c + 1] - m.v[b + 1];
            double bz = m.v[c + 2] - m.v[b + 2];
            double cx = ay * bz - az * by;
            double cy = az * bx - ax * bz;
            double cz = ax * by - ay * bx;
            area[i] = Math.sqrt(cx * cx + cy * cy + cz * cz) / 2.0;
        }
        double[] cum = NumpyRandom.cumsum(area);
        NumpyRandom.Generator rng = new NumpyRandom.Generator(2);
        int count = 20000;
        int[] fi = new int[count];
        for (int i = 0; i < count; i++) {
            fi[i] = NumpyRandom.searchsortedLeft(cum, rng.random() * cum[nf - 1]);
        }
        double[] pts = new double[count * 3];
        for (int i = 0; i < count; i++) {
            double r0 = rng.random();
            double r1 = rng.random();
            if (r0 + r1 > 1.0) {
                r0 -= 1.0;
                r1 -= 1.0;
            }
            r0 = Math.abs(r0);
            r1 = Math.abs(r1);
            int f = fi[i];
            int o = m.f[f * 3] * 3;
            int p1 = m.f[f * 3 + 1] * 3;
            int p2 = m.f[f * 3 + 2] * 3;
            for (int k = 0; k < 3; k++) {
                double e1 = m.v[p1 + k] - m.v[o + k];
                double e2 = m.v[p2 + k] - m.v[o + k];
                pts[i * 3 + k] = (e1 * r0 + e2 * r1) + m.v[o + k];
            }
        }
        MeshKdTree t = new MeshKdTree(pts);
        double[] q = new double[(count + 3) / 4 * 3];
        int nq = 0;
        for (int i = 0; i < count; i += 4) {
            q[nq * 3] = pts[i * 3];
            q[nq * 3 + 1] = pts[i * 3 + 1];
            q[nq * 3 + 2] = pts[i * 3 + 2];
            nq++;
        }
        final int nQ = nq;
        java.util.function.DoubleUnaryOperator err = x0 -> {
            double[] d = new double[nQ];
            for (int i = 0; i < nQ; i++) {
                d[i] = t.distance(2 * x0 - q[i * 3], q[i * 3 + 1], q[i * 3 + 2]);
            }
            return median(d);
        };
        double coarse = argminArange(-6.0, 6.0001, 0.5, err);
        return argminArange(coarse - 0.5, coarse + 0.5001, 0.05, err);
    }

    /** {@code min(np.arange(start, stop, step), key=f)}: numpy's arange values (start + i * (second - start)). */
    private static double argminArange(double start, double stop, double step, java.util.function.DoubleUnaryOperator f) {
        int len = (int) Math.ceil((stop - start) / step);
        double second = start + step;
        double delta = second - start;
        double best = Double.NaN;
        double bestV = Double.POSITIVE_INFINITY;
        for (int i = 0; i < len; i++) {
            double x = i == 0 ? start : i == 1 ? second : start + i * delta;
            double v = f.applyAsDouble(x);
            if (i == 0 || v < bestV) {
                best = x;
                bestV = v;
            }
        }
        return best;
    }

    /** {@code seg24.solid}: the placed mesh voxelised at 0.5 px and filled; origin = the centre of voxel (0, 0, 0). */
    static MeshVolume.Solid solid(MeshModel.Mesh m) {
        return MeshVolume.voxelize(m.v, m.f, PITCH);
    }

    // ============================================================================================ numpy-ish helpers

    static double median(double[] a) {
        double[] s = a.clone();
        Arrays.sort(s);
        int n = s.length;
        if (n % 2 == 1) {
            return s[n / 2];
        }
        return (s[n / 2 - 1] + s[n / 2]) / 2.0;
    }

    /** {@code np.quantile(a, q)} (linear). */
    static double quantile(double[] a, double q) {
        double[] s = a.clone();
        Arrays.sort(s);
        int n = s.length;
        double vi = (n - 1) * q;
        int prev = (int) Math.floor(vi);
        int next = prev + 1;
        if (prev < 0) {
            prev = 0;
        }
        if (next > n - 1) {
            next = n - 1;
        }
        if (prev > n - 1) {
            prev = n - 1;
        }
        double gamma = vi - Math.floor(vi);
        double a0 = s[prev];
        double b0 = s[next];
        double diff = b0 - a0;
        return gamma >= 0.5 ? b0 - diff * (1 - gamma) : a0 + diff * gamma;
    }

    /** Python's {@code round(x, n)}: the exact binary value, half to even. */
    static double round(double x, int n) {
        if (Double.isNaN(x) || Double.isInfinite(x)) {
            return x;
        }
        return new BigDecimal(x).setScale(n, RoundingMode.HALF_EVEN).doubleValue();
    }

    /** The voxels of a mask, as flat indices in C order ({@code np.argwhere}). */
    private static int[] where(boolean[] m) {
        int n = 0;
        for (boolean b : m) {
            if (b) {
                n++;
            }
        }
        int[] out = new int[n];
        int k = 0;
        for (int i = 0; i < m.length; i++) {
            if (m[i]) {
                out[k++] = i;
            }
        }
        return out;
    }

    private static int[] whereEq(int[] a, int v) {
        int n = 0;
        for (int x : a) {
            if (x == v) {
                n++;
            }
        }
        int[] out = new int[n];
        int k = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] == v) {
                out[k++] = i;
            }
        }
        return out;
    }

    private static double[] mean(int[] flat, MeshVolume.Shape s) {
        double[] sum = new double[3];
        for (int f : flat) {
            int[] c = s.coords(f);
            sum[0] += c[0];
            sum[1] += c[1];
            sum[2] += c[2];
        }
        return new double[] {sum[0] / flat.length, sum[1] / flat.length, sum[2] / flat.length};
    }

    private static double[] axisValues(int[] flat, MeshVolume.Shape s, int axis) {
        double[] out = new double[flat.length];
        for (int i = 0; i < flat.length; i++) {
            out[i] = s.coords(flat[i])[axis];
        }
        return out;
    }

    private static double norm3(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** {@code np.argsort(-v)} with ties by index (numpy's own tie order is its SIMD sort's; see the class notes). */
    private static Integer[] argsortDesc(double[] v) {
        Integer[] o = new Integer[v.length];
        for (int i = 0; i < v.length; i++) {
            o[i] = i;
        }
        Arrays.sort(o, (a, b) -> Double.compare(-v[a], -v[b]) != 0 ? (-v[a] < -v[b] ? -1 : 1) : Integer.compare(a, b));
        return o;
    }

    // ============================================================================================ split_neck (seg24)

    /**
     * A trunk whose cross-section along its long axis narrows under NECK x the broad parts either side is cut in two at
     * the narrowest slice; the slice joins the smaller side. Returns one mask (no neck) or two.
     */
    static List<boolean[]> splitNeck(boolean[] mask, MeshVolume.Shape s) {
        int[] pts = where(mask);
        if (pts.length < 50) {
            return List.of(mask);
        }
        double[] c = mean(pts, s);
        double[][] cov = new double[3][3];
        double[][] d = new double[pts.length][3];
        for (int i = 0; i < pts.length; i++) {
            int[] p = s.coords(pts[i]);
            for (int a = 0; a < 3; a++) {
                d[i][a] = p[a] - c[a];
            }
        }
        for (double[] r : d) {
            for (int a = 0; a < 3; a++) {
                for (int b = 0; b < 3; b++) {
                    cov[a][b] += r[a] * r[b];
                }
            }
        }
        double[] u = principal(cov);
        int[] bins = new int[pts.length];
        int lo = Integer.MAX_VALUE;
        int hi = Integer.MIN_VALUE;
        for (int i = 0; i < pts.length; i++) {
            double t = d[i][0] * u[0] + d[i][1] * u[1] + d[i][2] * u[2];
            bins[i] = (int) Math.rint(t);
            lo = Math.min(lo, bins[i]);
            hi = Math.max(hi, bins[i]);
        }
        int nb = hi - lo + 1;
        double[] area = new double[nb];
        for (int b : bins) {
            area[b - lo]++;
        }
        if (nb < 7) {
            return List.of(mask);
        }
        double w = 1.0 / 3.0;
        double[] sm = new double[nb];
        for (int i = 0; i < nb; i++) {
            double acc = 0;
            for (int k = -1; k <= 1; k++) {
                int j = i + k;
                if (j >= 0 && j < nb) {
                    acc += area[j] * w;
                }
            }
            sm[i] = acc;
        }
        int best = -1;
        for (int i = 2; i < nb - 2; i++) {
            double left = Double.NEGATIVE_INFINITY;
            for (int j = 0; j < i; j++) {
                left = Math.max(left, sm[j]);
            }
            double right = Double.NEGATIVE_INFINITY;
            for (int j = i + 1; j < nb; j++) {
                right = Math.max(right, sm[j]);
            }
            if (sm[i] < NECK * Math.min(left, right) && (best < 0 || sm[i] < sm[best])) {
                best = i;
            }
        }
        if (best < 0) {
            return List.of(mask);
        }
        int cut = lo + best;
        boolean[] a = new boolean[mask.length];
        boolean[] b = new boolean[mask.length];
        int na = 0;
        int nbb = 0;
        for (int i = 0; i < pts.length; i++) {
            if (bins[i] < cut) {
                a[pts[i]] = true;
                na++;
            } else if (bins[i] > cut) {
                b[pts[i]] = true;
                nbb++;
            }
        }
        boolean[] small = na < nbb ? a : b;
        for (int i = 0; i < pts.length; i++) {
            if (bins[i] == cut) {
                small[pts[i]] = true;
            }
        }
        return List.of(a, b);
    }

    /**
     * The first right singular vector of the centred points (the scatter matrix's top eigenvector, by Jacobi), signed
     * as LAPACK signed it on the spike's creatures: its largest component negative.
     */
    static double[] principal(double[][] cov) {
        double[][] a = new double[3][];
        for (int i = 0; i < 3; i++) {
            a[i] = cov[i].clone();
        }
        double[][] v = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int sweep = 0; sweep < 100; sweep++) {
            double off = Math.abs(a[0][1]) + Math.abs(a[0][2]) + Math.abs(a[1][2]);
            if (off < 1e-300) {
                break;
            }
            for (int p = 0; p < 2; p++) {
                for (int q = p + 1; q < 3; q++) {
                    if (Math.abs(a[p][q]) < 1e-300) {
                        continue;
                    }
                    double theta = (a[q][q] - a[p][p]) / (2 * a[p][q]);
                    double t = Math.signum(theta) / (Math.abs(theta) + Math.sqrt(theta * theta + 1));
                    if (theta == 0) {
                        t = 1;
                    }
                    double cs = 1 / Math.sqrt(t * t + 1);
                    double sn = t * cs;
                    for (int k = 0; k < 3; k++) {
                        double akp = a[k][p];
                        double akq = a[k][q];
                        a[k][p] = cs * akp - sn * akq;
                        a[k][q] = sn * akp + cs * akq;
                    }
                    for (int k = 0; k < 3; k++) {
                        double apk = a[p][k];
                        double aqk = a[q][k];
                        a[p][k] = cs * apk - sn * aqk;
                        a[q][k] = sn * apk + cs * aqk;
                    }
                    for (int k = 0; k < 3; k++) {
                        double vkp = v[k][p];
                        double vkq = v[k][q];
                        v[k][p] = cs * vkp - sn * vkq;
                        v[k][q] = sn * vkp + cs * vkq;
                    }
                }
            }
        }
        int top = 0;
        for (int i = 1; i < 3; i++) {
            if (a[i][i] > a[top][top]) {
                top = i;
            }
        }
        double[] u = {v[0][top], v[1][top], v[2][top]};
        double n = norm3(u[0], u[1], u[2]);
        int big = 0;
        for (int i = 1; i < 3; i++) {
            if (Math.abs(u[i]) > Math.abs(u[big])) {
                big = i;
            }
        }
        double sgn = u[big] > 0 ? -1 : 1;
        for (int i = 0; i < 3; i++) {
            u[i] = sgn * u[i] / n;
        }
        return u;
    }

    // ============================================================================================ the skeleton tree

    /** The skeleton graph of a solid ({@code segment_tree}'s first half, shared by seg24 and seg24g). */
    private static final class Tree {
        final MeshVolume.Shape s;
        final boolean[] occ;
        double[] r;          // EDT of the solid
        int n;               // skeleton points
        int[][] p;           // their coordinates
        double[] rad;
        double[] dist;
        int[] prev;
        int[] vox;           // the solid's voxels (flat, C order)
        int[] near;          // each voxel's skeleton point
        double total;
        double[] sub;
        List<List<Integer>> children;

        Tree(boolean[] occ, MeshVolume.Shape s) {
            this.occ = occ;
            this.s = s;
        }
    }

    private static Tree tree(boolean[] occ, MeshVolume.Shape s) {
        Tree t = new Tree(occ, s);
        t.r = MeshVolume.edt(occ, s);
        boolean[] sk = MeshVolume.skeletonize(occ, s);
        int[] pf = where(sk);
        t.n = pf.length;
        if (t.n < 5) {
            return t;
        }
        t.p = new int[t.n][];
        HashMap<Integer, Integer> index = new HashMap<>();
        for (int i = 0; i < t.n; i++) {
            t.p[i] = s.coords(pf[i]);
            index.put(pf[i], i);
        }
        List<int[]> nb = new ArrayList<>(t.n);
        for (int i = 0; i < t.n; i++) {
            int[] c = t.p[i];
            int[] list = new int[26];
            int k = 0;
            for (int[] o : MeshVolume.ALL26) {
                int x = c[0] + o[0];
                int y = c[1] + o[1];
                int z = c[2] + o[2];
                if (s.inside(x, y, z)) {
                    Integer j = index.get(s.at(x, y, z));
                    if (j != null) {
                        list[k++] = j;
                    }
                }
            }
            nb.add(Arrays.copyOf(list, k));
        }
        t.rad = new double[t.n];
        int root = 0;
        for (int i = 0; i < t.n; i++) {
            t.rad[i] = t.r[pf[i]];
            if (t.rad[i] > t.rad[root]) {
                root = i;
            }
        }
        t.dist = new double[t.n];
        Arrays.fill(t.dist, Double.POSITIVE_INFINITY);
        t.prev = new int[t.n];
        Arrays.fill(t.prev, -1);
        t.dist[root] = 0;
        PriorityQueue<double[]> h = new PriorityQueue<>((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0])
                : Double.compare(a[1], b[1]));
        h.add(new double[] {0.0, root});
        while (!h.isEmpty()) {
            double[] e = h.poll();
            double dd = e[0];
            int i = (int) e[1];
            if (dd > t.dist[i]) {
                continue;
            }
            for (int j : nb.get(i)) {
                double dx = t.p[i][0] - t.p[j][0];
                double dy = t.p[i][1] - t.p[j][1];
                double dz = t.p[i][2] - t.p[j][2];
                double nd = dd + Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (nd < t.dist[j]) {
                    t.dist[j] = nd;
                    t.prev[j] = i;
                    h.add(new double[] {nd, j});
                }
            }
        }
        List<Integer> reachIds = new ArrayList<>();
        for (int i = 0; i < t.n; i++) {
            if (!Double.isInfinite(t.dist[i])) {
                reachIds.add(i);
            }
        }
        if (reachIds.size() < t.n) {
            double[] rp = new double[reachIds.size() * 3];
            for (int k = 0; k < reachIds.size(); k++) {
                int[] c = t.p[reachIds.get(k)];
                rp[k * 3] = c[0];
                rp[k * 3 + 1] = c[1];
                rp[k * 3 + 2] = c[2];
            }
            MeshKdTree kt = new MeshKdTree(rp);
            double[] reachDist = t.dist.clone();
            for (int i = 0; i < t.n; i++) {
                if (Double.isInfinite(reachDist[i])) {
                    int k = kt.nearest(t.p[i][0], t.p[i][1], t.p[i][2]);
                    int id = reachIds.get(k);
                    t.prev[i] = id;
                    t.dist[i] = t.dist[id] + 1.0;
                }
            }
        }
        t.vox = where(occ);
        double[] sp = new double[t.n * 3];
        for (int i = 0; i < t.n; i++) {
            sp[i * 3] = t.p[i][0];
            sp[i * 3 + 1] = t.p[i][1];
            sp[i * 3 + 2] = t.p[i][2];
        }
        MeshKdTree kt = new MeshKdTree(sp);
        t.near = new int[t.vox.length];
        double[] own = new double[t.n];
        for (int v = 0; v < t.vox.length; v++) {
            int[] c = s.coords(t.vox[v]);
            t.near[v] = kt.nearest(c[0], c[1], c[2]);
            own[t.near[v]] += 1;
        }
        t.total = t.vox.length;
        Integer[] order = argsortDesc(t.dist);
        t.sub = own.clone();
        t.children = new ArrayList<>(t.n);
        for (int i = 0; i < t.n; i++) {
            t.children.add(new ArrayList<>());
        }
        for (int i : order) {
            if (t.prev[i] >= 0) {
                t.sub[t.prev[i]] += t.sub[i];
                t.children.get(t.prev[i]).add(i);
            }
        }
        return t;
    }

    private static List<Integer> subtree(Tree t, int x) {
        List<Integer> out = new ArrayList<>();
        ArrayDeque<Integer> st = new ArrayDeque<>();
        st.push(x);
        while (!st.isEmpty()) {
            int y = st.pop();
            out.add(y);
            for (int c : t.children.get(y)) {
                st.push(c);
            }
        }
        return out;
    }

    private static double broad(Tree t, int x) {
        double best = 0.0;
        int y = t.prev[x];
        for (int k = 0; k < UP; k++) {
            if (y < 0) {
                break;
            }
            best = Math.max(best, t.rad[y]);
            y = t.prev[y];
        }
        return best;
    }

    private static boolean isThin(Tree t, int x, double thin) {
        List<Integer> st = subtree(t, x);
        double[] r = new double[st.size()];
        for (int i = 0; i < r.length; i++) {
            r[i] = t.rad[st.get(i)];
        }
        return median(r) <= thin * broad(t, x);
    }

    /** The limbs (tops of thin branches) and the chunks (fat branches searched for limbs inside), in seg24's order. */
    private static List<List<Integer>> limbsAndChunks(Tree t, double thin, double minLimb) {
        List<Integer> tops = new ArrayList<>();
        for (int i = 0; i < t.n; i++) {
            int p = t.prev[i];
            if (p < 0 || t.sub[i] > LIMB_FRAC * t.total || t.sub[i] < minLimb * t.total) {
                continue;
            }
            int big = 0;
            for (int c : t.children.get(p)) {
                if (t.sub[c] >= SUBST * t.total) {
                    big++;
                }
            }
            if (t.sub[p] > LIMB_FRAC * t.total || big >= 2) {
                tops.add(i);
            }
        }
        boolean[] isTop = new boolean[t.n];
        for (int i : tops) {
            isTop[i] = true;
        }
        List<Integer> maximal = new ArrayList<>();
        for (int i : tops) {
            boolean under = false;
            int x = t.prev[i];
            while (x >= 0) {
                if (isTop[x]) {
                    under = true;
                    break;
                }
                x = t.prev[x];
            }
            if (!under) {
                maximal.add(i);
            }
        }
        List<Integer> limbs = new ArrayList<>();
        List<Integer> chunks = new ArrayList<>();
        for (int t0 : maximal) {
            if (isThin(t, t0, thin)) {
                limbs.add(t0);
                continue;
            }
            chunks.add(t0);
            List<Integer> st = new ArrayList<>(t.children.get(t0));
            while (!st.isEmpty()) {
                int x = st.remove(st.size() - 1);
                if (t.sub[x] < minLimb * t.total) {
                    continue;
                }
                if (t.sub[x] <= 0.8 * t.sub[t0] && isThin(t, x, thin)) {
                    limbs.add(x);
                } else {
                    st.addAll(t.children.get(x));
                }
            }
        }
        return List.of(limbs, chunks);
    }

    /** Segments: 1 body, chunks from 2, then limbs; joins: limb segment -> its joint (voxel coordinates). */
    record Seg(int[] seg, LinkedHashMap<Integer, double[]> joins) {
    }

    private static int[] ofTree(Tree t, List<Integer> roots, int[] skip) {
        int[] of = new int[t.n];
        Arrays.fill(of, -1);
        for (int k = 0; k < roots.size(); k++) {
            for (int x : subtree(t, roots.get(k))) {
                if (skip == null || skip[x] < 0) {
                    of[x] = k;
                }
            }
        }
        return of;
    }

    private static List<Integer> nodesOf(int[] limbOf, int k) {
        List<Integer> nodes = new ArrayList<>();
        for (int i = 0; i < limbOf.length; i++) {
            if (limbOf[i] == k) {
                nodes.add(i);
            }
        }
        return nodes;
    }

    private static int deepest(Tree t, List<Integer> nodes) {
        int deep = nodes.get(0);
        for (int x : nodes) {
            if (t.dist[x] > t.dist[deep]) {
                deep = x;
            }
        }
        return deep;
    }

    /** {@code seg24.segment_tree} (the narrowest-point joint), with THIN and MIN_LIMB as given. */
    static Seg segmentTree(boolean[] occ, MeshVolume.Shape s, double thin, double minLimb) {
        Tree t = tree(occ, s);
        if (t.n < 5) {
            int[] seg = new int[occ.length];
            for (int i = 0; i < occ.length; i++) {
                seg[i] = occ[i] ? 1 : 0;
            }
            return new Seg(seg, new LinkedHashMap<>());
        }
        List<List<Integer>> lc = limbsAndChunks(t, thin, minLimb);
        List<Integer> limbs = lc.get(0);
        List<Integer> chunks = lc.get(1);
        int[] limbOf = ofTree(t, limbs, null);
        int[] chunkOf = ofTree(t, chunks, limbOf);
        LinkedHashMap<Integer, double[]> jpts = new LinkedHashMap<>();
        for (int k = 0; k < limbs.size(); k++) {
            List<Integer> nodes = nodesOf(limbOf, k);
            if (nodes.isEmpty()) {
                continue;
            }
            int deep = deepest(t, nodes);
            List<Integer> path = new ArrayList<>();
            int x = deep;
            while (x != -1 && limbOf[x] == k) {
                path.add(x);
                x = t.prev[x];
            }
            int take = Math.max(2, path.size() / 3);
            int from = Math.max(0, path.size() - take);
            int jn = path.get(from);
            for (int i = from; i < path.size(); i++) {
                if (t.rad[path.get(i)] < t.rad[jn]) {
                    jn = path.get(i);
                }
            }
            for (int y : nodes) {
                if (t.dist[y] < t.dist[jn]) {
                    limbOf[y] = -1;
                }
            }
            jpts.put(k, new double[] {t.p[jn][0], t.p[jn][1], t.p[jn][2]});
        }
        int[] seg = new int[occ.length];
        int[] vl = new int[t.vox.length];
        for (int v = 0; v < t.vox.length; v++) {
            vl[v] = limbOf[t.near[v]];
            if (vl[v] < 0) {
                seg[t.vox[v]] = 1;
            }
        }
        int sid = 2;
        for (int k = 0; k < chunks.size(); k++) {
            int cnt = 0;
            for (int v = 0; v < t.vox.length; v++) {
                if (chunkOf[t.near[v]] == k && vl[v] < 0) {
                    cnt++;
                }
            }
            if (cnt >= minLimb * t.total) {
                for (int v = 0; v < t.vox.length; v++) {
                    if (chunkOf[t.near[v]] == k && vl[v] < 0) {
                        seg[t.vox[v]] = sid;
                    }
                }
                sid++;
            }
        }
        LinkedHashMap<Integer, double[]> joins = new LinkedHashMap<>();
        for (Map.Entry<Integer, double[]> e : jpts.entrySet()) {
            int k = e.getKey();
            int cnt = 0;
            for (int v = 0; v < t.vox.length; v++) {
                if (vl[v] == k) {
                    cnt++;
                }
            }
            int to = cnt < minLimb * t.total ? 1 : sid;
            for (int v = 0; v < t.vox.length; v++) {
                if (vl[v] == k) {
                    seg[t.vox[v]] = to;
                }
            }
            if (to == 1) {
                continue;
            }
            joins.put(sid, e.getValue());
            sid++;
        }
        sid = neckSplit(seg, s, sid);
        mirrorLimbs(occ, s, seg, joins, sid);
        return new Seg(seg, joins);
    }

    private static int neckSplit(int[] seg, MeshVolume.Shape s, int sid) {
        boolean[] body = new boolean[seg.length];
        for (int i = 0; i < seg.length; i++) {
            body[i] = seg[i] == 1;
        }
        List<boolean[]> parts = splitNeck(body, s);
        if (parts.size() == 2) {
            boolean[] pick = count(parts.get(0)) < count(parts.get(1)) ? parts.get(0) : parts.get(1);
            for (int i = 0; i < seg.length; i++) {
                if (pick[i]) {
                    seg[i] = sid;
                }
            }
            sid++;
        }
        return sid;
    }

    private static int count(boolean[] m) {
        int n = 0;
        for (boolean b : m) {
            if (b) {
                n++;
            }
        }
        return n;
    }

    /** {@code seg24g.segment_tree_g}: the joint where the cross-section jumps, and the plane cut. Joins only. */
    static Seg segmentTreeG(boolean[] occ, MeshVolume.Shape s) {
        Tree t = tree(occ, s);
        if (t.n < 5) {
            int[] seg = new int[occ.length];
            for (int i = 0; i < occ.length; i++) {
                seg[i] = occ[i] ? 1 : 0;
            }
            return new Seg(seg, new LinkedHashMap<>());
        }
        List<List<Integer>> lc = limbsAndChunks(t, THIN, MIN_LIMB);
        List<Integer> limbs = lc.get(0);
        List<Integer> chunks = lc.get(1);
        int[] limbOf = ofTree(t, limbs, null);
        int[] chunkOf = ofTree(t, chunks, limbOf);
        LinkedHashMap<Integer, double[][]> jinfo = new LinkedHashMap<>();
        for (int k = 0; k < limbs.size(); k++) {
            List<Integer> nodes = nodesOf(limbOf, k);
            if (nodes.isEmpty()) {
                continue;
            }
            int deep = deepest(t, nodes);
            List<Integer> path = new ArrayList<>();
            int x = deep;
            while (x != -1 && limbOf[x] == k) {
                path.add(x);
                x = t.prev[x];
            }
            List<Integer> ext = new ArrayList<>();
            x = path.isEmpty() ? -1 : t.prev[path.get(path.size() - 1)];
            while (x != -1 && ext.size() < EXT && limbOf[x] < 0) {
                ext.add(x);
                x = t.prev[x];
            }
            List<Integer> full = new ArrayList<>(path);
            full.addAll(ext);
            int rn = Math.min(path.size(), Math.max(2, (int) (path.size() * 0.8)));
            double[] pr = new double[rn];
            for (int i = 0; i < rn; i++) {
                pr[i] = t.rad[path.get(i)];
            }
            double bigR = median(pr);
            Integer jnI = null;
            for (int i = Math.max(1, (int) (0.4 * path.size())); i < full.size(); i++) {
                if (t.rad[full.get(i)] > JUMP_G * bigR) {
                    jnI = i - 1;
                    break;
                }
            }
            if (jnI == null) {
                int start = path.size() - Math.max(2, path.size() / 3);
                int bestI = start;
                for (int i = start; i < path.size(); i++) {
                    if (t.rad[pyGet(path, i)] < t.rad[pyGet(path, bestI)]) {
                        bestI = i;
                    }
                }
                jnI = bestI;
            }
            int jn = pyGet(full, jnI);
            int capTo = jnI + 1 < 0 ? full.size() + jnI + 1 : Math.min(jnI + 1, full.size());
            for (int i = path.size(); i < capTo; i++) {
                limbOf[full.get(i)] = k;
            }
            for (int y : nodes) {
                if (t.dist[y] < t.dist[jn]) {
                    limbOf[y] = -1;
                }
            }
            int tipSide = full.get(Math.max(0, jnI - 6));
            double ax = t.p[tipSide][0] - t.p[jn][0];
            double ay = t.p[tipSide][1] - t.p[jn][1];
            double az = t.p[tipSide][2] - t.p[jn][2];
            double an = norm3(ax, ay, az);
            if (an == 0) {
                an = 1.0;
            }
            jinfo.put(k, new double[][] {{t.p[jn][0], t.p[jn][1], t.p[jn][2]}, {ax / an, ay / an, az / an},
                {Math.max(t.rad[jn], 1.0)}});
        }
        int[] seg = new int[occ.length];
        int[] vl = new int[t.vox.length];
        for (int v = 0; v < t.vox.length; v++) {
            vl[v] = limbOf[t.near[v]];
        }
        for (Map.Entry<Integer, double[][]> e : jinfo.entrySet()) {
            int k = e.getKey();
            double[] jj = e.getValue()[0];
            double[] a = e.getValue()[1];
            double rj = e.getValue()[2][0];
            for (int v = 0; v < t.vox.length; v++) {
                int[] c = s.coords(t.vox[v]);
                double dx = c[0] - jj[0];
                double dy = c[1] - jj[1];
                double dz = c[2] - jj[2];
                double sv = Math.fma(dz, a[2], Math.fma(dy, a[1], dx * a[0]));
                if (vl[v] == k && sv < -0.5) {
                    vl[v] = -1;
                }
            }
            for (int v = 0; v < t.vox.length; v++) {
                if (vl[v] >= 0) {
                    continue;
                }
                int[] c = s.coords(t.vox[v]);
                double dx = c[0] - jj[0];
                double dy = c[1] - jj[1];
                double dz = c[2] - jj[2];
                double sv = Math.fma(dz, a[2], Math.fma(dy, a[1], dx * a[0]));
                if (sv < 0) {
                    continue;
                }
                double ex = dx - sv * a[0];
                double ey = dy - sv * a[1];
                double ez = dz - sv * a[2];
                double lat = norm3(ex, ey, ez);
                if (lat <= 1.3 * rj + 1 && norm3(dx, dy, dz) <= 3 * rj + 3) {
                    vl[v] = k;
                }
            }
        }
        for (int v = 0; v < t.vox.length; v++) {
            if (vl[v] < 0) {
                seg[t.vox[v]] = 1;
            }
        }
        int sid = 2;
        for (int k = 0; k < chunks.size(); k++) {
            int cnt = 0;
            for (int v = 0; v < t.vox.length; v++) {
                if (chunkOf[t.near[v]] == k && vl[v] < 0) {
                    cnt++;
                }
            }
            if (cnt >= MIN_LIMB * t.total) {
                for (int v = 0; v < t.vox.length; v++) {
                    if (chunkOf[t.near[v]] == k && vl[v] < 0) {
                        seg[t.vox[v]] = sid;
                    }
                }
                sid++;
            }
        }
        LinkedHashMap<Integer, double[]> joins = new LinkedHashMap<>();
        for (Map.Entry<Integer, double[][]> e : jinfo.entrySet()) {
            int k = e.getKey();
            int cnt = 0;
            for (int v = 0; v < t.vox.length; v++) {
                if (vl[v] == k) {
                    cnt++;
                }
            }
            int to = cnt < MIN_LIMB * t.total ? 1 : sid;
            for (int v = 0; v < t.vox.length; v++) {
                if (vl[v] == k) {
                    seg[t.vox[v]] = to;
                }
            }
            if (to == 1) {
                continue;
            }
            joins.put(sid, e.getValue()[0]);
            sid++;
        }
        sid = neckSplit(seg, s, sid);
        mirrorLimbs(occ, s, seg, joins, sid);
        return new Seg(seg, joins);
    }

    /** Python's {@code list[i]} with a negative index. */
    private static int pyGet(List<Integer> l, int i) {
        return l.get(i < 0 ? l.size() + i : i);
    }

    /**
     * {@code seg24.mirror_limbs}: a limb off the middle whose mirror image is mostly solid and not another limb gives
     * its twin those voxels (a short arm makes no skeleton branch of its own).
     */
    static int mirrorLimbs(boolean[] occ, MeshVolume.Shape s, int[] seg, LinkedHashMap<Integer, double[]> joins, int sid) {
        int[] body = whereEq(seg, 1);
        double cx = body.length > 0 ? median(axisValues(body, s, 0)) : s.x() / 2.0;
        int[] all = where(occ);
        double[] ax = axisValues(all, s, 0);
        double width = ptp(ax);
        if (width == 0) {
            width = 1.0;
        }
        for (int j : new ArrayList<>(joins.keySet())) {
            int[] v = whereEq(seg, j);
            double mx = 0;
            for (int f : v) {
                mx += s.coords(f)[0];
            }
            double off = mx / v.length - cx;
            if (Math.abs(off) < 0.12 * width) {
                continue;
            }
            List<int[]> mv = new ArrayList<>();
            for (int f : v) {
                int[] c = s.coords(f);
                int x = (int) Math.rint(2 * cx - c[0]);
                if (s.inside(x, c[1], c[2])) {
                    mv.add(new int[] {x, c[1], c[2]});
                }
            }
            if (mv.size() < MIR_FRAC * v.length) {
                continue;
            }
            int inside = 0;
            int other = 0;
            Set<Integer> others = new java.util.HashSet<>(joins.keySet());
            others.remove(j);
            List<Integer> take = new ArrayList<>();
            for (int[] c : mv) {
                int at = s.at(c[0], c[1], c[2]);
                boolean in = occ[at];
                boolean ot = others.contains(seg[at]);
                if (in) {
                    inside++;
                }
                if (ot) {
                    other++;
                }
                if (in && !ot && seg[at] != j) {
                    take.add(at);
                }
            }
            if ((double) inside / mv.size() < MIR_FRAC) {
                continue;
            }
            if ((double) other / mv.size() >= 0.3) {
                continue;
            }
            if (take.size() < MIR_FRAC * v.length) {
                continue;
            }
            for (int at : take) {
                seg[at] = sid;
            }
            double[] jp = joins.get(j).clone();
            jp[0] = 2 * cx - jp[0];
            joins.put(sid, jp);
            sid++;
        }
        return sid;
    }

    private static double ptp(double[] a) {
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        for (double x : a) {
            lo = Math.min(lo, x);
            hi = Math.max(hi, x);
        }
        return hi - lo;
    }

    // ============================================================================================ A: split_fused, pairs

    private static int max(int[] a) {
        int m = 0;
        for (int x : a) {
            m = Math.max(m, x);
        }
        return m;
    }

    /** Stable {@code np.argsort(-sizes)[:2]} filtered by a floor: the labels (1-based) of the two biggest pieces. */
    private static List<Integer> twoBiggest(int[] lab, int n, int floor) {
        int[] sizes = new int[n + 1];
        for (int l : lab) {
            if (l > 0) {
                sizes[l]++;
            }
        }
        Integer[] o = new Integer[n];
        for (int i = 0; i < n; i++) {
            o[i] = i;
        }
        Arrays.sort(o, (a, b) -> Integer.compare(sizes[b + 1], sizes[a + 1]));
        List<Integer> keep = new ArrayList<>();
        for (int k = 0; k < Math.min(2, n); k++) {
            if (sizes[o[k] + 1] >= floor) {
                keep.add(o[k] + 1);
            }
        }
        return keep;
    }

    /**
     * {@code seg24g.split_fused}: a limb piece joined to the trunk twice, far apart in height (an arm resting on a
     * thigh), is split by geodesic distance when one half reaches the ground and the other does not.
     */
    static void splitFused(int[] seg, LinkedHashMap<Integer, double[]> joins, boolean[] occ, MeshVolume.Shape s) {
        int[] pts = where(occ);
        if (pts.length == 0) {                             // the prototype fails here too (a min over no voxels)
            throw new IllegalStateException("parts: the opened solid is empty");
        }
        double[] ys = axisValues(pts, s, 1);
        double y0 = Arrays.stream(ys).min().orElse(0);
        double bigH = ptp(ys);
        int sid = max(seg) + 1;
        for (int j : new ArrayList<>(joins.keySet())) {
            boolean[] mk = new boolean[seg.length];
            int mkn = 0;
            for (int i = 0; i < seg.length; i++) {
                if (seg[i] == j) {
                    mk[i] = true;
                    mkn++;
                }
            }
            if (mkn < 50) {
                continue;
            }
            Set<Integer> js = joins.keySet();
            boolean[] trunkish = new boolean[seg.length];
            for (int i = 0; i < seg.length; i++) {
                trunkish[i] = seg[i] > 0 && !js.contains(seg[i]);
            }
            boolean[] td = MeshVolume.dilate(trunkish, s, MeshVolume.ALL26, true);
            boolean[] contact = new boolean[seg.length];
            for (int i = 0; i < seg.length; i++) {
                contact[i] = mk[i] && td[i];
            }
            boolean[] cd = MeshVolume.dilate(contact, s, MeshVolume.ALL26, true);
            for (int i = 0; i < seg.length; i++) {
                cd[i] = cd[i] && mk[i];
            }
            int[] cnt = new int[1];
            int[] lab = MeshVolume.label(cd, s, true, cnt);
            int n = cnt[0];
            if (n < 2) {
                continue;
            }
            List<Integer> keep = twoBiggest(lab, n, 15);
            if (keep.size() < 2) {
                continue;
            }
            double[] c1 = mean(whereEq(lab, keep.get(0)), s);
            double[] c2 = mean(whereEq(lab, keep.get(1)), s);
            if (Math.abs(c1[1] - c2[1]) < 0.15 * bigH) {
                continue;
            }
            int[] own = new int[seg.length];
            Arrays.fill(own, -1);
            ArrayDeque<Integer> q = new ArrayDeque<>();
            for (int tt = 0; tt < 2; tt++) {
                for (int f : whereEq(lab, keep.get(tt))) {
                    own[f] = tt;
                    q.add(f);
                }
            }
            while (!q.isEmpty()) {
                int v = q.poll();
                int[] c = s.coords(v);
                for (int[] o : MeshVolume.ALL26) {
                    int x = c[0] + o[0];
                    int y = c[1] + o[1];
                    int z = c[2] + o[2];
                    if (s.inside(x, y, z)) {
                        int w = s.at(x, y, z);
                        if (mk[w] && own[w] < 0) {
                            own[w] = own[v];
                            q.add(w);
                        }
                    }
                }
            }
            int na = 0;
            int nbb = 0;
            int ya = Integer.MAX_VALUE;
            int yb = Integer.MAX_VALUE;
            for (int i = 0; i < seg.length; i++) {
                if (!mk[i]) {
                    continue;
                }
                if (own[i] == 0) {
                    na++;
                    ya = Math.min(ya, s.coords(i)[1]);
                } else if (own[i] == 1) {
                    nbb++;
                    yb = Math.min(yb, s.coords(i)[1]);
                }
            }
            boolean ga = na > 0 && ya <= y0 + 0.08 * bigH;
            boolean gb = nbb > 0 && yb <= y0 + 0.08 * bigH;
            if (ga == gb || Math.min(na, nbb) < 0.25 * mkn) {
                continue;
            }
            for (int i = 0; i < seg.length; i++) {
                if (mk[i] && own[i] == 1) {
                    seg[i] = sid;
                }
            }
            joins.put(j, c1);
            joins.put(sid, c2);
            sid++;
        }
    }

    /**
     * {@code seg24g.split_pairs}: a limb piece standing on two footprints, one each side of the body's midline (a
     * wolf's front legs fused by its chest fur), is cut at the midline.
     */
    static void splitPairs(int[] seg, LinkedHashMap<Integer, double[]> joins, boolean[] occ, MeshVolume.Shape s) {
        int[] pts = where(occ);
        if (pts.length == 0) {
            throw new IllegalStateException("parts: the opened solid is empty");
        }
        double[] ys = axisValues(pts, s, 1);
        double y0 = Arrays.stream(ys).min().orElse(0);
        double bigH = ptp(ys);
        int[] body = whereEq(seg, 1);
        double cx = body.length > 0 ? median(axisValues(body, s, 0)) : s.x() / 2.0;
        int sid = max(seg) + 1;
        int ytop = (int) (y0 + 0.08 * bigH) + 1;
        MeshVolume.Shape s2 = new MeshVolume.Shape(s.x(), 1, s.z());
        for (int j : new ArrayList<>(joins.keySet())) {
            int[] v = whereEq(seg, j);
            if (v.length < 50) {
                continue;
            }
            boolean[] foot = new boolean[s.x() * s.z()];
            for (int f : v) {
                int[] c = s.coords(f);
                if (c[1] < ytop) {
                    foot[c[0] * s.z() + c[2]] = true;
                }
            }
            int[] cnt = new int[1];
            int[] lab = MeshVolume.label(foot, s2, false, cnt);
            int n = cnt[0];
            if (n < 2) {
                continue;
            }
            List<Integer> keep = twoBiggest(lab, n, 4);
            if (keep.size() < 2) {
                continue;
            }
            double xa = mean(whereEq(lab, keep.get(0)), s2)[0];
            double xb = mean(whereEq(lab, keep.get(1)), s2)[0];
            if (!(Math.min(xa, xb) < cx && cx < Math.max(xa, xb))) {
                continue;
            }
            List<Integer> left = new ArrayList<>();
            List<Integer> right = new ArrayList<>();
            double lx = 0;
            double rx = 0;
            for (int f : v) {
                int x = s.coords(f)[0];
                if (x < cx) {
                    left.add(f);
                    lx += x;
                } else {
                    right.add(f);
                    rx += x;
                }
            }
            if (Math.min(left.size(), right.size()) < 0.25 * v.length) {
                continue;
            }
            for (int f : right) {
                seg[f] = sid;
            }
            double[] jl = joins.get(j);
            joins.put(j, new double[] {lx / left.size(), jl[1], jl[2]});
            joins.put(sid, new double[] {rx / right.size(), jl[1], jl[2]});
            sid++;
        }
    }

    /** {@code seg24g.narrow}: seg24's segmentation, then A's two splits. */
    static Seg narrow(boolean[] occ, MeshVolume.Shape s, double thin, double minLimb) {
        Seg sg = segmentTree(occ, s, thin, minLimb);
        splitFused(sg.seg(), sg.joins(), occ, s);
        splitPairs(sg.seg(), sg.joins(), occ, s);
        return sg;
    }

    /** {@code seg24g.fill_removed}: voxels an opening removed take the label of the nearest labelled voxel. */
    static int[] fillRemoved(int[] seg, boolean[] occ, MeshVolume.Shape s) {
        boolean any = false;
        boolean[] zero = new boolean[seg.length];
        for (int i = 0; i < seg.length; i++) {
            zero[i] = seg[i] == 0;
            any |= occ[i] && zero[i];
        }
        if (!any) {
            return seg;
        }
        int[] ft = MeshVolume.featureTransform(zero, s);
        int[] out = seg.clone();
        for (int i = 0; i < seg.length; i++) {
            if (occ[i] && zero[i]) {
                out[i] = seg[ft[i]];
            }
        }
        return out;
    }

    // ============================================================================================ assign (seg24f)

    /** One limb candidate's measures ({@code seg24f.features}). */
    record Feat(double side, double jside, double jy, double jz, double tipy, double top, boolean ground, double[] dir,
                double len, double elong, double size, double zc, double[] joint) {
    }

    record Frame(double y0, double h, double w, double d, double cx, double cz) {
    }

    static LinkedHashMap<Integer, Feat> features(boolean[] occ, MeshVolume.Shape s, int[] seg,
                                                 LinkedHashMap<Integer, double[]> joins, Frame[] frameOut) {
        int[] pts = where(occ);
        double[] ys = axisValues(pts, s, 1);
        double y0 = Arrays.stream(ys).min().orElse(0);
        double y1 = Arrays.stream(ys).max().orElse(0);
        double bigH = Math.max(1.0, y1 - y0);
        double bigW = Math.max(1.0, ptp(axisValues(pts, s, 0)));
        double bigD = Math.max(1.0, ptp(axisValues(pts, s, 2)));
        int[] body = whereEq(seg, 1);
        double cx = median(axisValues(body, s, 0));
        double cz = median(axisValues(body, s, 2));
        double total = pts.length;
        LinkedHashMap<Integer, Feat> out = new LinkedHashMap<>();
        for (Map.Entry<Integer, double[]> e : joins.entrySet()) {
            int[] v = whereEq(seg, e.getKey());
            if (v.length == 0) {
                continue;
            }
            double[] jp = e.getValue();
            double bigL = Double.NEGATIVE_INFINITY;
            int tip = -1;
            double[] cm = mean(v, s);
            int ymin = Integer.MAX_VALUE;
            int ymax = Integer.MIN_VALUE;
            for (int f : v) {
                int[] c = s.coords(f);
                double dd = norm3(c[0] - jp[0], c[1] - jp[1], c[2] - jp[2]);
                if (dd > bigL) {
                    bigL = dd;
                    tip = f;
                }
                ymin = Math.min(ymin, c[1]);
                ymax = Math.max(ymax, c[1]);
            }
            int[] tc = s.coords(tip);
            double dn = norm3(cm[0] - jp[0], cm[1] - jp[1], cm[2] - jp[2]);
            if (dn == 0) {
                dn = 1.0;
            }
            double[] dv = {(cm[0] - jp[0]) / dn, (cm[1] - jp[1]) / dn, (cm[2] - jp[2]) / dn};
            double rad = Math.sqrt(v.length / Math.max(bigL, 1.0) / Math.PI);
            out.put(e.getKey(), new Feat((cm[0] - cx) / bigW, (jp[0] - cx) / bigW, (jp[1] - y0) / bigH,
                (jp[2] - cz) / bigD, (tc[1] - y0) / bigH, (ymax - y0) / bigH, ymin <= y0 + 0.08 * bigH, dv,
                bigL / bigH, bigL / Math.max(2 * rad, 1.0), v.length / total, (cm[2] - cz) / bigD, jp));
        }
        frameOut[0] = new Frame(y0, bigH, bigW, bigD, cx, cz);
        return out;
    }

    /** {@code seg24f.role_score} with seg24g's shell rule; null: cannot be this role. */
    static Double roleScore(String role, Feat f, MeshDescribe.Desc d) {
        if ("arm".equals(role) && d.shell() && f.zc() < -0.1) {
            return null;
        }
        double up = f.dir()[1];
        switch (role) {
            case "leg":
                if (!f.ground() || f.jy() > 0.75 || up > 0.2) {
                    return null;
                }
                return 2.0 - f.jy() - up + 0.3 * Math.min(f.elong(), 3);
            case "arm":
                if (f.jy() < 0.28 || f.jy() > 0.72 || Math.abs(f.side()) < 0.12 || f.elong() < 1.1) {
                    return null;
                }
                if (f.ground() && (f.jy() < 0.45 || d.legsHidden())) {
                    return null;
                }
                if (f.top() > 0.88 || f.zc() < -0.25) {
                    return null;
                }
                return 1.0 + 0.5 * Math.abs(f.side()) + 0.2 * Math.min(f.elong(), 4) - Math.abs(f.jy() - 0.55);
            case "wing":
                if (f.jy() < 0.35 || f.len() < 0.4 || Math.abs(f.side()) < 0.12) {
                    return null;
                }
                return 1.0 + f.len() + 3 * f.size() + 0.5 * f.jy();
            case "tail":
                double topJoin = "on all fours".equals(d.stands()) ? 0.85 : 0.6;
                if (Math.abs(f.side()) > 0.15 || f.zc() > -0.05 || up > 0.7 || f.jy() > topJoin) {
                    return null;
                }
                return 1.0 - f.zc() + 0.2 * Math.min(f.elong(), 4) - Math.abs(f.side());
            default:
                return null;
        }
    }

    /** {@code seg24f.pick_pairs}: mirror pairs of one role, best first, none sharing a candidate. */
    static List<int[]> pickPairs(TreeSet<Integer> cands, Map<Integer, Feat> feats, String role, int nPairs, MeshDescribe.Desc d) {
        List<Integer> order = new ArrayList<>(cands);
        Map<Integer, Double> sc = new HashMap<>();
        List<Integer> ok = new ArrayList<>();
        for (int j : order) {
            Double v = roleScore(role, feats.get(j), d);
            sc.put(j, v);
            if (v != null) {
                ok.add(j);
            }
        }
        List<double[]> pairs = new ArrayList<>();
        for (int i = 0; i < ok.size(); i++) {
            for (int k = i + 1; k < ok.size(); k++) {
                int a = ok.get(i);
                int b = ok.get(k);
                Feat fa = feats.get(a);
                Feat fb = feats.get(b);
                if (fa.side() * fb.side() >= 0) {
                    continue;
                }
                if (Math.max(fa.size(), fb.size()) > 2.5 * Math.min(fa.size(), fb.size())) {
                    continue;
                }
                double cost = Math.abs(fa.side() + fb.side()) + Math.abs(fa.jy() - fb.jy()) + Math.abs(fa.jz() - fb.jz())
                    + 0.3 * Math.abs(Math.log((fa.size() + 1e-6) / (fb.size() + 1e-6)));
                pairs.add(new double[] {sc.get(a) + sc.get(b) - 2.0 * cost, a, b});
            }
        }
        pairs.sort((p, q) -> {
            for (int i = 0; i < 3; i++) {
                int c = Double.compare(q[i], p[i]);
                if (c != 0) {
                    return c;
                }
            }
            return 0;
        });
        Set<Integer> used = new java.util.HashSet<>();
        List<int[]> chosen = new ArrayList<>();
        for (double[] p : pairs) {
            if (chosen.size() >= nPairs) {
                break;
            }
            int a = (int) p[1];
            int b = (int) p[2];
            if (used.contains(a) || used.contains(b) || p[0] < 0) {
                continue;
            }
            chosen.add(new int[] {a, b});
            used.add(a);
            used.add(b);
        }
        return chosen;
    }

    /** Labels (1 body, 2 head, limbs from 3), their names, and each limb label's joint. */
    record Assign(int[] pl, LinkedHashMap<Integer, String> names, LinkedHashMap<Integer, double[]> pjoins) {
    }

    /** {@code seg24f.assign}: wings, legs, arms by pairs, a tail; the rest is trunk; then the head. */
    static Assign assign(boolean[] occ, MeshVolume.Shape s, int[] seg, LinkedHashMap<Integer, double[]> joins,
                         MeshDescribe.Desc d, String plan) {
        Frame[] fr = new Frame[1];
        LinkedHashMap<Integer, Feat> feats = features(occ, s, seg, joins, fr);
        Frame f = fr[0];
        // A Python set of segment labels. Its order decides only exact ties of a real-valued score (pairs, the tail),
        // and the labels number the voxel segments, not boxes, so ascending is as good as CPython's order and needs no
        // tie rule of its own: no creature has met such a tie.
        TreeSet<Integer> left = new TreeSet<>(feats.keySet());
        LinkedHashMap<Integer, String> roleOf = new LinkedHashMap<>();
        Set<String> planp = new LinkedHashSet<>(PLANS.get(plan));
        if (planp.contains("wing_l") && d.wings() >= 2) {
            for (int[] ab : pickPairs(left, feats, "wing", 1, d)) {
                for (int j : ab) {
                    roleOf.put(j, sideName("wing", feats.get(j)));
                }
            }
        }
        left.removeAll(roleOf.keySet());
        int nLegs = d.legsHidden() ? 0 : d.legs();
        if (planp.contains("leg_fl")) {
            List<int[]> pr = nLegs >= 4 ? pickPairs(left, feats, "leg", 2, d) : List.of();
            if (pr.size() == 2) {
                List<int[]> sorted = new ArrayList<>(pr);
                sorted.sort(Comparator.comparingDouble(ab -> -(feats.get(ab[0]).jz() + feats.get(ab[1]).jz())));
                String[] fb = {"f", "b"};
                for (int i = 0; i < 2; i++) {
                    for (int j : sorted.get(i)) {
                        roleOf.put(j, "leg_" + fb[i] + (feats.get(j).side() > 0 ? "l" : "r"));
                    }
                }
            } else if (pr.size() == 1) {
                for (int j : pr.get(0)) {
                    String fb = feats.get(j).jz() > 0 ? "f" : "b";
                    roleOf.put(j, "leg_" + fb + (feats.get(j).side() > 0 ? "l" : "r"));
                }
            }
        } else if (planp.contains("leg_l") && nLegs >= 2) {
            for (int[] ab : pickPairs(left, feats, "leg", 1, d)) {
                for (int j : ab) {
                    roleOf.put(j, sideName("leg", feats.get(j)));
                }
            }
        }
        left.removeAll(roleOf.keySet());
        if (planp.contains("arm_l") && d.arms() >= 2) {
            for (int[] ab : pickPairs(left, feats, "arm", 1, d)) {
                for (int j : ab) {
                    roleOf.put(j, sideName("arm", feats.get(j)));
                }
            }
        }
        left.removeAll(roleOf.keySet());
        if (planp.contains("tail") && d.tail()) {
            Integer best = null;
            double bestV = Double.NEGATIVE_INFINITY;
            for (int j : left) {
                Double v = roleScore("tail", feats.get(j), d);
                double vv = v == null || v == 0.0 ? -1e9 : v;     // Python's `score or -1e9`: 0.0 is falsy too
                if (best == null || vv > bestV) {
                    best = j;
                    bestV = vv;
                }
            }
            if (best != null && roleScore("tail", feats.get(best), d) != null) {
                roleOf.put(best, "tail");
            }
        }
        int[] pl = new int[seg.length];
        for (int i = 0; i < seg.length; i++) {
            pl[i] = seg[i] > 0 ? 1 : 0;
        }
        LinkedHashMap<Integer, String> names = new LinkedHashMap<>();
        names.put(1, "body");
        LinkedHashMap<Integer, double[]> pjoins = new LinkedHashMap<>();
        int k = 3;
        for (int j : new TreeSet<>(roleOf.keySet())) {
            for (int i = 0; i < seg.length; i++) {
                if (seg[i] == j) {
                    pl[i] = k;
                }
            }
            names.put(k, roleOf.get(j));
            pjoins.put(k, feats.get(j).joint());
            k++;
        }
        boolean[] trunk = new boolean[pl.length];
        int trunkN = 0;
        for (int i = 0; i < pl.length; i++) {
            trunk[i] = pl[i] == 1;
            if (trunk[i]) {
                trunkN++;
            }
        }
        boolean[] head = null;
        boolean upright = "biped".equals(plan) || "bird".equals(plan);
        if (planp.contains("head")) {
            List<boolean[]> parts = splitNeck(trunk, s);
            if (parts.size() == 2) {
                double[] ca = mean(where(parts.get(0)), s);
                double[] cb = mean(where(parts.get(1)), s);
                double ka = upright ? ca[1] : ca[2] + 0.5 * ca[1];
                double kb = upright ? cb[1] : cb[2] + 0.5 * cb[1];
                boolean[] h = ka > kb ? parts.get(0) : parts.get(1);
                double share = (double) count(h) / trunkN;
                if (0.05 <= share && share <= 0.6) {
                    head = h;
                }
            }
            if (head == null) {
                int[] tp = where(trunk);
                List<Integer> sel = new ArrayList<>();
                if (upright) {
                    double cut = f.y0() + 0.65 * f.h();
                    boolean anyArm = false;
                    double maxArm = Double.NEGATIVE_INFINITY;
                    for (Map.Entry<Integer, String> e : names.entrySet()) {
                        if (e.getValue().startsWith("arm")) {
                            anyArm = true;
                            maxArm = Math.max(maxArm, pjoins.get(e.getKey())[1]);
                        }
                    }
                    if (anyArm) {
                        cut = maxArm + 0.03 * f.h();
                    }
                    for (int p : tp) {
                        if (s.coords(p)[1] > cut) {
                            sel.add(p);
                        }
                    }
                } else {
                    double zcut = quantile(axisValues(tp, s, 2), 0.8);
                    for (int p : tp) {
                        if (s.coords(p)[2] > zcut) {
                            sel.add(p);
                        }
                    }
                }
                if (sel.size() >= 0.03 * tp.length) {
                    head = new boolean[pl.length];
                    for (int p : sel) {
                        head[p] = true;
                    }
                }
            }
        }
        if ("serpent".equals(plan)) {
            int[] tp = whereEq(pl, 1);
            double[] zs = axisValues(tp, s, 2);
            double q0 = quantile(zs, 0.2);
            double q1 = quantile(zs, 0.5);
            double q2 = quantile(zs, 0.8);
            String[] nm = {"tail", "body2", "body1", "head"};
            double[] los = {Double.NEGATIVE_INFINITY, q0, q1, q2};
            double[] his = {q0, q1, q2, Double.POSITIVE_INFINITY};
            for (int i = 0; i < 4; i++) {
                for (int p : tp) {
                    double z = s.coords(p)[2];
                    if (z > los[i] && z <= his[i]) {
                        pl[p] = 20 + i;
                    }
                }
                names.put(20 + i, nm[i]);
            }
            names.remove(1);
            head = null;
        }
        if (head != null) {
            for (int i = 0; i < pl.length; i++) {
                if (head[i]) {
                    pl[i] = 2;
                }
            }
            names.put(2, "head");
        }
        return new Assign(pl, names, pjoins);
    }

    private static String sideName(String base, Feat f) {
        return f.side() > 0 ? base + "_l" : base + "_r";
    }

    // ============================================================================================ the search (seg24g)

    record Best(String name, boolean[] oc, int[] pl, LinkedHashMap<Integer, String> names,
                LinkedHashMap<Integer, double[]> pjoins, Set<String> found, List<String> recut) {
    }

    /**
     * {@code seg24g.search}: the base segmentation, then (while the description wants parts not found) relaxed
     * thresholds and the solid opened at radius 1 and 2; the best that loses nothing. Then arms re-cut at the
     * shoulder jump. {@code tried} gets one row per variant.
     */
    static Best search(boolean[] occ, MeshVolume.Shape s, MeshDescribe.Desc d, String plan, JsonArray tried) {
        Set<String> want = expected(d, plan);
        String[] vn = {"base", "relaxed", "opened1", "opened2"};
        Best best = null;
        for (int vi = 0; vi < 4; vi++) {
            boolean[] oc = vi < 2 ? occ : MeshVolume.open(occ, s, vi - 1);
            Seg sg = vi == 1 ? narrow(oc, s, 0.85, 0.002) : narrow(oc, s, THIN, MIN_LIMB);
            int[] seg = sg.seg();
            if (oc != occ) {
                seg = fillRemoved(seg, occ, s);
            }
            Assign as = assign(occ, s, seg, sg.joins(), d, plan);
            Set<String> found = new TreeSet<>(as.names().values());
            found.retainAll(want);
            JsonObject row = new JsonObject();
            row.addProperty("variant", vn[vi]);
            row.add("found", strings(found));
            Set<String> missing = new TreeSet<>(want);
            missing.removeAll(found);
            row.add("missing", strings(missing));
            tried.add(row);
            if (best == null || (found.containsAll(best.found()) && found.size() > best.found().size())) {
                best = new Best(vn[vi], oc, as.pl(), as.names(), as.pjoins(), found, new ArrayList<>());
            }
            if (best.found().containsAll(want)) {
                break;
            }
        }
        LinkedHashMap<Integer, String> arms = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> e : best.names().entrySet()) {
            if (e.getValue().startsWith("arm")) {
                arms.put(e.getKey(), e.getValue());
            }
        }
        if (!arms.isEmpty()) {
            Seg g = segmentTreeG(best.oc(), s);
            splitFused(g.seg(), g.joins(), best.oc(), s);
            int[] seg2 = g.seg();
            if (best.oc() != occ) {
                seg2 = fillRemoved(seg2, occ, s);
            }
            Assign as2 = assign(occ, s, seg2, g.joins(), d, plan);
            Map<String, Integer> inv2 = new HashMap<>();
            for (Map.Entry<Integer, String> e : as2.names().entrySet()) {
                inv2.put(e.getValue(), e.getKey());
            }
            int[] pl = best.pl();
            for (Map.Entry<Integer, String> e : arms.entrySet()) {
                int k = e.getKey();
                Integer k2 = inv2.get(e.getValue());
                if (k2 == null) {
                    continue;
                }
                boolean[] nw = new boolean[pl.length];
                int nNew = 0;
                int nOld = 0;
                for (int i = 0; i < pl.length; i++) {
                    nw[i] = as2.pl()[i] == k2 && (pl[i] == 1 || pl[i] == k);
                    if (nw[i]) {
                        nNew++;
                    }
                    if (pl[i] == k) {
                        nOld++;
                    }
                }
                if (nNew < 0.5 * nOld) {
                    continue;
                }
                for (int i = 0; i < pl.length; i++) {
                    if (pl[i] == k && !nw[i]) {
                        pl[i] = 1;
                    }
                    if (nw[i]) {
                        pl[i] = k;
                    }
                }
                best.pjoins().put(k, as2.pjoins().get(k2));
                best.recut().add(e.getValue());
            }
        }
        return best;
    }

    private static JsonArray strings(Iterable<String> xs) {
        JsonArray a = new JsonArray();
        for (String x : xs) {
            a.add(x);
        }
        return a;
    }

    // ============================================================================================ C: boxes for a part

    /** {@code seg24g.fill_boxes}: greedy 1 px boxes over a part's voxels (a 2x2x2 cell at least half the part). */
    static List<JsonObject> fillBoxes(int[] pl, MeshVolume.Shape s, int k, double[] origin, JsonElement colour) {
        int cx = s.x() / 2;
        int cy = s.y() / 2;
        int cz = s.z() / 2;
        boolean[] cells = new boolean[cx * cy * cz];
        for (int i = 0; i < cx; i++) {
            for (int j = 0; j < cy; j++) {
                for (int l = 0; l < cz; l++) {
                    int n = 0;
                    for (int a = 0; a < 2; a++) {
                        for (int b = 0; b < 2; b++) {
                            for (int c = 0; c < 2; c++) {
                                if (pl[s.at(2 * i + a, 2 * j + b, 2 * l + c)] == k) {
                                    n++;
                                }
                            }
                        }
                    }
                    cells[(i * cy + j) * cz + l] = n >= 4;
                }
            }
        }
        int[] shp = {cx, cy, cz};
        boolean[] used = new boolean[cells.length];
        List<double[]> raw = new ArrayList<>();
        List<JsonObject> boxes = new ArrayList<>();
        for (int at = 0; at < cells.length; at++) {
            if (!cells[at]) {
                continue;
            }
            int[] c = {at / (cy * cz), (at / cz) % cy, at % cz};
            if (used[at] || boxes.size() >= 12) {
                continue;
            }
            int[] lo = c.clone();
            int[] hi = {c[0] + 1, c[1] + 1, c[2] + 1};
            for (int ax = 0; ax < 3; ax++) {
                while (true) {
                    int[] nhi = hi.clone();
                    nhi[ax]++;
                    if (nhi[ax] > shp[ax]) {
                        break;
                    }
                    boolean all = true;
                    boolean anyUsed = false;
                    for (int i = lo[0]; i < nhi[0] && all; i++) {
                        for (int j = lo[1]; j < nhi[1] && all; j++) {
                            for (int l = lo[2]; l < nhi[2]; l++) {
                                int q = (i * cy + j) * cz + l;
                                if (!cells[q]) {
                                    all = false;
                                    break;
                                }
                                if (used[q]) {
                                    anyUsed = true;
                                }
                            }
                        }
                    }
                    if (all && !anyUsed) {
                        hi = nhi;
                    } else {
                        break;
                    }
                }
            }
            for (int i = lo[0]; i < hi[0]; i++) {
                for (int j = lo[1]; j < hi[1]; j++) {
                    for (int l = lo[2]; l < hi[2]; l++) {
                        used[(i * cy + j) * cz + l] = true;
                    }
                }
            }
            double[] a = new double[3];
            double[] b = new double[3];
            for (int ax = 0; ax < 3; ax++) {
                a[ax] = origin[ax] + (lo[ax] * 2) * PITCH;
                b[ax] = origin[ax] + (hi[ax] * 2) * PITCH;
            }
            JsonObject bx = new JsonObject();
            bx.add("from", nums(round(-b[0], 2), round(a[1], 2), round(-b[2], 2)));
            bx.add("to", nums(round(-a[0], 2), round(b[1], 2), round(-a[2], 2)));
            bx.add("colour", colour == null ? null : colour.deepCopy());
            boxes.add(bx);
            raw.add(new double[] {round(-a[0], 2) - round(-b[0], 2), round(b[1], 2) - round(a[1], 2),
                round(-a[2], 2) - round(-b[2], 2)});
        }
        Integer[] o = new Integer[boxes.size()];
        for (int i = 0; i < o.length; i++) {
            o[i] = i;
        }
        Arrays.sort(o, Comparator.comparingDouble(i -> -(raw.get(i)[0] * raw.get(i)[1] * raw.get(i)[2])));
        List<JsonObject> out = new ArrayList<>();
        for (int i : o) {
            out.add(boxes.get(i));
        }
        return out;
    }

    static JsonArray nums(double... xs) {
        JsonArray a = new JsonArray();
        for (double x : xs) {
            a.add(x);
        }
        return a;
    }

    // ============================================================================================ run

    /** What the step made (the info {@code seg.json} holds). */
    public record Result(JsonObject info, int[] pl, MeshVolume.Shape shape, double[] origin) {
    }

    /**
     * {@code seg24g.run}: the parts of the creature in {@code dir} ({@code mesh_main.glb}, {@code main.sculpt.json};
     * {@code describe.json} reused when there, else Ember is asked through {@code describer} with the reference picture
     * or, without one, the wish's words {@code who}). Writes {@code seg.sculpt.json}, {@code seg.json},
     * {@code parts_field.npz} and {@code describe.json}.
     */
    public static Result run(Path dir, String who, MeshDescribe describer) throws IOException, InterruptedException {
        Path cache = dir.resolve("describe.json");
        JsonObject descJson;
        if (Files.exists(cache)) {
            descJson = JsonParser.parseString(Files.readString(cache)).getAsJsonObject();
        } else {
            Path img = null;
            for (String f : new String[] {"reference.png", "picture.png"}) {
                if (Files.exists(dir.resolve(f))) {
                    img = dir.resolve(f);
                    break;
                }
            }
            descJson = describer.describe(img, who);
            Files.writeString(cache, pretty(descJson));
        }
        return runWith(dir, descJson);
    }

    static Result runWith(Path dir, JsonObject descJson) throws IOException {
        MeshDescribe.Desc desc = MeshDescribe.Desc.of(descJson);
        String plan = planOf(desc);
        long t0 = System.nanoTime();
        MeshModel.Mesh m = placed(dir.resolve("mesh_main.glb"));
        MeshVolume.Solid sol = solid(m);
        boolean[] occ = sol.occ();
        MeshVolume.Shape s = sol.shape();
        double[] origin = sol.origin();
        JsonArray tried = new JsonArray();
        Best best = search(occ, s, desc, plan, tried);
        int[] pl = best.pl();
        LinkedHashMap<Integer, String> names = best.names();
        LinkedHashMap<Integer, double[]> pjoins = best.pjoins();
        double tGeo = (System.nanoTime() - t0) / 1e9;

        double[] edt = MeshVolume.edt(occ, s);
        LinkedHashMap<String, double[]> joints = new LinkedHashMap<>();
        JsonObject skin = new JsonObject();
        boolean hasBody = names.containsValue("body");
        for (Map.Entry<Integer, String> e : names.entrySet()) {
            int i = e.getKey();
            String nm = e.getValue();
            int[] mk = whereEq(pl, i);
            if (mk.length == 0) {
                continue;
            }
            double[] jj;
            if (pjoins.containsKey(i)) {
                jj = pjoins.get(i);
            } else if ("head".equals(nm)) {
                boolean[] mm = new boolean[pl.length];
                for (int f : mk) {
                    mm[f] = true;
                }
                boolean[] ring = MeshVolume.dilate(mm, s, MeshVolume.FACES, true);
                List<Integer> c = new ArrayList<>();
                for (int q = 0; q < pl.length; q++) {
                    if (ring[q] && pl[q] == 1) {
                        c.add(q);
                    }
                }
                jj = c.isEmpty() ? mean(mk, s) : mean(c.stream().mapToInt(Integer::intValue).toArray(), s);
            } else {
                jj = mean(mk, s);
            }
            joints.put(nm, toSculpt(origin, jj));
            if ("body".equals(nm) || "body1".equals(nm)) {
                continue;
            }
            double[] cm = mean(mk, s);
            double ax = cm[0] - jj[0];
            double ay = cm[1] - jj[1];
            double az = cm[2] - jj[2];
            double an = norm3(ax, ay, az);
            if (an == 0) {
                an = 1.0;
            }
            int[] ji = new int[3];
            int[] dims = {s.x(), s.y(), s.z()};
            for (int a = 0; a < 3; a++) {
                ji[a] = (int) Math.max(0, Math.min(dims[a] - 1, Math.rint(jj[a])));
            }
            double rj = Math.max(edt[s.at(ji[0], ji[1], ji[2])], 1.0);
            JsonObject sk = new JsonObject();
            double[] js = toSculpt(origin, jj);
            sk.add("joint", nums(round(js[0], 3), round(js[1], 3), round(js[2], 3)));
            sk.add("axis", nums(round(-(ax / an), 4), round(ay / an, 4), round(-(az / an), 4)));
            sk.addProperty("radius_px", round(rj * PITCH, 3));
            sk.addProperty("parent", hasBody ? "body" : "body1");
            skin.add(nm, sk);
        }

        // the proxy fit's boxes take the part their voxels vote for
        JsonObject sc = JsonParser.parseString(Files.readString(dir.resolve("main.sculpt.json"))).getAsJsonObject();
        List<JsonObject> shape = new ArrayList<>();
        List<JsonObject> decals = new ArrayList<>();
        for (JsonElement el : sc.getAsJsonArray("parts")) {
            JsonObject p = el.getAsJsonObject();
            (p.get("name").getAsString().contains("detail") ? decals : shape).add(p);
        }
        int[] filled = where(pl0(pl));
        double[] fp = new double[filled.length * 3];
        for (int i = 0; i < filled.length; i++) {
            int[] c = s.coords(filled[i]);
            fp[i * 3] = c[0];
            fp[i * 3 + 1] = c[1];
            fp[i * 3 + 2] = c[2];
        }
        MeshKdTree tree = new MeshKdTree(fp);
        int trunk = names.keySet().stream().min(Comparator.<Integer, Boolean>comparing(k -> !isBodyName(names.get(k)))
            .thenComparing(k -> k)).orElseThrow();
        for (JsonObject p : shape) {
            double[] a = vec(p.getAsJsonArray("from"));
            double[] b = vec(p.getAsJsonArray("to"));
            List<double[]> samples = new ArrayList<>();
            samples.add(new double[] {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2});
            double[] xs = {a[0] + .25 * (b[0] - a[0]), b[0] - .25 * (b[0] - a[0])};
            double[] ys = {a[1] + .25 * (b[1] - a[1]), b[1] - .25 * (b[1] - a[1])};
            double[] zs = {a[2] + .25 * (b[2] - a[2]), b[2] - .25 * (b[2] - a[2])};
            for (double x : xs) {
                for (double y : ys) {
                    for (double z : zs) {
                        samples.add(new double[] {x, y, z});
                    }
                }
            }
            List<Integer> got = new ArrayList<>();
            for (double[] smp : samples) {
                got.add(partAt(smp, origin, pl, s, tree, filled));
            }
            boolean straddles = a[0] < -1.5 && b[0] > 1.5;
            if (straddles) {
                List<Integer> g2 = new ArrayList<>();
                for (int g : got) {
                    g2.add(g >= 3 && "lr".indexOf(last(names.get(g))) >= 0 ? trunk : g);
                }
                got = g2;
            }
            final List<Integer> gotF = got;
            List<Integer> limbs = new ArrayList<>();
            for (int g : new TreeSet<>(got)) {
                if (g >= 3 && countOf(gotF, g) >= 3) {
                    limbs.add(g);
                }
            }
            int pick = voteWinner(limbs.isEmpty() ? new TreeSet<>(got) : limbs, g -> countOf(gotF, g), names, joints,
                samples.get(0));
            String part = names.get(pick);
            p.addProperty("part", part);
            p.add("pivot", round2(joints.get(part)));
        }
        // C: every part at least 3 boxes, filled from its own voxels
        JsonObject added = new JsonObject();
        for (Map.Entry<Integer, String> e : names.entrySet()) {
            int k = e.getKey();
            String nm = e.getValue();
            int have = 0;
            for (JsonObject p : shape) {
                if (nm.equals(str(p, "part"))) {
                    have++;
                }
            }
            if (have >= 3 || whereEq(pl, k).length == 0) {
                continue;
            }
            JsonElement nearCol = null;
            for (JsonObject p : shape) {
                if (nm.equals(str(p, "part"))) {
                    nearCol = p.get("colour");
                    break;
                }
            }
            if (!truthy(nearCol)) {
                nearCol = shape.get(0).has("colour") ? shape.get(0).get("colour") : new com.google.gson.JsonPrimitive("#888888");
            }
            List<JsonObject> nw = fillBoxes(pl, s, k, origin, nearCol);
            nw = nw.subList(0, Math.min(nw.size(), Math.max(0, 6 - have)));
            for (int i = 0; i < nw.size(); i++) {
                JsonObject bx = nw.get(i);
                bx.addProperty("name", nm + "_fill" + i);
                bx.addProperty("part", nm);
                bx.add("pivot", round2(joints.get(nm)));
                shape.add(bx);
            }
            added.addProperty(nm, nw.size());
        }
        // E: legs hidden under clothing become small boxes inside the skirt
        List<String> hidden = new ArrayList<>();
        if (desc.legsHidden() && "biped".equals(plan) && !names.containsValue("leg_l")) {
            int[] tp = where(pl0(pl));
            double[] tys = axisValues(tp, s, 1);
            double y0 = Arrays.stream(tys).min().orElse(0);
            double bigH = ptp(tys);
            List<Integer> low = new ArrayList<>();
            for (int i = 0; i < tp.length; i++) {
                if (tys[i] < y0 + 0.15 * bigH) {
                    low.add(tp[i]);
                }
            }
            int[] lowA = low.stream().mapToInt(Integer::intValue).toArray();
            double cxl = median(axisValues(lowA, s, 0));
            double czl = median(axisValues(lowA, s, 2));
            double wx = ptp(axisValues(lowA, s, 0));
            double hip = y0 + 0.42 * bigH;
            JsonElement col = shape.get(0).has("colour") ? shape.get(0).get("colour") : new com.google.gson.JsonPrimitive("#888888");
            Object[][] legs = {{"leg_l", 1}, {"leg_r", -1}};
            for (Object[] lg : legs) {
                String nm = (String) lg[0];
                int sx = (Integer) lg[1];
                double x = cxl + sx * 0.18 * wx;
                double[] js = toSculpt(origin, new double[] {x, hip, czl});
                double[] a = {origin[0] + (x - 2) * PITCH, origin[1] + y0 * PITCH, origin[2] + (czl - 2) * PITCH};
                double[] b = {origin[0] + (x + 2) * PITCH, origin[1] + hip * PITCH, origin[2] + (czl + 2) * PITCH};
                JsonObject bx = new JsonObject();
                bx.addProperty("name", nm + "_hidden");
                bx.addProperty("part", nm);
                bx.add("colour", col == null ? null : col.deepCopy());
                bx.add("pivot", round2(js));
                bx.add("from", nums(round(-b[0], 2), round(a[1], 2), round(-b[2], 2)));
                bx.add("to", nums(round(-a[0], 2), round(b[1], 2), round(-a[2], 2)));
                shape.add(bx);
                joints.put(nm, js);
                JsonObject sk = new JsonObject();
                sk.add("joint", nums(round(js[0], 3), round(js[1], 3), round(js[2], 3)));
                sk.add("axis", nums(0.0, -1.0, 0.0));
                sk.addProperty("radius_px", round(4 * PITCH, 3));
                sk.addProperty("parent", "body");
                sk.addProperty("hidden", true);
                sk.addProperty("hem_below_px", round((hip - y0) * PITCH, 3));
                sk.addProperty("half_width_px", round(0.3 * wx * PITCH, 3));
                skin.add(nm, sk);
                hidden.add(nm);
            }
        }
        double[][] cen = new double[shape.size()][];
        for (int i = 0; i < shape.size(); i++) {
            double[] a = vec(shape.get(i).getAsJsonArray("from"));
            double[] b = vec(shape.get(i).getAsJsonArray("to"));
            cen[i] = new double[] {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
        }
        for (JsonObject dd : decals) {
            double[] a = vec(dd.getAsJsonArray("from"));
            double[] b = vec(dd.getAsJsonArray("to"));
            double[] c = {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
            int bi = 0;
            double bd = Double.POSITIVE_INFINITY;
            for (int i = 0; i < cen.length; i++) {
                double dist = norm3(cen[i][0] - c[0], cen[i][1] - c[1], cen[i][2] - c[2]);
                if (dist < bd) {
                    bd = dist;
                    bi = i;
                }
            }
            dd.add("part", shape.get(bi).get("part").deepCopy());
            dd.add("pivot", shape.get(bi).get("pivot").deepCopy());
        }
        JsonArray parts = new JsonArray();
        shape.forEach(parts::add);
        decals.forEach(parts::add);
        sc.add("parts", parts);
        JsonObject jo = new JsonObject();
        for (Map.Entry<String, double[]> e : joints.entrySet()) {
            jo.add(e.getKey(), round2(e.getValue()));
        }
        sc.add("joints", jo);
        sc.addProperty("plan", plan);
        sc.addProperty("labeller", "seg24g");
        Files.writeString(dir.resolve("seg.sculpt.json"), pretty(sc));
        writeField(dir.resolve("parts_field.npz"), pl, s, origin, names);

        JsonObject info = new JsonObject();
        info.add("describe", descJson);
        info.addProperty("plan", plan);
        info.addProperty("variant", best.name());
        info.add("arms_recut", strings(best.recut()));
        info.add("tried", tried);
        info.addProperty("t_geometry_s", round(tGeo, 1));
        info.add("t_describe_s", descJson.has("seconds") ? descJson.get("seconds") : null);
        info.addProperty("t_name_s", 0.0);
        Set<String> allParts = new TreeSet<>(names.values());
        allParts.addAll(hidden);
        info.add("parts", strings(allParts));
        info.add("expected", strings(expected(desc, plan)));
        info.add("joints", jo);
        info.add("skin", skin);
        info.add("boxes_added", added);
        info.add("hidden_legs", strings(hidden));
        JsonObject nmj = new JsonObject();
        for (Map.Entry<Integer, String> e : names.entrySet()) {
            nmj.addProperty(String.valueOf(e.getKey()), e.getValue());
        }
        info.add("names", nmj);
        JsonObject bpp = new JsonObject();
        Map<String, Integer> counts = new java.util.TreeMap<>();
        for (JsonObject p : shape) {
            counts.merge(str(p, "part"), 1, Integer::sum);
        }
        counts.forEach(bpp::addProperty);
        info.add("boxes_per_part", bpp);
        Files.writeString(dir.resolve("seg.json"), pretty(info));
        return new Result(info, pl, s, origin);
    }

    private static boolean[] pl0(int[] pl) {
        boolean[] b = new boolean[pl.length];
        for (int i = 0; i < pl.length; i++) {
            b[i] = pl[i] > 0;
        }
        return b;
    }

    private static boolean isBodyName(String n) {
        return "body".equals(n) || "body1".equals(n) || "body2".equals(n);
    }

    private static char last(String s) {
        return s.charAt(s.length() - 1);
    }

    /**
     * The label a box's samples vote for: the most votes, and when votes TIE, the part whose joint (its pivot) is nearest
     * the box's centre (the tie rule), then the lower label. The prototype took the first of the tied
     * labels in CPython's set order ({@code max(set(got), key=got.count)}), an accident of the interpreter; any fixed
     * order would be as arbitrary, while the nearest joint is where the box would bend from. Only a tie can differ from
     * the prototype (on the spike's 17 creatures: one box of G1-bigdragon).
     */
    static int voteWinner(java.util.Collection<Integer> labels, java.util.function.ToIntFunction<Integer> votes,
                          Map<Integer, String> names, Map<String, double[]> joints, double[] centre) {
        int best = -1;
        int bv = -1;
        double bd = Double.POSITIVE_INFINITY;
        for (int g : new TreeSet<>(labels)) {
            int v = votes.applyAsInt(g);
            double d = jointDistance(joints.get(names.get(g)), centre);
            if (v > bv || (v == bv && d < bd)) {
                best = g;
                bv = v;
                bd = d;
            }
        }
        return best;
    }

    /** From a joint to a point; a part with no joint is never nearest. */
    static double jointDistance(double[] joint, double[] p) {
        return joint == null ? Double.POSITIVE_INFINITY : norm3(joint[0] - p[0], joint[1] - p[1], joint[2] - p[2]);
    }

    private static int countOf(List<Integer> l, int g) {
        int n = 0;
        for (int x : l) {
            if (x == g) {
                n++;
            }
        }
        return n;
    }

    private static boolean truthy(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return false;
        }
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            return !e.getAsString().isEmpty();
        }
        return true;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : null;
    }

    private static int partAt(double[] pt, double[] origin, int[] pl, MeshVolume.Shape s, MeshKdTree tree, int[] filled) {
        double[] q = {-pt[0], pt[1], -pt[2]};
        int[] i = new int[3];
        for (int a = 0; a < 3; a++) {
            i[a] = (int) Math.rint((q[a] - origin[a]) / PITCH);
        }
        if (s.inside(i[0], i[1], i[2]) && pl[s.at(i[0], i[1], i[2])] > 0) {
            return pl[s.at(i[0], i[1], i[2])];
        }
        int j = tree.nearest(i[0], i[1], i[2]);
        return pl[filled[j]];
    }

    private static double[] toSculpt(double[] origin, double[] v) {
        double wx = origin[0] + v[0] * PITCH;
        double wy = origin[1] + v[1] * PITCH;
        double wz = origin[2] + v[2] * PITCH;
        return new double[] {-wx, wy, -wz};
    }

    private static JsonArray round2(double[] v) {
        return nums(round(v[0], 2), round(v[1], 2), round(v[2], 2));
    }

    private static double[] vec(JsonArray a) {
        return new double[] {a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }

    static String pretty(JsonElement e) {
        Gson g = new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create();
        return g.toJson(e);
    }

    // ============================================================================================ parts_field.npz

    /** {@code np.savez_compressed(pl=uint8, origin, pitch, names=json)}, as {@link MeshCreature} reads it back. */
    static void writeField(Path file, int[] pl, MeshVolume.Shape s, double[] origin, Map<Integer, String> names)
        throws IOException {
        JsonObject nm = new JsonObject();
        for (Map.Entry<Integer, String> e : names.entrySet()) {
            nm.addProperty(String.valueOf(e.getKey()), e.getValue());
        }
        // json.dumps' spacing: {"1": "body", "3": "leg_l"}
        StringBuilder js = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<Integer, String> e : names.entrySet()) {
            if (!first) {
                js.append(", ");
            }
            first = false;
            js.append('"').append(e.getKey()).append("\": \"").append(e.getValue()).append('"');
        }
        js.append('}');
        byte[] plb = new byte[pl.length];
        for (int i = 0; i < pl.length; i++) {
            plb[i] = (byte) pl[i];
        }
        ByteBuffer ob = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        for (double o : origin) {
            ob.putDouble(o);
        }
        ByteBuffer pb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(PITCH);
        String str = js.toString();
        int[] cps = str.codePoints().toArray();
        ByteBuffer sb = ByteBuffer.allocate(cps.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int cp : cps) {
            sb.putInt(cp);
        }
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        try (OutputStream fo = Files.newOutputStream(tmp); ZipOutputStream z = new ZipOutputStream(fo)) {
            z.setLevel(java.util.zip.Deflater.DEFAULT_COMPRESSION);
            entry(z, "pl.npy", npy("|u1", "(" + s.x() + ", " + s.y() + ", " + s.z() + ")", plb));
            entry(z, "origin.npy", npy("<f8", "(3,)", ob.array()));
            entry(z, "pitch.npy", npy("<f8", "()", pb.array()));
            entry(z, "names.npy", npy("<U" + cps.length, "()", sb.array()));
        }
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static void entry(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    private static byte[] npy(String descr, String shape, byte[] data) {
        String h = "{'descr': '" + descr + "', 'fortran_order': False, 'shape': " + shape + ", }";
        int total = 10 + h.length() + 1;
        int pad = (64 - total % 64) % 64;
        StringBuilder hs = new StringBuilder(h);
        hs.append(" ".repeat(pad)).append('\n');
        byte[] hb = hs.toString().getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x93);
        out.writeBytes("NUMPY".getBytes(StandardCharsets.US_ASCII));
        out.write(1);
        out.write(0);
        out.write(hb.length & 0xff);
        out.write((hb.length >> 8) & 0xff);
        out.writeBytes(hb);
        out.writeBytes(data);
        return out.toByteArray();
    }
}
