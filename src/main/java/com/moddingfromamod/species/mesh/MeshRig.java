package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.runtime.SculptConnectivity;

import static com.moddingfromamod.species.mesh.MeshBoxMath.name;
import static com.moddingfromamod.species.mesh.MeshBoxMath.parent;
import static com.moddingfromamod.species.mesh.MeshBoxMath.vec;
import static com.moddingfromamod.species.mesh.MeshGameSteps.truthy;

/**
 * <b>The detailed creature's rig and send</b> (in Java: a server needs no Python), the port of {@code hqmesh.rig_and_send}:
 * {@code meshrig24.rig} (a box turned past 90 degrees re-expressed as the same box; stray boxes given to the part
 * they touch most; per part one ROOT box named as the game animates it, every other box hanging from a touching box
 * of its part, every limb root from the body), then {@code sendfix23.as_sent} (centred into the game's range and its
 * texture atlas, whole px, thin details grown to 1 px, {@code namefix23}'s names, {@code attach23} in whole px, the
 * game's tilt convention, and the GAME's own one-piece check, {@code SculptConnectivity}, here in process where the
 * Python ran {@code rig23/JoinCheck} in a JVM of its own), then the job's stick drop (a box still turned past 90 is
 * dropped, its children re-hung). Writes {@code rig_sent4.json} and {@code sent4.json}, what {@link MeshSkeleton},
 * {@link MeshCreature} and the motion check read. Held to the Python's own files by {@code MeshGameStepsTest}.
 */
public final class MeshRig {

    /** meshrig24's contact tolerance (its MESHRIG_TOUCH default), px. */
    static final double RIG_TOUCH = 0.6;

    private MeshRig() {
    }

    public record Result(JsonObject rigSent, JsonObject sent, int sticksTurned, int reassigned, List<String> dropped,
                         List<String> names, int attachMoves, int joinMoves, boolean onePiece, double k) {
    }

    /**
     * The whole of {@code hqmesh.game_steps} and {@code rig_and_send} on a job's work folder: reads
     * {@code seg.sculpt.json} and {@code main.json}, writes {@code seg2.sculpt.json}, {@code seg2.json},
     * {@code final4.json}, {@code rest4.json}, {@code sculpt4.json}, {@code rig_sent4.json} and {@code sent4.json},
     * each byte for byte as the Python writes it.
     */
    public static Result runFolder(Path d) throws IOException {
        JsonObject seg = read(d.resolve("seg.sculpt.json"));
        write(d.resolve("seg2.json"), PyJson.dumps(read(d.resolve("main.json")), 1));
        MeshGameSteps.Result g = MeshGameSteps.run(seg);
        write(d.resolve("seg2.sculpt.json"), PyJson.dumps(g.seg2(), 1));
        write(d.resolve("final4.json"), PyJson.dumps(g.final4(), 1));
        write(d.resolve("rest4.json"), PyJson.dumps(g.final4(), 1));
        write(d.resolve("sculpt4.json"), PyJson.dumps(g.sculpt4(), -1));
        Result r = rigAndSend(g.sculpt4(), g.seg2());
        write(d.resolve("rig_sent4.json"), PyJson.dumps(r.rigSent(), 1));
        write(d.resolve("sent4.json"), PyJson.dumps(r.sent(), 1));
        return r;
    }

