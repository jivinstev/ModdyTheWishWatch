package com.moddingfromamod.species.mesh;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import static com.moddingfromamod.species.mesh.MeshBoxMath.cross;
import static com.moddingfromamod.species.mesh.MeshBoxMath.dot;
import static com.moddingfromamod.species.mesh.MeshBoxMath.name;
import static com.moddingfromamod.species.mesh.MeshBoxMath.norm;
import static com.moddingfromamod.species.mesh.MeshBoxMath.parent;
import static com.moddingfromamod.species.mesh.MeshBoxMath.vec;

/**
 * <b>The detailed creature's game steps</b> (in Java: a server needs no Python), the port of {@code hqmesh.game_steps}:
 * <ol>
 *   <li>the parts' joints become the pivots ({@code seg2.sculpt.json}: every unturned box of a part turns about its
 *       part's joint);</li>
 *   <li>{@code attach21 --fix}: a piece of boxes that touches nothing of the main piece (oriented boxes, grown by
 *       {@link #TOL}) moves, as one, straight into the nearest main box until it sinks {@link #OVERLAP21} px in
 *       ({@code final4.json});</li>
 *   <li>{@code attach23 --fix}: the same, by the GAME's rule (the core's {@code SculptConnectivity}, ported: axis-aligned
 *       rest bounds that share a face), each island moved by the game's own suggested move ({@code sculpt4.json}).</li>
 * </ol>
 * Then {@link MeshRig} rigs and sends it. Each step does what the Python does, decision for decision, and writes what
 * the Python writes (held to the Python's own files by {@code MeshGameStepsTest}).
 */
public final class MeshGameSteps {

    /** attach21's touch tolerance, px (its ATTACH_TOL default; the job never sets it). */
    static final double TOL = 0.25;
    static final double OVERLAP21 = 1.0;

    // attach23
    static final double TOUCH = 0.01;
    static final double CONTACT = 1.0;
    static final double OVERLAP = 1.0;
    static final double DETAIL = 8.0;

    private MeshGameSteps() {
    }

    /** What the game steps write: {@code seg2.sculpt.json}, {@code final4.json} (= rest4.json) and {@code sculpt4.json}. */
    public record Result(JsonObject seg2, JsonObject final4, JsonObject sculpt4, int moves21, int moves23) {
    }

    public static Result run(JsonObject segSculpt) {
        JsonObject named = mergeJoints(segSculpt);
        Attached a21 = attach21(named);
        Attached a23 = attach23(a21.sculpt(), false);
        return new Result(named, a21.sculpt(), a23.sculpt(), a21.moves(), a23.moves());
    }

    /** {@code hqmesh.game_steps}' merge: seg's joints are the pivots of every unturned box of a labelled part. */
    static JsonObject mergeJoints(JsonObject seg) {
        JsonObject named = seg.deepCopy();
        JsonObject segj = seg.getAsJsonObject("joints");
        JsonObject joints = new JsonObject();
        if (named.has("joints")) {
            for (Map.Entry<String, JsonElement> e : named.getAsJsonObject("joints").entrySet()) {
                joints.add(e.getKey(), segj.has(e.getKey()) ? segj.get(e.getKey()) : e.getValue());
            }
        }
        named.add("joints", joints);
        for (JsonElement e : named.getAsJsonArray("parts")) {
            JsonObject p = e.getAsJsonObject();
            JsonElement part = p.get("part");
            if (part != null && part.isJsonPrimitive() && part.getAsJsonPrimitive().isString()
                    && segj.has(part.getAsString()) && !truthy(p.get("rotation"))) {
                p.add("pivot", segj.get(part.getAsString()).deepCopy());
            }
        }
        return named;
    }

