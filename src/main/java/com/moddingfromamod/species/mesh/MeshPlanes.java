package com.moddingfromamod.species.mesh;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The V9 triangles step's surface rules, ports of the prototype's {@code trimesh24}: {@link #snapPlanes}
 * (nearly flat regions pressed onto their planes), {@link #features} (small contrasting colour patches: eyes, buttons),
 * {@link #paletteRegions} (k-means colour regions, small patches merged into their neighbours), and
 * {@link #nearestColour}. Judged against the Python by tolerance: the seeded parts (the sample
 * draws, k-means) are numpy's and scipy's draw for draw; a neighbour list's order differs, which moves sums by ulps.
 */
public final class MeshPlanes {

    private MeshPlanes() {
    }

    /** Per-face geometry: unit normals (zero for a degenerate face), areas, centres. */
    static final class Faces {
        final double[] n;
        final double[] area;
        final double[] centre;
        final int count;

        Faces(MeshModel.Mesh g) {
            count = g.faceCount();
            n = new double[count * 3];
            area = new double[count];
            centre = new double[count * 3];
            for (int i = 0; i < count; i++) {
                int a = g.f[i * 3] * 3;
                int b = g.f[i * 3 + 1] * 3;
                int c = g.f[i * 3 + 2] * 3;
                double e1x = g.v[b] - g.v[a];
                double e1y = g.v[b + 1] - g.v[a + 1];
                double e1z = g.v[b + 2] - g.v[a + 2];
                double e2x = g.v[c] - g.v[a];
                double e2y = g.v[c + 1] - g.v[a + 1];
                double e2z = g.v[c + 2] - g.v[a + 2];
                double cx = e1y * e2z - e1z * e2y;
                double cy = e1z * e2x - e1x * e2z;
                double cz = e1x * e2y - e1y * e2x;
                double len = Math.sqrt(cx * cx + cy * cy + cz * cz);
                if (len > 1e-12) {
                    n[i * 3] = cx / len;
                    n[i * 3 + 1] = cy / len;
                    n[i * 3 + 2] = cz / len;
                }
                area[i] = len / 2;
                for (int k = 0; k < 3; k++) {
                    centre[i * 3 + k] = (g.v[a + k] + g.v[b + k] + g.v[c + k]) / 3.0;
                }
            }
        }
    }

    /** trimesh's {@code face_adjacency} as neighbour lists: faces sharing an edge that exactly two faces use. */
    static int[][] neighbours(MeshModel.Mesh g) {
        int nf = g.faceCount();
        Map<Long, int[]> byEdge = new LinkedHashMap<>();
        for (int i = 0; i < nf; i++) {
            for (int k = 0; k < 3; k++) {
                int a = g.f[i * 3 + k];
                int b = g.f[i * 3 + (k + 1) % 3];
                long key = ((long) Math.min(a, b) << 32) | Math.max(a, b);
                int[] fs = byEdge.get(key);
                if (fs == null) {
                    byEdge.put(key, new int[]{i, -1, 1});
                } else {
                    if (fs[2] == 1) {
                        fs[1] = i;
                    }
                    fs[2]++;
                }
            }
        }
        List<List<Integer>> nb = new ArrayList<>(nf);
        for (int i = 0; i < nf; i++) {
            nb.add(new ArrayList<>(3));
        }
        for (int[] fs : byEdge.values()) {
            if (fs[2] == 2 && fs[0] != fs[1]) {
                nb.get(fs[0]).add(fs[1]);
                nb.get(fs[1]).add(fs[0]);
            }
        }
        int[][] out = new int[nf][];
        for (int i = 0; i < nf; i++) {
            out[i] = nb.get(i).stream().mapToInt(Integer::intValue).toArray();
        }
        return out;
    }

    /** A uniform grid over face centres for radius queries (cKDTree.query_ball_point, distance <= r). */
    static final class Grid {
        final double cell;
        final double[] pts;
        final Map<Long, int[]> cells = new HashMap<>();

        Grid(double[] pts, double cell) {
            this.cell = cell;
            this.pts = pts;
            Map<Long, List<Integer>> tmp = new HashMap<>();
            for (int i = 0; i < pts.length / 3; i++) {
                tmp.computeIfAbsent(key(cx(pts[i * 3]), cx(pts[i * 3 + 1]), cx(pts[i * 3 + 2])), k -> new ArrayList<>()).add(i);
            }
            tmp.forEach((k, l) -> cells.put(k, l.stream().mapToInt(Integer::intValue).toArray()));
        }

        long cx(double v) {
            return (long) Math.floor(v / cell);
        }

        static long key(long x, long y, long z) {
            return ((x & 0x1FFFFF) << 42) | ((y & 0x1FFFFF) << 21) | (z & 0x1FFFFF);
        }

        /** Every point within r of (x, y, z), in index order. */
        int[] within(double x, double y, double z, double r) {
            List<Integer> out = new ArrayList<>();
            long x0 = cx(x - r), x1 = cx(x + r), y0 = cx(y - r), y1 = cx(y + r), z0 = cx(z - r), z1 = cx(z + r);
            double r2 = r * r;
            for (long a = x0; a <= x1; a++) {
                for (long b = y0; b <= y1; b++) {
                    for (long c = z0; c <= z1; c++) {
                        int[] in = cells.get(key(a, b, c));
                        if (in == null) {
                            continue;
                        }
                        for (int i : in) {
                            double dx = pts[i * 3] - x, dy = pts[i * 3 + 1] - y, dz = pts[i * 3 + 2] - z;
                            if (dx * dx + dy * dy + dz * dz <= r2) {
                                out.add(i);
                            }
                        }
                    }
                }
            }
            int[] o = out.stream().mapToInt(Integer::intValue).toArray();
            Arrays.sort(o);
            return o;
        }
    }

    private static double median(double[] v) {
        double[] s = v.clone();
        Arrays.sort(s);
        int n = s.length;
        return n % 2 == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2.0;
    }

    /** What snapPlanes reports, as the prototype's info. */
    public record PlaneInfo(int planes, double share, int snapped) {
    }

    /**
     * {@code trimesh24.snap_planes} with the V9 settings (face_rgb given, flat_deg 15): planes found by distance from
     * up to 300 area-weighted samples a round (numpy's default_rng(3)), each grown over connected faces within 1.2 of
     * it, tilted under 60 degrees and of its hue; the largest kept if it covers 1% of the surface and is mostly flat;
     * up to 24 planes; then each vertex mostly on kept planes is moved to the mean of its projections onto them.
     */
    public static PlaneInfo snapPlanes(MeshModel.Mesh g, double[][] faceRgb, double flatDeg) {
        final double tol = 1.2, minShare = 0.01, tilt = 60, radius = 3.0, hueTol = 0.08;
        final int samples = 300, maxPlanes = 24;
        Faces F = new Faces(g);
        int nf = F.count;
        double total = NumpyRandom.sum(F.area);
        int[][] nb = neighbours(g);
        Grid tree = new Grid(F.centre, radius);
        boolean[] free = new boolean[nf];
        Arrays.fill(free, true);
        int[] planeOf = new int[nf];
        Arrays.fill(planeOf, -1);
        List<double[][]> planes = new ArrayList<>();
        double cosT = Math.cos(Math.toRadians(tilt));
        double[][] pr = new double[nf][3];
        double[] lt = new double[nf];
        boolean[] dark = new boolean[nf];
        boolean[] light = new boolean[nf];
        for (int i = 0; i < nf; i++) {
            double s = faceRgb[i][0] + faceRgb[i][1] + faceRgb[i][2];
            for (int k = 0; k < 3; k++) {
                pr[i][k] = faceRgb[i][k] / (s + 1e-6);
            }
            lt[i] = s;
            dark[i] = s < 150;
            light[i] = s > 640;
        }
        NumpyRandom.Generator rng = new NumpyRandom.Generator(3);
        int[] mark = new int[nf];
        int[] stack = new int[nf];
        int stamp = 0;
        for (int round = 0; round < maxPlanes; round++) {
            int[] cand = java.util.stream.IntStream.range(0, nf).filter(i -> free[i]).toArray();
            if (cand.length == 0) {
                break;
            }
            double[] ca = new double[cand.length];
            for (int i = 0; i < cand.length; i++) {
                ca[i] = F.area[cand[i]];
            }
            double cs = NumpyRandom.sum(ca);
            double[] p = new double[cand.length];
            for (int i = 0; i < cand.length; i++) {
                p[i] = ca[i] / cs;
            }
            int[] picks = rng.choice(cand, Math.min(samples, cand.length), p);
            double bestArea = -1;
            int[] best = null;
            for (int f0 : picks) {
                int[] near = tree.within(F.centre[f0 * 3], F.centre[f0 * 3 + 1], F.centre[f0 * 3 + 2], radius);
                double nx = 0, ny = 0, nz = 0;
                for (int i : near) {
                    nx += F.n[i * 3] * F.area[i];
                    ny += F.n[i * 3 + 1] * F.area[i];
                    nz += F.n[i * 3 + 2] * F.area[i];
                }
                double nl = Math.sqrt(nx * nx + ny * ny + nz * nz) + 1e-12;
                nx /= nl;
                ny /= nl;
                nz /= nl;
                double cx = F.centre[f0 * 3], cy = F.centre[f0 * 3 + 1], cz = F.centre[f0 * 3 + 2];
                double[] dom = new double[3];
                for (int k = 0; k < 3; k++) {
                    double[] col = new double[near.length];
                    for (int j = 0; j < near.length; j++) {
                        col[j] = pr[near[j]][k];
                    }
                    dom[k] = median(col);
                }
                double[] lts = new double[near.length];
                for (int j = 0; j < near.length; j++) {
                    lts[j] = lt[near[j]];
                }
                double dl = median(lts);
                boolean dDark = dl < 150;
                boolean dLight = dl > 640;
                // this try's test of a face, computed only for the faces its flood fill reaches (the prototype tested
                // every face on every try: same answers, a cost proportional to the mesh instead of the region)
                final double fnx = nx, fny = ny, fnz = nz;
                java.util.function.IntPredicate test = i -> {
                    if (!free[i]) {
                        return false;
                    }
                    double dist = (F.centre[i * 3] - cx) * fnx + (F.centre[i * 3 + 1] - cy) * fny + (F.centre[i * 3 + 2] - cz) * fnz;
                    double fdot = F.n[i * 3] * fnx + F.n[i * 3 + 1] * fny + F.n[i * 3 + 2] * fnz;
                    double hue = Math.abs(pr[i][0] - dom[0]) + Math.abs(pr[i][1] - dom[1]) + Math.abs(pr[i][2] - dom[2]);
                    return Math.abs(dist) < tol && fdot > cosT && hue < hueTol && dark[i] == dDark && light[i] == dLight;
                };
                if (!test.test(f0)) {
                    continue;
                }
                stamp++;
                List<Integer> comp = new ArrayList<>();
                int sp = 0;
                stack[sp++] = f0;
                mark[f0] = stamp;
                comp.add(f0);
                while (sp > 0) {
                    int x = stack[--sp];
                    for (int y : nb[x]) {
                        if (mark[y] != stamp && test.test(y)) {
                            mark[y] = stamp;
                            comp.add(y);
                            stack[sp++] = y;
                        }
                    }
                }
                double[] ar = new double[comp.size()];
                for (int i = 0; i < ar.length; i++) {
                    ar[i] = F.area[comp.get(i)];
                }
                double area = NumpyRandom.sum(ar);
                if (best == null || area > bestArea) {
                    bestArea = area;
                    best = comp.stream().mapToInt(Integer::intValue).toArray();
                }
            }
            if (best == null || bestArea < minShare * total) {
                break;
            }
            // flat means MOSTLY aligned: the area-weighted median tilt from the region's plane under flatDeg
            double n0x = 0, n0y = 0, n0z = 0;
            for (int i : best) {
                n0x += F.n[i * 3] * F.area[i];
                n0y += F.n[i * 3 + 1] * F.area[i];
                n0z += F.n[i * 3 + 2] * F.area[i];
            }
            double l0 = Math.sqrt(n0x * n0x + n0y * n0y + n0z * n0z) + 1e-12;
            n0x /= l0;
            n0y /= l0;
            n0z /= l0;
            int m = best.length;
            double[] ang = new double[m];
            Integer[] o = new Integer[m];
            for (int j = 0; j < m; j++) {
                int i = best[j];
                double d = F.n[i * 3] * n0x + F.n[i * 3 + 1] * n0y + F.n[i * 3 + 2] * n0z;
                ang[j] = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, d))));
                o[j] = j;
            }
            Arrays.sort(o, (a, b) -> Double.compare(ang[a], ang[b]));
            double[] cw = new double[m];
            double acc = 0;
            for (int j = 0; j < m; j++) {
                acc += F.area[best[o[j]]];
                cw[j] = acc;
            }
            double med = ang[o[NumpyRandom.searchsortedLeft(cw, cw[m - 1] / 2)]];
            if (med > flatDeg) {
                for (int i : best) {
                    free[i] = false;
                }
                continue;
            }
            // the least-squares plane of the region: the smallest eigenvector of its weighted scatter
            double ws = 0, px = 0, py = 0, pz = 0;
            for (int i : best) {
                ws += F.area[i];
                px += F.centre[i * 3] * F.area[i];
                py += F.centre[i * 3 + 1] * F.area[i];
                pz += F.centre[i * 3 + 2] * F.area[i];
            }
            double[] c = {px / ws, py / ws, pz / ws};
            double[][] S = new double[3][3];
            for (int i : best) {
                double[] dlt = {F.centre[i * 3] - c[0], F.centre[i * 3 + 1] - c[1], F.centre[i * 3 + 2] - c[2]};
                for (int a = 0; a < 3; a++) {
                    for (int b = 0; b < 3; b++) {
                        S[a][b] += F.area[i] * dlt[a] * dlt[b];
                    }
                }
            }
            double[] n = smallestEigenvector(S);
            double sx = 0, sy = 0, sz = 0;
            for (int i : best) {
                sx += F.n[i * 3] * F.area[i];
                sy += F.n[i * 3 + 1] * F.area[i];
                sz += F.n[i * 3 + 2] * F.area[i];
            }
            if (n[0] * sx + n[1] * sy + n[2] * sz < 0) {
                n = new double[]{-n[0], -n[1], -n[2]};
            }
            for (int i : best) {
                planeOf[i] = planes.size();
                free[i] = false;
            }
            planes.add(new double[][]{n, c});
        }
        // snap each vertex whose faces lie mostly on kept planes onto the mean of its projections
        int nv = g.vertexCount();
        List<List<Integer>> vf = new ArrayList<>(nv);
        for (int i = 0; i < nv; i++) {
            vf.add(new ArrayList<>(6));
        }
        for (int i = 0; i < nf; i++) {
            for (int k = 0; k < 3; k++) {
                vf.get(g.f[i * 3 + k]).add(i);
            }
        }
        double[] V = g.v.clone();
        int moved = 0;
        for (int vi = 0; vi < nv; vi++) {
            List<Integer> fs = vf.get(vi);
            java.util.TreeSet<Integer> on = new java.util.TreeSet<>();
            int onCount = 0;
            for (int f : fs) {
                if (planeOf[f] >= 0) {
                    onCount++;
                    on.add(planeOf[f]);
                }
            }
            if (onCount == 0 || onCount < 0.5 * fs.size()) {
                continue;
            }
            double ax = 0, ay = 0, az = 0;
            double x = V[vi * 3], y = V[vi * 3 + 1], z = V[vi * 3 + 2];
            for (int k : on) {
                double[] n = planes.get(k)[0];
                double[] c = planes.get(k)[1];
                double d = n[0] * (x - c[0]) + n[1] * (y - c[1]) + n[2] * (z - c[2]);
                ax += x - d * n[0];
                ay += y - d * n[1];
                az += z - d * n[2];
            }
            V[vi * 3] = ax / on.size();
            V[vi * 3 + 1] = ay / on.size();
            V[vi * 3 + 2] = az / on.size();
            moved++;
        }
        g.v = V;
        double onArea = 0;
        double[] oa = new double[nf];
        int k = 0;
        for (int i = 0; i < nf; i++) {
            if (planeOf[i] >= 0) {
                oa[k++] = F.area[i];
            }
        }
        onArea = NumpyRandom.sum(Arrays.copyOf(oa, k));
        return new PlaneInfo(planes.size(), onArea / total, moved);
    }

    /** The unit eigenvector of a symmetric 3x3 matrix with the smallest eigenvalue (Jacobi rotations). */
    static double[] smallestEigenvector(double[][] m) {
        double[][] a = {m[0].clone(), m[1].clone(), m[2].clone()};
        double[][] v = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int sweep = 0; sweep < 64; sweep++) {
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
                    double c = 1 / Math.sqrt(t * t + 1);
                    double s = t * c;
                    for (int r = 0; r < 3; r++) {
                        double arp = a[r][p], arq = a[r][q];
                        a[r][p] = c * arp - s * arq;
                        a[r][q] = s * arp + c * arq;
                    }
                    for (int r = 0; r < 3; r++) {
                        double apr = a[p][r], aqr = a[q][r];
                        a[p][r] = c * apr - s * aqr;
                        a[q][r] = s * apr + c * aqr;
                    }
                    for (int r = 0; r < 3; r++) {
                        double vrp = v[r][p], vrq = v[r][q];
                        v[r][p] = c * vrp - s * vrq;
                        v[r][q] = s * vrp + c * vrq;
                    }
                }
            }
        }
        int k = 0;
        for (int i = 1; i < 3; i++) {
            if (a[i][i] < a[k][k]) {
                k = i;
            }
        }
        double[] e = {v[0][k], v[1][k], v[2][k]};
        double l = Math.sqrt(e[0] * e[0] + e[1] * e[1] + e[2] * e[2]);
        return new double[]{e[0] / l, e[1] / l, e[2] / l};
    }

    /**
     * {@code trimesh24.features}: faces of small contrasting colour patches (eyes, pupils, buttons, logos): a connected
     * patch of one of 28 k-means colours under 1.5% of the surface whose mean colour differs from its surroundings' by
     * 0.22 or more.
     */
    public static boolean[] features(MeshModel.Mesh g, double[][] cols) {
        final int k = 28;
        final double maxShare = 0.015, minDe = 0.22;
        int nf = g.faceCount();
        double[][] lab = new double[nf][3];
        for (int i = 0; i < nf; i++) {
            for (int a = 0; a < 3; a++) {
                lab[i][a] = cols[i][a] / 255.0;
            }
        }
        int[] lbl = MeshKMeans.kmeans2(lab, k, 7).labels();
        Faces F = new Faces(g);
        int[][] nb = neighbours(g);
        double total = NumpyRandom.sum(F.area);
        boolean[] feat = new boolean[nf];
        boolean[] seen = new boolean[nf];
        int[] stack = new int[nf];
        for (int f0 = 0; f0 < nf; f0++) {
            if (seen[f0]) {
                continue;
            }
            List<Integer> comp = new ArrayList<>();
            int sp = 0;
            stack[sp++] = f0;
            seen[f0] = true;
            comp.add(f0);
            while (sp > 0) {
                int x = stack[--sp];
                for (int y : nb[x]) {
                    if (!seen[y] && lbl[y] == lbl[f0]) {
                        seen[y] = true;
                        comp.add(y);
                        stack[sp++] = y;
                    }
                }
            }
            double[] ar = new double[comp.size()];
            for (int i = 0; i < ar.length; i++) {
                ar[i] = F.area[comp.get(i)];
            }
            if (NumpyRandom.sum(ar) > maxShare * total) {
                continue;
            }
            double[] in = new double[3];
            double[] out = new double[3];
            int ring = 0;
            for (int x : comp) {
                for (int a = 0; a < 3; a++) {
                    in[a] += lab[x][a];
                }
                for (int y : nb[x]) {
                    if (lbl[y] != lbl[f0]) {
                        ring++;
                        for (int a = 0; a < 3; a++) {
                            out[a] += lab[y][a];
                        }
                    }
                }
            }
            if (ring == 0) {
                continue;
            }
            double d = 0;
            for (int a = 0; a < 3; a++) {
                double t = in[a] / comp.size() - out[a] / ring;
                d += t * t;
            }
            if (Math.sqrt(d) >= minDe) {
                for (int x : comp) {
                    feat[x] = true;
                }
            }
        }
        return feat;
    }

    /** Colour regions: each face's k-means label, and the palette (centres clipped to 0..1, times 255). */
    public record Regions(int[] labels, double[][] palette) {
    }

    /**
     * {@code trimesh24.palette_regions} (k 28 in V9): k-means labels, then up to 4 passes in which a connected patch
     * under 0.15% of the surface takes its surroundings' majority colour unless it contrasts by 0.35 or more (a pupil).
     */
    public static Regions paletteRegions(MeshModel.Mesh g, double[][] cols, int k) {
        final double minAreaShare = 0.0015, keepDe = 0.35;
        int nf = g.faceCount();
        double[][] lab = new double[nf][3];
        for (int i = 0; i < nf; i++) {
            for (int a = 0; a < 3; a++) {
                lab[i][a] = cols[i][a] / 255.0;
            }
        }
        MeshKMeans.Result km = MeshKMeans.kmeans2(lab, k, 7);
        int[] lbl = km.labels().clone();
        double[][] cent = km.centres();
        Faces F = new Faces(g);
        int[][] nb = neighbours(g);
        double total = NumpyRandom.sum(F.area);
        double minArea = minAreaShare * total;
        int[] stack = new int[nf];
        for (int pass = 0; pass < 4; pass++) {
            boolean[] seen = new boolean[nf];
            boolean changed = false;
            for (int f0 = 0; f0 < nf; f0++) {
                if (seen[f0]) {
                    continue;
                }
                List<Integer> comp = new ArrayList<>();
                int sp = 0;
                stack[sp++] = f0;
                seen[f0] = true;
                comp.add(f0);
                int me = lbl[f0];
                while (sp > 0) {
                    int x = stack[--sp];
                    for (int y : nb[x]) {
                        if (!seen[y] && lbl[y] == me) {
                            seen[y] = true;
                            comp.add(y);
                            stack[sp++] = y;
                        }
                    }
                }
                double[] ar = new double[comp.size()];
                for (int i = 0; i < ar.length; i++) {
                    ar[i] = F.area[comp.get(i)];
                }
                if (NumpyRandom.sum(ar) >= minArea) {
                    continue;
                }
                LinkedHashMap<Integer, Double> around = new LinkedHashMap<>();
                for (int x : comp) {
                    for (int y : nb[x]) {
                        if (lbl[y] != me) {
                            around.merge(lbl[y], F.area[y], Double::sum);
                        }
                    }
                }
                if (around.isEmpty()) {
                    continue;
                }
                int other = -1;
                double ov = Double.NEGATIVE_INFINITY;
                for (var e : around.entrySet()) {
                    if (e.getValue() > ov) {
                        ov = e.getValue();
                        other = e.getKey();
                    }
                }
                double d = 0;
                for (int a = 0; a < 3; a++) {
                    double t = cent[me][a] - cent[other][a];
                    d += t * t;
                }
                if (Math.sqrt(d) >= keepDe) {
                    continue;
                }
                for (int x : comp) {
                    lbl[x] = other;
                }
                changed = true;
            }
            if (!changed) {
                break;
            }
        }
        double[][] pal = new double[k][3];
        for (int j = 0; j < k; j++) {
            for (int a = 0; a < 3; a++) {
                pal[j][a] = Math.max(0, Math.min(1, cent[j][a])) * 255;
            }
        }
        return new Regions(lbl, pal);
    }

    /** {@code trimesh24.nearest_colour}: each triangle takes the colour of the source face whose centre is nearest its own. */
    public static double[][] nearestColour(MeshModel.Mesh src, double[][] srcCols, double[][][] tris) {
        Faces F = new Faces(src);
        double cell = 1.0;
        Grid grid = new Grid(F.centre, cell);
        double[][] out = new double[tris.length][];
        for (int t = 0; t < tris.length; t++) {
            double x = (tris[t][0][0] + tris[t][1][0] + tris[t][2][0]) / 3.0;
            double y = (tris[t][0][1] + tris[t][1][1] + tris[t][2][1]) / 3.0;
            double z = (tris[t][0][2] + tris[t][1][2] + tris[t][2][2]) / 3.0;
            int best = -1;
            double r = cell;
            while (best < 0) {
                double bd = Double.POSITIVE_INFINITY;
                for (int i : grid.within(x, y, z, r)) {
                    double dx = F.centre[i * 3] - x, dy = F.centre[i * 3 + 1] - y, dz = F.centre[i * 3 + 2] - z;
                    double d = dx * dx + dy * dy + dz * dz;
                    if (d < bd) {
                        bd = d;
                        best = i;
                    }
                }
                r *= 2;
            }
            out[t] = srcCols[best].clone();
        }
        return out;
    }
}