    private static JsonObject read(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static void write(Path p, String s) throws IOException {
        Files.writeString(p, s, StandardCharsets.UTF_8);
    }

    /** {@code hqmesh.rig_and_send}: rig, send, drop the sticks still turned past 90 degrees. */
    public static Result rigAndSend(JsonObject sculpt4, JsonObject named) {
        JsonObject joints = named.has("joints") && truthy(named.get("joints")) ? named.getAsJsonObject("joints") : new JsonObject();
        Rigged rg = rig(sculpt4, joints);
        Sent s = asSent(rg.sculpt());
        JsonObject sent = s.sculpt();
        List<String> dropped = dropSticks(sent);
        return new Result(rg.sculpt(), sent, rg.sticksTurned(), rg.reassigned(), dropped,
                s.names(), s.attachMoves(), s.joinMoves(), s.onePiece(), s.k());
    }

    /**
     * The job's stick drop ({@code hqmesh.rig_and_send}): a box still turned past 90 degrees on an axis after the send
     * is dropped, and whatever hung from it hangs from the dropped box's parent (or from nothing). Returns the dropped
     * names, sorted.
     */
    static List<String> dropSticks(JsonObject sent) {
        JsonArray parts = sent.getAsJsonArray("parts");
        Map<String, String> bad = new LinkedHashMap<>();
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            double worst = 0;
            JsonElement r = p.get("rotation");
            if (truthy(r)) {
                worst = Double.NEGATIVE_INFINITY;
                for (JsonElement x : r.getAsJsonArray()) {
                    worst = Math.max(worst, Math.abs(x.getAsDouble()));
                }
            }
            if (worst > 90) {
                bad.put(name(p), parent(p));
            }
        }
        if (!bad.isEmpty()) {
            JsonArray kept = new JsonArray();
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                int hops = 0;
                while (parent(p) != null && bad.containsKey(parent(p))) {
                    String up = bad.get(parent(p));
                    if (up == null) {
                        p.remove("parent");
                    } else {
                        p.addProperty("parent", up);
                    }
                    if (++hops > 100_000) {
                        throw new IllegalArgumentException("stick drop: a parent loop among the dropped sticks");
                    }
                }
            }
            for (JsonElement e : parts) {
                if (!bad.containsKey(name(e.getAsJsonObject()))) {
                    kept.add(e);
                }
            }
            sent.add("parts", kept);
        }
        return new ArrayList<>(new TreeSet<>(bad.keySet()));
    }

    // ================================================================== meshrig24.rig

    record Rigged(JsonObject sculpt, int sticksTurned, int reassigned) {
    }

    private static final Map<String, String> SIDED = Map.of("leg", "leg", "arm", "arm", "wing", "wing", "fin", "fin",
            "front_leg", "legF", "back_leg", "legB", "ear", "ear", "antenna", "antenna");

    /** meshrig24's {@code canon}: the name the game animates a part by, its side from x. */
    static String canon(String label, double x) {
        if (List.of("body", "head", "tail", "body1", "body2", "neck").contains(label)) {
            return label;
        }
        String base = label;
        for (String suf : new String[]{"_l", "_r", "_fl", "_fr", "_bl", "_br"}) {
            if (label.endsWith(suf)) {
                base = label.substring(0, label.length() - suf.length());
                if (suf.equals("_fl") || suf.equals("_fr")) {
                    base = "front_leg";
                } else if (suf.equals("_bl") || suf.equals("_br")) {
                    base = "back_leg";
                }
                break;
            }
        }
        String side = x > 0 ? "L" : "R";
        return SIDED.getOrDefault(base, base.replace("_", "")) + side;
    }

    /** World corners of a box with no parent. */
    static double[][] boxWorld(JsonObject p) {
        return MeshBoxMath.placed(MeshBoxMath.local(p), p);
    }

    private static final double[][][] HALF = {
            MeshBoxMath.eye(),
            MeshBoxMath.rotation(Math.PI, new double[]{1, 0, 0}),
            MeshBoxMath.rotation(Math.PI, new double[]{0, 1, 0}),
            MeshBoxMath.rotation(Math.PI, new double[]{0, 0, 1})};

    /** meshrig24's {@code euler_ok}: both sxyz solutions of a matrix, in degrees within [-180, 180). */
    static double[][] eulerOk(double[][] m) {
        double[] a = MeshBoxMath.eulerFrom(m);
        double[][] both = {a, {a[0] + Math.PI, Math.PI - a[1], a[2] + Math.PI}};
        double[][] out = new double[2][3];
        for (int s = 0; s < 2; s++) {
            for (int i = 0; i < 3; i++) {
                out[s][i] = PyJson.mod(Math.toDegrees(both[s][i]) + 180, 360) - 180;
            }
        }
        return out;
    }

    /** meshrig24's {@code fix_stick}: a box turned past 90 re-expressed as the same box within 90, about its centre. */
    static JsonObject fixStick(JsonObject p) {
        JsonElement r = p.get("rotation");
        if (!truthy(r)) {
            return null;
        }
        double worst0 = Double.NEGATIVE_INFINITY;
        for (JsonElement x : r.getAsJsonArray()) {
            worst0 = Math.max(worst0, Math.abs(x.getAsDouble()));
        }
        if (worst0 <= 90.0) {
            return null;
        }
        double[] a = vec(p.get("from"));
        double[] b = vec(p.get("to"));
        double[] c0 = new double[3];
        double[] h = new double[3];
        for (int k = 0; k < 3; k++) {
            c0[k] = (a[k] + b[k]) / 2;
            h[k] = (b[k] - a[k]) / 2;
        }
        double[][] m = MeshBoxMath.local(p);
        double[][] rot = new double[4][];
        for (int i = 0; i < 4; i++) {
            rot[i] = m[i].clone();
        }
        rot[0][3] = 0;
        rot[1][3] = 0;
        rot[2][3] = 0;
        double[] cw = MeshBoxMath.point(m, c0);
        double bestWorst = 0;
        double[] best = null;
        for (double[][] f : HALF) {
            for (double[] e : eulerOk(MeshBoxMath.mul(rot, f))) {
                double worst = Math.max(Math.max(Math.abs(e[0]), Math.abs(e[1])), Math.abs(e[2]));
                if (best == null || worst < bestWorst) {
                    bestWorst = worst;
                    best = e;
                }
            }
        }
        JsonObject q = p.deepCopy();
        q.add("rotation", PyJson.floats(PyJson.round(best[0], 3), PyJson.round(best[1], 3), PyJson.round(best[2], 3)));
        q.add("pivot", PyJson.floats(PyJson.round(cw[0], 4), PyJson.round(cw[1], 4), PyJson.round(cw[2], 4)));
        q.add("from", PyJson.floats(cw[0] - h[0], cw[1] - h[1], cw[2] - h[2]));
        q.add("to", PyJson.floats(cw[0] + h[0], cw[1] + h[1], cw[2] + h[2]));
        double[][] w0 = sortedRounded(boxWorld(p));
        double[][] w1 = sortedRounded(boxWorld(q));
        for (int i = 0; i < 8; i++) {
            for (int k = 0; k < 3; k++) {
                if (!(Math.abs(w0[i][k] - w1[i][k]) <= 2e-3 + 1e-5 * Math.abs(w1[i][k]))) {
                    return null;
                }
            }
        }
        return q;
    }

    private static double[][] sortedRounded(double[][] pts) {
        double[][] r = new double[pts.length][];
        for (int i = 0; i < pts.length; i++) {
            r[i] = new double[]{PyJson.npRound(pts[i][0], 3), PyJson.npRound(pts[i][1], 3), PyJson.npRound(pts[i][2], 3)};
        }
        java.util.Arrays.sort(r, (x, y) -> {
            for (int k = 0; k < 3; k++) {
                if (x[k] < y[k]) {
                    return -1;
                }
                if (x[k] > y[k]) {
                    return 1;
                }
            }
            return 0;
        });
        return r;
    }

    static boolean turned(JsonObject p) {
        JsonElement r = p.get("rotation");
        if (!truthy(r)) {
            return false;
        }
        for (JsonElement x : r.getAsJsonArray()) {
            if (Math.abs(x.getAsDouble()) > 0.01) {
                return true;
            }
        }
        return false;
    }

    private static boolean touching(double[][] b1, double[][] b2, double tol) {
        for (int k = 0; k < 3; k++) {
            if (!(b1[0][k] <= b2[1][k] + tol)) {
                return false;
            }
        }
        for (int k = 0; k < 3; k++) {
            if (!(b2[0][k] <= b1[1][k] + tol)) {
                return false;
            }
        }
        return true;
    }

    private static String label(JsonObject p) {
        return p.get("part").getAsString();
    }

    private static double volume(double[][] b) {
        return (b[1][0] - b[0][0]) * (b[1][1] - b[0][1]) * (b[1][2] - b[0][2]);
    }

    private static final class RigState {
        final List<JsonObject> parts;
        final double[][][] box;
        final List<List<Integer>> adj;
        final JsonObject joints;

        RigState(List<JsonObject> parts, double[][][] box, List<List<Integer>> adj, JsonObject joints) {
            this.parts = parts;
            this.box = box;
            this.adj = adj;
            this.joints = joints;
        }

        double[] joint(String label) {
            JsonElement j = joints.get(label);
            return j == null || j.isJsonNull() ? null : vec(j);
        }

        /** meshrig24's {@code root_of} (MESHRIG_ROOT=component, as the job runs it). */
        Integer rootOf(String label) {
            List<Integer> idx = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                if (label(parts.get(i)).equals(label)) {
                    idx.add(i);
                }
            }
            if (idx.isEmpty()) {
                return null;
            }
            double[] j = joint(label);
            if (j == null) {
                int best = idx.get(0);
                for (int i : idx) {
                    if (volume(box[i]) > volume(box[best]) || (volume(box[i]) == volume(box[best]) && boxOrder(box, i, best) < 0)) {
                        best = i;
                    }
                }
                return best;
            }
            TreeSet<Integer> left = new TreeSet<>(idx);
            List<List<Integer>> comps = new ArrayList<>();
            while (!left.isEmpty()) {
                int c0 = left.pollFirst();
                List<Integer> comp = new ArrayList<>();
                comp.add(c0);
                List<Integer> stack = new ArrayList<>();
                stack.add(c0);
                while (!stack.isEmpty()) {
                    int k = stack.remove(stack.size() - 1);
                    for (int m : adj.get(k)) {
                        if (left.contains(m)) {
                            left.remove(m);
                            comp.add(m);
                            stack.add(m);
                        }
                    }
                }
                comps.add(comp);
            }
            // the part's main piece: its biggest; of equal biggest pieces, the one nearest the part's joint (a piece the
            // joint lies in is at 0), then the nearest by box centre: never which piece the walk met first
            List<Integer> biggest = null;
            double[] bk = null;
            for (List<Integer> c : comps) {
                double[] key = {-c.size(), Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
                for (int i : c) {
                    key[1] = Math.min(key[1], clampedDistance(box[i], j));
                    key[2] = Math.min(key[2], centreDistance(box[i], j));
                }
                if (biggest == null || Arrays.compare(key, bk) < 0) {
                    biggest = c;
                    bk = key;
                }
            }
            idx = new ArrayList<>(biggest);
            idx.sort(null);
            List<Integer> flat = new ArrayList<>();
            for (int i : idx) {
                if (!turned(parts.get(i))) {
                    flat.add(i);
                }
            }
            if (flat.isEmpty()) {
                flat = idx;
            }
            List<Integer> inside = new ArrayList<>();
            for (int i : flat) {
                boolean in = true;
                for (int k = 0; k < 3; k++) {
                    if (!(box[i][0][k] - 0.5 <= j[k]) || !(j[k] <= box[i][1][k] + 0.5)) {
                        in = false;
                    }
                }
                if (in) {
                    inside.add(i);
                }
            }
            List<Integer> pool = inside.isEmpty() ? flat : inside;
            int best = -1;
            double bd = 0;
            for (int i : pool) {
                double[] d = new double[3];
                for (int k = 0; k < 3; k++) {
                    d[k] = (box[i][0][k] + box[i][1][k]) / 2 - j[k];
                }
                double n = MeshBoxMath.norm(d);
                if (best < 0 || n < bd || (n == bd && boxOrder(box, i, best) < 0)) {
                    best = i;
                    bd = n;
                }
            }
            return best;
        }

        /**
         * The part a stray box of {@code own} joins: the one most of the boxes it touches belong to; when votes TIE, the
         * part whose joint (pivot) is nearest the box's centre (a part with no joint: its main piece's centre), then the
         * name. {@code null} when it touches no other part.
         */
        String vote(int i, String own) {
            Map<String, Integer> votes = new java.util.TreeMap<>();
            for (int m : adj.get(i)) {
                String lm = label(parts.get(m));
                if (!lm.equals(own)) {
                    votes.merge(lm, 1, Integer::sum);
                }
            }
            String top = null;
            int tv = 0;
            double td = 0;
            double[] c = centre(box[i]);
            for (Map.Entry<String, Integer> v : votes.entrySet()) {
                if (top != null && v.getValue() < tv) {
                    continue;
                }
                double[] j = joint(v.getKey());
                if (j == null) {
                    Integer r = rootOf(v.getKey());
                    j = r == null ? null : centre(box[r]);
                }
                double d = j == null ? Double.POSITIVE_INFINITY : MeshBoxMath.norm(new double[]{j[0] - c[0], j[1] - c[1], j[2] - c[2]});
                if (top == null || v.getValue() > tv || d < td) {
                    top = v.getKey();
                    tv = v.getValue();
                    td = d;
                }
            }
            return top;
        }

        TreeSet<Integer> labelSet(String label) {
            TreeSet<Integer> s = new TreeSet<>();
            for (int i = 0; i < parts.size(); i++) {
                if (label(parts.get(i)).equals(label)) {
                    s.add(i);
                }
            }
            return s;
        }
    }

    private static double[] centre(double[][] b) {
        return new double[]{(b[0][0] + b[1][0]) / 2, (b[0][1] + b[1][1]) / 2, (b[0][2] + b[1][2]) / 2};
    }

    /** From a point to a box (0 inside it). */
    static double clampedDistance(double[][] b, double[] j) {
        double[] d = new double[3];
        for (int k = 0; k < 3; k++) {
            d[k] = Math.min(Math.max(j[k], b[0][k]), b[1][k]) - j[k];
        }
        return MeshBoxMath.norm(d);
    }

    /** From a point to a box's centre. */
    static double centreDistance(double[][] b, double[] j) {
        double[] c = centre(b);
        return MeshBoxMath.norm(new double[]{c[0] - j[0], c[1] - j[1], c[2] - j[2]});
    }

    /** The last tie-break between two boxes, by where they are (lowest corner, then highest), never by their index. */
    static int boxOrder(double[][][] box, int a, int b) {
        int c = Arrays.compare(box[a][0], box[b][0]);
        return c != 0 ? c : Arrays.compare(box[a][1], box[b][1]);
    }

    private static int centreOrder(double[][][] box, int a, int b, double[] j) {
        int c = Double.compare(centreDistance(box[a], j), centreDistance(box[b], j));
        return c != 0 ? c : boxOrder(box, a, b);
    }

    /** {@code idx - seen}, in ascending order. */
    private static List<Integer> minus(TreeSet<Integer> idx, Set<Integer> seen) {
        List<Integer> out = new ArrayList<>();
        for (int i : idx) {
            if (!seen.contains(i)) {
                out.add(i);
            }
        }
        return out;
    }

    /**
     * meshrig24's {@code rig}, decision for decision, except where the Python's answer was a TIE broken by the order
     * it walked a set of box indices (CPython's hash-table order, an accident of the interpreter; {@code left.pop()}
     * and {@code for i in idx - seen}). There the rig follows the tie rule: <b>the nearest pivot</b>.
     * <ul>
     *   <li>A part's main piece is its biggest connected piece; of equal biggest, the one nearest the part's joint (a
     *   piece the joint lies in first), then by box centre ({@link RigState#rootOf}). Its other pieces are strays.</li>
     *   <li>A stray joins the part most of the boxes it touches belong to; a tied vote goes to the part whose joint is
     *   nearest the stray's centre ({@link RigState#vote}).</li>
     *   <li>Strays decide nearest-first, in waves: all those touching another part at once, from the same state, then
     *   those that touched only them. The Python gave them away one by one in set order, so a stray's choice could
     *   depend on which neighbour was given away before it.</li>
     *   <li>A last tie between two boxes goes by where they are ({@link #boxOrder}), never by their index.</li>
     * </ul>
     * So the rig's parts and roots do not depend on the order of the input boxes ({@code MeshRigTieTest}). What still
     * follows input order is which box of a part hangs from which inside it (the breadth-first walk) and the
     * {@code pieceN} names, which move nothing: a part's boxes all move with its root. Where nothing tied, the output is
     * the Python's byte for byte ({@code MeshGameStepsTest}).
     */
    static Rigged rig(JsonObject sc, JsonObject joints) {
        JsonArray in = sc.getAsJsonArray("parts");
        List<JsonObject> parts = new ArrayList<>();
        int sticks = 0;
        int reassigned = 0;
        for (JsonElement e : in) {
            JsonObject p = e.getAsJsonObject().deepCopy();
            JsonObject q = fixStick(p);
            if (q != null) {
                p = q;
                sticks++;
            }
            parts.add(p);
        }
        for (JsonObject p : parts) {
            if (!truthy(p.get("part"))) {
                p.addProperty("part", "body");
            }
        }
        int n = parts.size();
        double[][][] box = new double[n][][];
        for (int i = 0; i < n; i++) {
            box[i] = MeshBoxMath.extent(boxWorld(parts.get(i)));
        }
        List<List<Integer>> adj = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            List<Integer> a = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                if (j != i && touching(box[i], box[j], RIG_TOUCH)) {
                    a.add(j);
                }
            }
            adj.add(a);
        }
        RigState st = new RigState(parts, box, adj, joints);

        for (int round = 0; round < 6; round++) {             // islands: a stray piece joins the part it touches most
            boolean changed = false;
            TreeSet<String> labels0 = new TreeSet<>();
            for (JsonObject p : parts) {
                labels0.add(label(p));
            }
            for (String label : labels0) {
                Integer r = st.rootOf(label);
                if (r == null) {
                    continue;
                }
                TreeSet<Integer> idx = st.labelSet(label);
                Set<Integer> seen = new HashSet<>();
                seen.add(r);
                List<Integer> stack = new ArrayList<>();
                stack.add(r);
                while (!stack.isEmpty()) {
                    int k = stack.remove(stack.size() - 1);
                    for (int m : adj.get(k)) {
                        if (idx.contains(m) && !seen.contains(m)) {
                            seen.add(m);
                            stack.add(m);
                        }
                    }
                }
                // the strays go nearest-first, in waves: those touching another part decide together, from the same
                // state; then those that touched only them; and so on. No stray's choice depends on its index.
                TreeSet<Integer> strays = new TreeSet<>(minus(idx, seen));
                while (!strays.isEmpty()) {
                    Map<Integer, String> wave = new LinkedHashMap<>();
                    for (int i : strays) {
                        String top = st.vote(i, label);
                        if (top != null) {
                            wave.put(i, top);
                        }
                    }
                    if (wave.isEmpty()) {
                        break;
                    }
                    for (Map.Entry<Integer, String> w : wave.entrySet()) {
                        parts.get(w.getKey()).addProperty("part", w.getValue());
                    }
                    strays.removeAll(wave.keySet());
                    reassigned += wave.size();
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }
        TreeSet<String> labelSet = new TreeSet<>();
        for (JsonObject p : parts) {
            labelSet.add(label(p));
        }
        List<String> labels = new ArrayList<>(labelSet);
        String bodyLabel = labels.contains("body") ? "body" : labels.contains("body1") ? "body1" : labels.get(0);
        Map<Integer, String> names = new LinkedHashMap<>();
        Map<String, Integer> roots = new LinkedHashMap<>();
        for (String label : labels) {
            int r = st.rootOf(label);
            List<Double> xs = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                if (label(parts.get(i)).equals(label)) {
                    xs.add((box[i][0][0] + box[i][1][0]) / 2);
                }
            }
            double mx = 0.0;
            if (!xs.isEmpty()) {
                double[] a = new double[xs.size()];
                for (int i = 0; i < a.length; i++) {
                    a[i] = xs.get(i);
                }
                mx = NumpyRandom.sum(a) / a.length;
            }
            String nm = canon(label, mx);
            while (names.containsValue(nm)) {
                nm += "2";
            }
            names.put(r, nm);
            roots.put(label, r);
        }
        Map<Integer, Integer> parent = new HashMap<>();
        for (String label : labels) {
            int r = roots.get(label);
            TreeSet<Integer> idx = st.labelSet(label);
            Set<Integer> seen = new HashSet<>();
            seen.add(r);
            List<Integer> queue = new ArrayList<>();
            queue.add(r);
            int head = 0;
            while (head < queue.size()) {
                int k0 = queue.get(head++);
                if (turned(parts.get(k0)) && k0 != r) {
                    continue;                                   // a turned box is a leaf
                }
                for (int m : adj.get(k0)) {
                    if (idx.contains(m) && !seen.contains(m)) {
                        seen.add(m);
                        parent.put(m, k0);
                        queue.add(m);
                    }
                }
            }
            for (int i : minus(idx, seen)) {
                parent.put(i, r);
            }
        }
        List<Integer> bodyIdx = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (label(parts.get(i)).equals(bodyLabel) && !turned(parts.get(i))) {
                bodyIdx.add(i);
            }
        }
        if (bodyIdx.isEmpty()) {
            bodyIdx.add(roots.get(bodyLabel));
        }
        for (String label : labels) {
            if (label.equals(bodyLabel)) {
                continue;
            }
            int r = roots.get(label);
            JsonElement je = joints.get(label);
            double[] j = truthy(je) ? vec(je)
                    : new double[]{(box[r][0][0] + box[r][1][0]) / 2, (box[r][0][1] + box[r][1][1]) / 2, (box[r][0][2] + box[r][1][2]) / 2};
            List<Integer> touch = new ArrayList<>();
            for (int i : bodyIdx) {
                if (adj.get(r).contains(i)) {
                    touch.add(i);
                }
            }
            if (touch.isEmpty()) {
                touch = bodyIdx;
            }
            int best = -1;
            double bd = 0;
            for (int i : touch) {                   // the body box nearest the joint; a tie (the joint in both): nearer centre
                double nn = clampedDistance(box[i], j);
                if (best < 0 || nn < bd || (nn == bd && centreOrder(box, i, best, j) < 0)) {
                    best = i;
                    bd = nn;
                }
            }
            parent.put(r, best);
        }
        Map<Integer, String> pname = new HashMap<>();
        int k = 0;
        for (int i = 0; i < n; i++) {
            if (names.containsKey(i)) {
                pname.put(i, names.get(i));
            } else {
                k++;
                pname.put(i, "piece" + k);
            }
        }
        JsonArray out = new JsonArray();
        for (int i = 0; i < n; i++) {
            JsonObject p = parts.get(i);
            String label = label(p);
            JsonObject q = new JsonObject();
            for (Map.Entry<String, JsonElement> e : p.entrySet()) {
                if (!e.getKey().equals("parent")) {
                    q.add(e.getKey(), e.getValue());
                }
            }
            q.addProperty("name", pname.get(i));
            JsonElement je = joints.get(label);
            if (i == roots.get(label) && je != null && !je.isJsonNull() && !truthy(q.get("rotation"))) {
                double[] j = vec(je);
                q.add("pivot", PyJson.floats(PyJson.round(j[0], 3), PyJson.round(j[1], 3), PyJson.round(j[2], 3)));
            }
            if (parent.containsKey(i)) {
                q.addProperty("parent", pname.get(parent.get(i)));
            }
            out.add(q);
        }
        JsonObject res = new JsonObject();
        for (Map.Entry<String, JsonElement> e : sc.entrySet()) {
            res.add(e.getKey(), e.getKey().equals("parts") ? out : e.getValue().deepCopy());
        }
        if (!res.has("parts")) {
            res.add("parts", out);
        }
        return new Rigged(res, sticks, reassigned);
    }

    // ================================================================== sendfix23.as_sent

    record Sent(JsonObject sculpt, double k, List<String> names, int attachMoves, int joinMoves, boolean onePiece) {
    }

    static Sent asSent(JsonObject sc) {
        JsonObject base = new JsonObject();
        base.add("parts", sc.getAsJsonArray("parts").deepCopy());
        double[] kOut = new double[1];
        JsonObject s = fitRange(base, kOut);
        gameRound(s.getAsJsonArray("parts"));
        thinGuard(s);
        List<String> nlog = new ArrayList<>();
        s = nameFix(s, nlog);
        MeshGameSteps.Attached a = MeshGameSteps.attach23(s, true);
        s = a.sculpt();
        gameRound(s.getAsJsonArray("parts"));
        toGame(s.getAsJsonArray("parts"));
        int[] joinMoves = new int[1];
        boolean one = gameJoin(s.getAsJsonArray("parts"), joinMoves);
        return new Sent(s, kOut[0], nlog, a.moves(), joinMoves[0], one);
    }

    /** draw_mcp's {@code fit_range}: centred (x and z on 0, feet on 0), shrunk into -64..128 and the texture atlas. */
    static JsonObject fitRange(JsonObject sc, double[] kOut) {
        final double lo = -64.0;
        final double hi = 128.0;
        final double margin = 0.97;
        double[][] b = MeshGameSteps.bounds(sc.getAsJsonArray("parts"));
        double[] mn = {b[0][0], b[0][1], b[0][2]};
        double[] mx = {b[0][3], b[0][4], b[0][5]};
        for (double[] r : b) {
            for (int k = 0; k < 3; k++) {
                mn[k] = MeshBoxMath.npMin(mn[k], r[k]);
                mx[k] = MeshBoxMath.npMax(mx[k], r[k + 3]);
            }
        }
        double[] off = {-(mn[0] + mx[0]) / 2, -mn[1], -(mn[2] + mx[2]) / 2};
        double[] half = {(mx[0] - mn[0]) / 2, (mx[1] - mn[1]) / 2, (mx[2] - mn[2]) / 2};
        double k = pyMin(1.0, margin * hi / pyMax(mx[1] - mn[1], 1e-6), margin * (-lo) / pyMax(half[0], 1e-6),
                margin * (-lo) / pyMax(half[2], 1e-6));
        JsonObject out = scaled(sc, off, k);
        while (!packs(out.getAsJsonArray("parts")) && k > 0.2) {
            k *= 0.9;
            out = scaled(sc, off, k);
        }
        kOut[0] = k;
        return out;
    }

    private static double pyMin(double... v) {
        double m = v[0];
        for (double x : v) {
            if (x < m) {
                m = x;
            }
        }
        return m;
    }

    private static double pyMax(double a, double b) {
        return b > a ? b : a;
    }

    private static JsonObject scaled(JsonObject sc, double[] off, double k) {
        JsonObject out = sc.deepCopy();
        for (JsonElement e : out.getAsJsonArray("parts")) {
            JsonObject p = e.getAsJsonObject();
            for (String key : new String[]{"from", "to", "pivot"}) {
                if (p.has(key)) {
                    double[] v = vec(p.get(key));
                    double[] nw = new double[v.length];
                    for (int i = 0; i < v.length; i++) {
                        nw[i] = PyJson.round((v[i] + off[i]) * k, 3);
                    }
                    p.add(key, PyJson.floats(nw));
                }
            }
        }
        return out;
    }

    /** draw_mcp's {@code packs}: the game's texture atlas holds every box's UV net (shelf packing, tallest first). */
    static boolean packs(JsonArray parts) {
        final int tpu = 4;
        List<long[]> nets = new ArrayList<>();
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            double[] f = vec(p.get("from"));
            double[] t = vec(p.get("to"));
            long w = PyJson.roundInt(Math.abs(t[0] - f[0]));
            long h = PyJson.roundInt(Math.abs(t[1] - f[1]));
            long d = PyJson.roundInt(Math.abs(t[2] - f[2]));
            nets.add(new long[]{(2 * d + 2 * w) * tpu, (d + h) * tpu});
        }
        nets.sort(Comparator.comparingLong((long[] x) -> -x[1]));
        for (int size : new int[]{32, 64, 128, 256, 512, 1024}) {
            long x = 0;
            long y = 0;
            long shelf = 0;
            boolean ok = true;
            for (long[] net : nets) {
                long w = net[0];
                long h = net[1];
                if (w > size) {
                    ok = false;
                    break;
                }
                if (x + w > size) {
                    x = 0;
                    y += shelf + 1;
                    shelf = 0;
                }
                if (y + h > size) {
                    ok = false;
                    break;
                }
                x += w + 1;
                shelf = Math.max(shelf, h);
            }
            if (ok) {
                return true;
            }
        }
        return false;
    }

    static void gameRound(JsonArray parts) {
        MeshGameSteps.whole(parts);
    }

    /** sendfix23's {@code thin_guard}: an axis thinner than 1 px grows to 1 px, away from its parent's centre. */
    static void thinGuard(JsonObject sc) {
        JsonArray parts = sc.getAsJsonArray("parts");
        Map<String, JsonObject> by = new HashMap<>();
        for (JsonElement e : parts) {
            by.put(name(e.getAsJsonObject()), e.getAsJsonObject());
        }
        JsonObject body = by.get("body");
        if (body == null || body.size() == 0) {
            body = null;
            double bv = 0;
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                double[] f = vec(p.get("from"));
                double[] t = vec(p.get("to"));
                double v = Math.abs(t[0] - f[0]) * Math.abs(t[1] - f[1]) * Math.abs(t[2] - f[2]);
                if (body == null || v > bv) {
                    body = p;
                    bv = v;
                }
            }
        }
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            double[] f = vec(p.get("from"));
            double[] t = vec(p.get("to"));
            double[] lo = new double[3];
            double[] hi = new double[3];
            for (int k = 0; k < 3; k++) {
                lo[k] = MeshBoxMath.npMin(f[k], t[k]);
                hi[k] = MeshBoxMath.npMax(f[k], t[k]);
            }
            String par = parent(p);
            JsonObject anchor = par == null ? null : by.get(par);
            if (anchor == null || anchor.size() == 0) {
                anchor = body;
            }
            if (anchor == p) {
                anchor = body;
            }
            double[] af = vec(anchor.get("from"));
            double[] at = vec(anchor.get("to"));
            boolean changed = false;
            for (int ax = 0; ax < 3; ax++) {
                double ac = (af[ax] + at[ax]) / 2;
                double pc = (lo[ax] + hi[ax]) / 2;
                if (hi[ax] - lo[ax] < 1.0) {
                    if (pc >= ac) {
                        hi[ax] = lo[ax] + 1.0;
                    } else {
                        lo[ax] = hi[ax] - 1.0;
                    }
                    changed = true;
                }
            }
            if (changed) {
                p.add("from", PyJson.floats(lo));
                p.add("to", PyJson.floats(hi));
            }
        }
    }

    /** sendfix23's {@code to_game}: the game turns Y and Z the other way, (rx, ry, rz) -> (rx, -ry, -rz). */
    static void toGame(JsonArray parts) {
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            JsonElement r = p.get("rotation");
            if (!truthy(r)) {
                continue;
            }
            JsonArray a = r.getAsJsonArray();
            JsonArray nw = new JsonArray();
            nw.add(a.get(0));
            nw.add(negOrZero(a.get(1)));
            nw.add(negOrZero(a.get(2)));
            p.add("rotation", nw);
        }
    }

    /** {@code -x if x else 0.0}: an int stays an int, a float a float. */
    private static JsonElement negOrZero(JsonElement x) {
        if (!truthy(x)) {
            return new JsonPrimitive(0.0);
        }
        if (PyJson.isInt(x)) {
            return new JsonPrimitive(new java.math.BigInteger(PyJson.number(x.getAsNumber())).negate());
        }
        return new JsonPrimitive(-x.getAsDouble());
    }

    /** gamejoin23's {@code _whole}: the nearest whole px, a half away from zero, and never 0 for a nonzero move. */
    static double whole(double v) {
        if (Math.abs(v) >= 0.5) {
            return Math.copySign(Math.floor(Math.abs(v) + 0.5), v);
        }
        return v != 0 ? Math.copySign(1.0, v) : 0.0;
    }

    /**
     * gamejoin23's {@code fix}: the GAME's one-piece check ({@code SculptConnectivity} on the parts as the game parses
     * them, the shape read uncapped), every island it would refuse moved by its own suggested move, until it calls the
     * creature one piece (8 rounds at most). Returns whether it does.
     */
    static boolean gameJoin(JsonArray parts, int[] movesOut) {
        int moves = 0;
        for (int round = 0; round < 8; round++) {
            SculptConnectivity.Result r = check(parts);
            if (r.onePiece()) {
                movesOut[0] = moves;
                return true;
            }
            SculptConnectivity.Island isl = r.islands().get(0);
            double[] mv = new double[3];
            for (int i = 0; i < 3; i++) {
                // the Python read the move as JoinCheck printed it (a float's text, read back as a double)
                mv[i] = whole(Double.parseDouble(Float.toString(isl.move()[i])));
            }
            Set<String> names = new HashSet<>(isl.parts());
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                if (!names.contains(name(p))) {
                    continue;
                }
                for (String key : new String[]{"from", "to", "pivot"}) {
                    if (p.has(key)) {
                        double[] v = vec(p.get(key));
                        double[] nw = new double[v.length];
                        for (int t = 0; t < v.length; t++) {
                            nw[t] = v[t] + mv[t];
                        }
                        p.add(key, PyJson.floats(nw));
                    }
                }
            }
            moves++;
        }
        movesOut[0] = moves;
        return check(parts).onePiece();
    }

    /** The parts as the game parses them: the JSON text the Python handed JoinCheck, read by the core's own parser. */
    private static SculptConnectivity.Result check(JsonArray parts) {
        JsonArray text = JsonParser.parseString(PyJson.dumps(parts, -1)).getAsJsonArray();
        List<CreatureSculpt.Part> parsed = CreatureSculpt.parseShapeParts(text);
        return SculptConnectivity.check(parsed);
    }

    // ================================================================== namefix23.fix (no description: the plate rule is skipped)

    private static final Pattern LIMB = Pattern.compile("leg|arm|paw|foot|feet|hoof|thigh|shin|limb", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARMY = Pattern.compile("arm|shoulder", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_ARM = Pattern.compile("armor|armour|armpit|farm|charm|harm|warm", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEGGY = Pattern.compile("leg|thigh|hip|haunch", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLAW = Pattern.compile("claw|toe|talon|nail", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOOTY = Pattern.compile("leg|foot|feet|paw|hoof|shoe|boot|sole|thigh|shin", Pattern.CASE_INSENSITIVE);

    private static boolean has(Pattern p, String s) {
        return s != null && p.matcher(s).find();
    }

    private static Map<String, double[][]> boxes(JsonArray parts) {
        Map<String, double[][]> w = MeshBoxMath.worlds(parts);
        Map<String, double[][]> out = new LinkedHashMap<>();
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            out.put(name(p), MeshBoxMath.extent(MeshBoxMath.placed(w.get(name(p)), p)));
        }
        return out;
    }

    private static Map<String, JsonObject> byName(JsonArray parts) {
        Map<String, JsonObject> by = new LinkedHashMap<>();
        for (JsonElement e : parts) {
            by.put(name(e.getAsJsonObject()), e.getAsJsonObject());
        }
        return by;
    }

    private static Set<String> chainDown(JsonArray parts, String root) {
        Map<String, List<String>> kids = new HashMap<>();
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            kids.computeIfAbsent(parent(p), x -> new ArrayList<>()).add(name(p));
        }
        Set<String> out = new HashSet<>();
        out.add(root);
        List<String> todo = new ArrayList<>();
        todo.add(root);
        while (!todo.isEmpty()) {
            for (String k : kids.getOrDefault(todo.remove(todo.size() - 1), List.of())) {
                if (out.add(k)) {
                    todo.add(k);
                }
            }
        }
        return out;
    }

    private static List<String> ancestors(Map<String, JsonObject> by, String name) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String n = parent(by.get(name));
        while (n != null && by.containsKey(n) && !seen.contains(n)) {
            seen.add(n);
            out.add(n);
            n = parent(by.get(n));
        }
        return out;
    }

    private static boolean rename(JsonArray parts, String old, String nw, List<String> log, String why) {
        if (old.equals(nw)) {
            return false;
        }
        for (JsonElement e : parts) {
            if (name(e.getAsJsonObject()).equals(nw)) {
                return false;
            }
        }
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            if (name(p).equals(old)) {
                p.addProperty("name", nw);
            }
            if (old.equals(parent(p))) {
                p.addProperty("parent", nw);
            }
        }
        log.add(why + ": " + old + " -> " + nw);
        return true;
    }

    /** namefix23's {@code fix(sc, desc=None)}: the names the game animates by, and toe claws lifted off the floor. */
    static JsonObject nameFix(JsonObject sc, List<String> log) {
        JsonObject out = sc.deepCopy();
        JsonArray parts = out.getAsJsonArray("parts");
        Map<String, JsonObject> by = byName(parts);
        Map<String, double[][]> bx = boxes(parts);
        double ground = Double.POSITIVE_INFINITY;
        for (double[][] b : bx.values()) {
            ground = Math.min(ground, b[0][1]);
        }
        JsonObject body = by.get("body");
        if (body == null || body.size() == 0) {
            body = by.get("torso");
        }
        if (body == null || body.size() == 0) {
            body = null;
            double bv = 0;
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                if (truthy(p.get("parent"))) {
                    continue;
                }
                double[][] b = bx.get(name(p));
                double v = (b[1][0] - b[0][0]) * (b[1][1] - b[0][1]) * (b[1][2] - b[0][2]);
                if (body == null || v > bv) {
                    body = p;
                    bv = v;
                }
            }
        }
        double[][] bb = bx.get(name(body));
        double[] blo = bb[0];
        double[] bhi = bb[1];
        double cx = (blo[0] + bhi[0]) / 2;

        // sole: a centred, wide limb-named part
        List<JsonObject> snapshot = new ArrayList<>();
        for (JsonElement e : parts) {
            snapshot.add(e.getAsJsonObject());
        }
        for (JsonObject sp : snapshot) {
            String n = name(sp);
            if (has(LIMB, n) && !has(NOT_ARM, n)) {
                double[][] b = bx.get(n);
                if (Math.abs((b[0][0] + b[1][0]) / 2 - cx) < 1.0 && (b[1][0] - b[0][0]) >= 0.5 * (bhi[0] - blo[0])) {
                    rename(parts, n, LIMB.matcher(n).replaceFirst("sole"), log, "sole");
                }
            }
        }
        by = byName(parts);
        bx = boxes(parts);

        for (Object[] sw : new Object[][]{{1, "armL"}, {-1, "armR"}}) {
            int s = (Integer) sw[0];
            String want = (String) sw[1];
            if (by.containsKey(want)) {
                continue;
            }
            List<String> tops = new ArrayList<>();
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                String n = name(p);
                String par = parent(p);
                boolean parentArm = par != null && !par.isEmpty() && has(ARMY, par) && !has(NOT_ARM, par);
                if (has(ARMY, n) && !has(NOT_ARM, n) && side(bx, n, cx) == s && !parentArm && !reachGround(parts, bx, n, ground)) {
                    tops.add(n);
                }
            }
            if (tops.size() == 1) {
                rename(parts, tops.get(0), want, log, "arm");
            }
            by = byName(parts);
            bx = boxes(parts);
        }
        for (Object[] sw : new Object[][]{{1, "legL"}, {-1, "legR"}}) {
            int s = (Integer) sw[0];
            String want = (String) sw[1];
            if (by.containsKey(want)) {
                continue;
            }
            List<String> tops = new ArrayList<>();
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                String n = name(p);
                String par = parent(p);
                boolean parentLeg = par != null && !par.isEmpty() && has(LEGGY, par);
                if (has(LEGGY, n) && side(bx, n, cx) == s && !parentLeg && !reachGround(parts, bx, n, ground)) {
                    tops.add(n);
                }
            }
            if (tops.size() == 1) {
                rename(parts, tops.get(0), want, log, "leg");
            }
            by = byName(parts);
            bx = boxes(parts);
        }

        // claws: the walk turns each leg 25 degrees about its hip; a claw that would dip past 2 px is lifted
        double stride = Math.toRadians(25.0);
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            String n = name(p);
            List<String> anc = new ArrayList<>();
            for (String a : ancestors(by, n)) {
                if (has(FOOTY, a)) {
                    anc.add(a);
                }
            }
            if (!(has(CLAW, n) && !anc.isEmpty())) {
                continue;
            }
            String top = anc.get(anc.size() - 1);
            double[][] tb = bx.get(top);
            double hipY = !top.equals(name(body)) ? pyMax(tb[1][1], blo[1]) : tb[1][1];
            double[] hip = {(tb[0][0] + tb[1][0]) / 2, hipY, (tb[0][2] + tb[1][2]) / 2};
            double[][] b = bx.get(n);
            double dip = 0.0;
            for (double ang : new double[]{stride, -stride}) {
                double c = StrictMath.cos(ang);
                double sn = StrictMath.sin(ang);
                double ymin = Double.POSITIVE_INFINITY;
                for (double x : new double[]{b[0][0], b[1][0]}) {
                    for (double y : new double[]{b[0][1], b[1][1]}) {
                        for (double z : new double[]{b[0][2], b[1][2]}) {
                            double yy = (y - hip[1]) * c - (z - hip[2]) * sn + hip[1];
                            ymin = Math.min(ymin, yy);
                        }
                    }
                }
                dip = pyMax(dip, ground - ymin);
            }
            if (dip > 2.0) {
                double lift = Math.min(2.0, Math.ceil(dip - 1.0));
                for (String k : new String[]{"from", "to", "pivot"}) {
                    if (p.has(k)) {
                        JsonArray a = p.getAsJsonArray(k);
                        JsonArray nw = new JsonArray();
                        nw.add(a.get(0));
                        nw.add(a.get(1).getAsDouble() + lift);
                        nw.add(a.get(2));
                        p.add(k, nw);
                    }
                }
                log.add(String.format(java.util.Locale.ROOT, "claw lifted %s px (walk dip ~%.1f px): %s",
                        lift == Math.rint(lift) ? Long.toString((long) lift) : Double.toString(lift), dip, n));
            }
        }
        return out;
    }

    private static int side(Map<String, double[][]> bx, String n, double cx) {
        double[][] b = bx.get(n);
        return (b[0][0] + b[1][0]) / 2 > cx ? 1 : -1;
    }

    private static boolean reachGround(JsonArray parts, Map<String, double[][]> bx, String n, double ground) {
        double m = Double.POSITIVE_INFINITY;
        for (String k : chainDown(parts, n)) {
            m = Math.min(m, bx.get(k)[0][1]);
        }
        return m <= ground + 1.5;
    }
}