    /** Python truthiness of a JSON value (None, [], {}, 0, "" and false are false). */
    static boolean truthy(JsonElement e) {
        if (e == null || e.isJsonNull()) {
            return false;
        }
        if (e.isJsonArray()) {
            return !e.getAsJsonArray().isEmpty();
        }
        if (e.isJsonObject()) {
            return e.getAsJsonObject().size() > 0;
        }
        if (e.getAsJsonPrimitive().isBoolean()) {
            return e.getAsBoolean();
        }
        if (e.getAsJsonPrimitive().isNumber()) {
            return e.getAsDouble() != 0;
        }
        return !e.getAsString().isEmpty();
    }

    record Attached(JsonObject sculpt, int moves) {
    }

    // ================================================================== attach21

    /** An oriented box: centre, the three unit axes (columns of r), half sizes. */
    record Obb(double[] c, double[][] r, double[] h) {
    }

    /** attach21's {@code _rot}: the rotation (a list, or a dict of x, y, z) as an sxyz matrix. */
    private static double[][] rot21(JsonObject p) {
        JsonElement e = p.get("rotation");
        double[] r = new double[3];
        if (truthy(e)) {
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                r = new double[]{num(o, "x"), num(o, "y"), num(o, "z")};
            } else {
                r = vec(e);
            }
        }
        return MeshBoxMath.euler(Math.toRadians(r[0]), Math.toRadians(r[1]), Math.toRadians(r[2]));
    }

    private static double num(JsonObject o, String k) {
        return o.has(k) ? o.get(k).getAsDouble() : 0.0;
    }

    /** attach21's {@code worlds} (unbounded parent recursion, the pivot read as [0,0,0] only when missing). */
    static List<double[][]> worlds21(JsonArray parts) {
        Map<String, JsonObject> by = new LinkedHashMap<>();
        for (JsonElement e : parts) {
            by.put(name(e.getAsJsonObject()), e.getAsJsonObject());
        }
        Map<String, double[][]> memo = new HashMap<>();
        List<double[][]> out = new ArrayList<>();
        for (JsonElement e : parts) {
            out.add(world21(by, memo, e.getAsJsonObject(), new HashSet<>()));
        }
        return out;
    }

    private static double[][] world21(Map<String, JsonObject> by, Map<String, double[][]> memo, JsonObject p, Set<String> path) {
        String n = name(p);
        if (memo.containsKey(n)) {
            return memo.get(n);
        }
        if (!path.add(n)) {
            throw new IllegalArgumentException("attach21: a parent loop at " + n);
        }
        double[] piv = p.has("pivot") ? vec(p.get("pivot")) : new double[3];
        double[][] m = MeshBoxMath.mul(MeshBoxMath.mul(MeshBoxMath.translation(piv[0], piv[1], piv[2]), rot21(p)),
                MeshBoxMath.translation(-piv[0], -piv[1], -piv[2]));
        String par = parent(p);
        if (par != null && by.containsKey(par) && !par.equals(n)) {
            m = MeshBoxMath.mul(world21(by, memo, by.get(par), path), m);
        }
        memo.put(n, m);
        return m;
    }

    static List<Obb> obbs(JsonArray parts) {
        List<double[][]> w = worlds21(parts);
        List<Obb> out = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            JsonObject p = parts.get(i).getAsJsonObject();
            double inf = p.has("inflate") ? p.get("inflate").getAsDouble() : 0.0;
            double[] a = vec(p.get("from"));
            double[] b = vec(p.get("to"));
            double[] mid = new double[3];
            double[] h = new double[3];
            for (int k = 0; k < 3; k++) {
                a[k] -= inf;
                b[k] += inf;
                mid[k] = (a[k] + b[k]) / 2;
                h[k] = Math.abs(b[k] - a[k]) / 2;
            }
            double[][] m = w.get(i);
            double[] c = MeshBoxMath.point(m, mid);
            double[][] r = new double[3][3];
            for (int x = 0; x < 3; x++) {
                for (int y = 0; y < 3; y++) {
                    r[x][y] = m[x][y];
                }
            }
            out.add(new Obb(c, r, h));
        }
        return out;
    }

    private static double[] col(double[][] r, int i) {
        return new double[]{r[0][i], r[1][i], r[2][i]};
    }

    /** attach21's separating-axis test, each box grown by {@code grow} px. */
    static boolean touch(Obb a, Obb b, double grow) {
        double[] ha = new double[3];
        double[] hb = new double[3];
        for (int k = 0; k < 3; k++) {
            ha[k] = Math.max(a.h()[k] + grow, 0.01);
            hb[k] = Math.max(b.h()[k] + grow, 0.01);
        }
        List<double[]> axes = new ArrayList<>(15);
        for (int i = 0; i < 3; i++) {
            axes.add(col(a.r(), i));
        }
        for (int i = 0; i < 3; i++) {
            axes.add(col(b.r(), i));
        }
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                double[] x = cross(col(a.r(), i), col(b.r(), j));
                double n = norm(x);
                if (n > 1e-6) {
                    axes.add(new double[]{x[0] / n, x[1] / n, x[2] / n});
                }
            }
        }
        double[] d = {b.c()[0] - a.c()[0], b.c()[1] - a.c()[1], b.c()[2] - a.c()[2]};
        for (double[] ax : axes) {
            double ra = 0;
            double rb = 0;
            for (int k = 0; k < 3; k++) {
                ra += ha[k] * Math.abs(dot(ax, col(a.r(), k)));
            }
            for (int k = 0; k < 3; k++) {
                rb += hb[k] * Math.abs(dot(ax, col(b.r(), k)));
            }
            if (Math.abs(dot(ax, d)) > ra + rb) {
                return false;
            }
        }
        return true;
    }

    /** attach21's {@code pieces}: union-find over touching pairs, the groups by volume, largest first. */
    static List<List<Integer>> pieces(List<Obb> ob, double tol) {
        int n = ob.size();
        int[] root = new int[n];
        for (int i = 0; i < n; i++) {
            root[i] = i;
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (find(root, i) != find(root, j) && touch(ob.get(i), ob.get(j), tol / 2)) {
                    root[find(root, i)] = find(root, j);
                }
            }
        }
        Map<Integer, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            groups.computeIfAbsent(find(root, i), k -> new ArrayList<>()).add(i);
        }
        List<List<Integer>> gs = new ArrayList<>(groups.values());
        Map<List<Integer>, Double> vol = new HashMap<>();
        for (List<Integer> g : gs) {
            double v = 0;
            for (int i : g) {
                double[] h = ob.get(i).h();
                v += (h[0] * 2) * (h[1] * 2) * (h[2] * 2);
            }
            vol.put(g, v);
        }
        gs.sort(Comparator.comparingDouble((List<Integer> g) -> vol.get(g)).reversed());
        return gs;
    }

    private static int find(int[] root, int i) {
        while (root[i] != i) {
            root[i] = root[root[i]];
            i = root[i];
        }
        return i;
    }

    /** attach21's {@code gap}: the smallest growth at which group g touches main, and the nearest pair. */
    static double[] gap21(List<Obb> ob, List<Integer> g, List<Integer> main) {
        double[] best = null;
        for (int i : g) {
            for (int j : main) {
                if (touch(ob.get(i), ob.get(j), 32)) {
                    double lo = 0.0;
                    double hi = 32.0;
                    for (int it = 0; it < 20; it++) {
                        double mid = (lo + hi) / 2;
                        if (touch(ob.get(i), ob.get(j), mid / 2)) {
                            hi = mid;
                        } else {
                            lo = mid;
                        }
                    }
                    if (best == null || hi < best[0]) {
                        best = new double[]{hi, i, j};
                    }
                }
            }
        }
        return best;
    }

    private static double[] clampTo(Obb box, double[] q) {
        double[] local = MeshBoxMath.turnT(box.r(), new double[]{q[0] - box.c()[0], q[1] - box.c()[1], q[2] - box.c()[2]});
        for (int i = 0; i < 3; i++) {
            local[i] = Math.min(Math.max(local[i], -box.h()[i]), box.h()[i]);
        }
        double[] r = MeshBoxMath.turn(box.r(), local);
        return new double[]{box.c()[0] + r[0], box.c()[1] + r[1], box.c()[2] + r[2]};
    }

    /** attach21's {@code fix}. */
    static Attached attach21(JsonObject in) {
        JsonObject sculpt = in.deepCopy();
        JsonArray parts = sculpt.getAsJsonArray("parts");
        int moves = 0;
        for (int round = 0; round < 12; round++) {
            List<Obb> ob = obbs(parts);
            List<List<Integer>> gs = pieces(ob, TOL);
            if (gs.size() == 1) {
                break;
            }
            List<Integer> g = gs.get(1);
            double[] gp = gap21(ob, g, gs.get(0));
            if (gp == null) {
                break;
            }
            Obb a = ob.get((int) gp[1]);
            Obb b = ob.get((int) gp[2]);
            double[] p = a.c().clone();
            double[] q = null;
            for (int s = 0; s < 6; s++) {
                q = clampTo(b, p);
                p = clampTo(a, q);
            }
            q = clampTo(b, p);
            double[] v = {q[0] - p[0], q[1] - p[1], q[2] - p[2]};
            double dist = norm(v);
            if (dist < 1e-6) {
                v = new double[]{b.c()[0] - a.c()[0], b.c()[1] - a.c()[1], b.c()[2] - a.c()[2]};
                dist = norm(v);
            }
            for (int k = 0; k < 3; k++) {
                v[k] = v[k] / dist * (dist + OVERLAP21);
            }
            Set<String> names = new HashSet<>();
            for (int k : g) {
                names.add(name(parts.get(k).getAsJsonObject()));
            }
            List<double[][]> w = worlds21(parts);
            Map<String, Integer> idx = new HashMap<>();
            Map<String, JsonObject> by = new HashMap<>();
            for (int k = 0; k < parts.size(); k++) {
                JsonObject pk = parts.get(k).getAsJsonObject();
                idx.put(name(pk), k);
                by.put(name(pk), pk);
            }
            for (int k : g) {
                JsonObject part = parts.get(k).getAsJsonObject();
                JsonObject top = part;
                int hops = 0;
                while (parent(top) != null && names.contains(parent(top)) && !parent(top).equals(name(top))) {
                    top = by.get(parent(top));
                    if (++hops > 100_000) {
                        throw new IllegalArgumentException("attach21: a parent loop in a moved piece");
                    }
                }
                String par = parent(top);
                double[][] minv = (par != null && idx.containsKey(par)) ? MeshBoxMath.inv(w.get(idx.get(par))) : MeshBoxMath.eye();
                double[] local = MeshBoxMath.turn(minv, v);
                for (String key : new String[]{"from", "to", "pivot"}) {
                    if (part.has(key)) {
                        double[] old = vec(part.get(key));
                        double[] nw = new double[old.length];
                        for (int t = 0; t < old.length; t++) {
                            nw[t] = PyJson.npRound(old[t] + local[t], 2);       // np.float64: numpy's round
                        }
                        part.add(key, PyJson.floats(nw));
                    }
                }
            }
            moves++;
        }
        return new Attached(sculpt, moves);
    }

    // ================================================================== attach23 (the game's rule)

    /** attach23's {@code bounds}: each part's rest bounds (its corners through its world), {lo x3, hi x3}. */
    static double[][] bounds(JsonArray parts) {
        Map<String, double[][]> w = MeshBoxMath.worlds(parts);
        double[][] out = new double[parts.size()][];
        for (int i = 0; i < parts.size(); i++) {
            JsonObject p = parts.get(i).getAsJsonObject();
            double[][] e = MeshBoxMath.extent(MeshBoxMath.placed(w.get(name(p)), p));
            out[i] = new double[]{e[0][0], e[0][1], e[0][2], e[1][0], e[1][1], e[1][2]};
        }
        return out;
    }

    static boolean joined(double[] a, double[] b) {
        int faces = 0;
        for (int ax = 0; ax < 3; ax++) {
            double ov = Math.min(a[ax + 3], b[ax + 3]) - Math.max(a[ax], b[ax]);
            if (ov < -TOUCH) {
                return false;
            }
            if (ov >= CONTACT - TOUCH) {
                faces++;
            }
        }
        return faces >= 2;
    }

    static double gap(double[] a, double[] b) {
        double s = 0;
        for (int ax = 0; ax < 3; ax++) {
            double m = pyMax3(0, b[ax] - a[ax + 3], a[ax] - b[ax + 3]);
            s += m * m;
        }
        return Math.sqrt(s);
    }

    /** Python's {@code max(a, b, c)}: the first of equals. */
    private static double pyMax3(double a, double b, double c) {
        double m = a;
        if (b > m) {
            m = b;
        }
        if (c > m) {
            m = c;
        }
        return m;
    }

    static double vol(double[] b) {
        double v = Math.max(b[3] - b[0], 0);
        v *= Math.max(b[4] - b[1], 0);
        v *= Math.max(b[5] - b[2], 0);
        return v;
    }

    static double[] toward(double[] a, double[] b, double by) {
        double[] m = new double[3];
        for (int ax = 0; ax < 3; ax++) {
            double ov = Math.min(a[ax + 3], b[ax + 3]) - Math.max(a[ax], b[ax]);
            double need = pyMin3(by, a[ax + 3] - a[ax], b[ax + 3] - b[ax]);
            if (ov >= need - TOUCH) {
                continue;
            }
            boolean up = (a[ax] + a[ax + 3]) < (b[ax] + b[ax + 3]);
            m[ax] = up ? (b[ax] + need) - a[ax + 3] : (b[ax + 3] - need) - a[ax];
        }
        return m;
    }

    private static double pyMin3(double a, double b, double c) {
        double m = a;
        if (b < m) {
            m = b;
        }
        if (c < m) {
            m = c;
        }
        return m;
    }

    record Island(List<Integer> members, double gap, double[] move, int to) {
    }

    /** attach23's {@code islands}: every loose island but the main one and resting details, nearest first. */
    static List<Island> islands(JsonArray parts) {
        double[][] bx = bounds(parts);
        int n = bx.length;
        int[] comp = new int[n];
        java.util.Arrays.fill(comp, -1);
        int k = 0;
        for (int i = 0; i < n; i++) {
            if (comp[i] >= 0) {
                continue;
            }
            comp[i] = k;
            List<Integer> q = new ArrayList<>();
            q.add(i);
            while (!q.isEmpty()) {
                int a = q.remove(q.size() - 1);
                for (int b = 0; b < n; b++) {
                    if (comp[b] < 0 && joined(bx[a], bx[b])) {
                        comp[b] = k;
                        q.add(b);
                    }
                }
            }
            k++;
        }
        List<Island> out = new ArrayList<>();
        if (k == 1) {
            return out;
        }
        double[] v = new double[k];
        for (int i = 0; i < n; i++) {
            v[comp[i]] += vol(bx[i]);
        }
        int main = 0;
        for (int c = 1; c < k; c++) {
            if (v[c] > v[main]) {
                main = c;
            }
        }
        for (int c = 0; c < k; c++) {
            if (c == main) {
                continue;
            }
            List<Integer> members = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (comp[i] == c) {
                    members.add(i);
                }
            }
            double best = 1e9;
            int bi = -1;
            int bm = -1;
            for (int i : members) {
                for (int m = 0; m < n; m++) {
                    if (comp[m] == main) {
                        double g = gap(bx[i], bx[m]);
                        if (g < best) {
                            best = g;
                            bi = i;
                            bm = m;
                        }
                    }
                }
            }
            if (best <= TOUCH && v[c] <= DETAIL) {
                continue;
            }
            out.add(new Island(members, best, toward(bx[bi], bx[bm], OVERLAP), bm));
        }
        out.sort(Comparator.comparingDouble(Island::gap));
        return out;
    }

    /** attach23's {@code shift}: these parts move by world vector v as one piece (Python's round to 3 places). */
    static void shift(JsonArray parts, List<Integer> members, double[] v) {
        Set<String> names = new HashSet<>();
        for (int i : members) {
            names.add(name(parts.get(i).getAsJsonObject()));
        }
        Map<String, JsonObject> by = new HashMap<>();
        for (JsonElement e : parts) {
            by.put(name(e.getAsJsonObject()), e.getAsJsonObject());
        }
        Map<String, double[][]> w = MeshBoxMath.worlds(parts);
        for (int i : members) {
            JsonObject p = parts.get(i).getAsJsonObject();
            JsonObject top = p;
            int hops = 0;
            while (parent(top) != null && names.contains(parent(top)) && !parent(top).equals(name(top)) && hops < 64) {
                top = by.get(parent(top));
                hops++;
            }
            String par = parent(top);
            double[] loc = (par != null && by.containsKey(par)) ? MeshBoxMath.turn(MeshBoxMath.inv(w.get(par)), v)
                    : MeshBoxMath.turn(MeshBoxMath.eye(), v);
            for (String key : new String[]{"from", "to", "pivot"}) {
                if (p.has(key)) {
                    double[] old = vec(p.get(key));
                    double[] nw = new double[old.length];
                    for (int t = 0; t < old.length; t++) {
                        nw[t] = PyJson.round(old[t] + loc[t], 3);
                    }
                    p.add(key, PyJson.floats(nw));
                }
            }
        }
    }

    /** The game's reading: every coordinate to the nearest whole px, a half away from zero ({@code attach23.whole}, {@code draw_mcp.game_round}). */
    static void whole(JsonArray parts) {
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            for (String key : new String[]{"from", "to", "pivot"}) {
                if (p.has(key)) {
                    double[] old = vec(p.get(key));
                    double[] nw = new double[old.length];
                    for (int t = 0; t < old.length; t++) {
                        nw[t] = wholePx(old[t]);
                    }
                    p.add(key, PyJson.floats(nw));
                }
            }
        }
    }

    /** {@code np.sign}: 1, -1, or 0.0 (also for -0.0). */
    static double npSign(double v) {
        return v > 0 ? 1.0 : v < 0 ? -1.0 : 0.0;
    }

    static double wholePx(double v) {
        return Math.copySign(Math.floor(Math.abs(v) + 0.5), v);
    }

    /** attach23's {@code fix}: join every island by the game's rule ({@code wholePx}: in whole px, as the game reads it). */
    static Attached attach23(JsonObject in, boolean wholePx) {
        JsonObject sc = in.deepCopy();
        JsonArray parts = sc.getAsJsonArray("parts");
        int moves = 0;
        if (wholePx) {
            whole(parts);
        }
        for (int round = 0; round < 12; round++) {
            List<Island> isl = islands(parts);
            if (isl.isEmpty()) {
                break;
            }
            Island x = isl.get(0);
            double[] mv = x.move();
            if (mv[0] == 0 && mv[1] == 0 && mv[2] == 0) {
                break;
            }
            if (wholePx) {
                mv = new double[]{npSign(mv[0]) * Math.ceil(Math.abs(mv[0]) - 1e-9),
                        npSign(mv[1]) * Math.ceil(Math.abs(mv[1]) - 1e-9),
                        npSign(mv[2]) * Math.ceil(Math.abs(mv[2]) - 1e-9)};
            }
            shift(parts, x.members(), mv);
            if (wholePx) {
                whole(parts);
            }
            moves++;
        }
        return new Attached(sc, moves);
    }
}
