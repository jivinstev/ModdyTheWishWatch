package com.moddingfromamod.species.mesh;

import java.util.Arrays;

/**
 * scipy's {@code cKDTree} for 3D points, with its k = 1 query: the parts step gives each voxel to its nearest
 * skeleton point, and on a voxel grid many voxels are exactly as far from two points. scipy keeps the one its search
 * reaches first, so this is a port of its tree and its search, not just "a nearest neighbour": the build of
 * {@code ckdtree/src/build.cxx} (leaves of 16, compact boxes, the median split by {@code std::nth_element} with the
 * sliding-midpoint fallback) and the best-first search of {@code ckdtree/src/query.cxx}, with its own binary heap.
 *
 * <p>The median split's order inside each half is whatever {@code std::nth_element} leaves, so it depends on the C++
 * library scipy was compiled against. This follows LLVM's libc++ ({@code __algorithm/nth_element.h},
 * {@code partition.h}, {@code sort.h}: the macOS wheels the prototype ran on). Held to scipy by {@code MeshPartsTest}.
 *
 * <p>Parts of this file are a Java port of scipy's cKDTree, Copyright (c) 2001-2002 Enthought, Inc. 2003, SciPy
 * Developers (BSD-3-Clause), and of LLVM libc++'s nth_element and partition, the LLVM Project (Apache-2.0 with the LLVM
 * exception). Their licence texts are in {@code third_party/mesh-kdtree.LICENSE.txt}; row in THIRD_PARTY.md.
 */
final class MeshKdTree {

    private static final int LEAF = 16;

    private final double[] data;
    private final int[] idx;
    private final double[] rawMins = new double[3];
    private final double[] rawMaxes = new double[3];
    // nodes
    private int[] nStart = new int[64];
    private int[] nEnd = new int[64];
    private int[] nDim = new int[64];
    private double[] nSplit = new double[64];
    private int[] nLess = new int[64];
    private int[] nGreater = new int[64];
    private int nodes;

    /** The tree over {@code pts} (x, y, z per point). */
    MeshKdTree(double[] pts) {
        data = pts;
        int n = pts.length / 3;
        if (n == 0) {
            throw new IllegalArgumentException("no points");
        }
        idx = new int[n];
        for (int i = 0; i < n; i++) {
            idx[i] = i;
        }
        for (int a = 0; a < 3; a++) {
            rawMins[a] = Double.POSITIVE_INFINITY;
            rawMaxes[a] = Double.NEGATIVE_INFINITY;
        }
        for (int i = 0; i < n; i++) {
            for (int a = 0; a < 3; a++) {
                rawMins[a] = Math.min(rawMins[a], pts[i * 3 + a]);
                rawMaxes[a] = Math.max(rawMaxes[a], pts[i * 3 + a]);
            }
        }
        build(0, n, rawMaxes.clone(), rawMins.clone());
    }

    private int newNode() {
        if (nodes == nStart.length) {
            int c = nodes * 2;
            nStart = Arrays.copyOf(nStart, c);
            nEnd = Arrays.copyOf(nEnd, c);
            nDim = Arrays.copyOf(nDim, c);
            nSplit = Arrays.copyOf(nSplit, c);
            nLess = Arrays.copyOf(nLess, c);
            nGreater = Arrays.copyOf(nGreater, c);
        }
        return nodes++;
    }

    private int build(int start, int end, double[] maxes, double[] mins) {
        int node = newNode();
        nStart[node] = start;
        nEnd[node] = end;
        if (end - start <= LEAF) {
            nDim[node] = -1;
            return node;
        }
        int p0 = idx[start] * 3;
        for (int i = 0; i < 3; i++) {
            maxes[i] = data[p0 + i];
            mins[i] = data[p0 + i];
        }
        for (int j = start + 1; j < end; j++) {
            int q = idx[j] * 3;
            for (int i = 0; i < 3; i++) {
                double t = data[q + i];
                maxes[i] = maxes[i] > t ? maxes[i] : t;
                mins[i] = mins[i] < t ? mins[i] : t;
            }
        }
        int d = 0;
        double size = 0;
        for (int i = 0; i < 3; i++) {
            if (maxes[i] - mins[i] > size) {
                d = i;
                size = maxes[i] - mins[i];
            }
        }
        if (maxes[d] == mins[d]) {
            nDim[node] = -1;
            return node;
        }
        int nPoints = end - start;
        int mid = start + nPoints / 2;
        nthElement(start, mid, end, d);
        double split = data[idx[mid] * 3 + d];
        int p = partition(start, mid, d, split);
        if (p == start) {
            int minI = start;
            for (int i = start + 1; i < end; i++) {
                if (v(i, d) < v(minI, d)) {
                    minI = i;
                }
            }
            split = Math.nextUp(v(minI, d));
            p = partition(start, end, d, split);
        } else if (p == end) {
            int maxI = start;
            for (int i = start + 1; i < end; i++) {
                if (v(maxI, d) < v(i, d)) {
                    maxI = i;
                }
            }
            split = v(maxI, d);
            p = partition(start, end, d, split);
        }
        if (p == start || p == end) {
            throw new IllegalStateException("kd split failed");
        }
        int less = build(start, p, maxes, mins);
        int greater = build(p, end, maxes, mins);
        nLess[node] = less;
        nGreater[node] = greater;
        nDim[node] = d;
        nSplit[node] = split;
        return node;
    }

    private double v(int pos, int d) {
        return data[idx[pos] * 3 + d];
    }

    private void swap(int a, int b) {
        int t = idx[a];
        idx[a] = idx[b];
        idx[b] = t;
    }

    private boolean less(int a, int b, int d) {
        return v(a, d) < v(b, d);
    }

    /** libc++ {@code std::partition} (the bidirectional one): predicate {@code value < split}. Returns the cut. */
    private int partition(int first, int last, int d, double split) {
        while (true) {
            while (true) {
                if (first == last) {
                    return first;
                }
                if (!(v(first, d) < split)) {
                    break;
                }
                first++;
            }
            do {
                if (first == --last) {
                    return first;
                }
            } while (!(v(last, d) < split));
            swap(first, last);
            first++;
        }
    }

    /** libc++ {@code __sort3}: returns the swaps it made. */
    private int sort3(int x, int y, int z, int d) {
        int r = 0;
        if (!less(y, x, d)) {
            if (!less(z, y, d)) {
                return r;
            }
            swap(y, z);
            r = 1;
            if (less(y, x, d)) {
                swap(x, y);
                r = 2;
            }
            return r;
        }
        if (less(z, y, d)) {
            swap(x, z);
            return 1;
        }
        swap(x, y);
        r = 1;
        if (less(z, y, d)) {
            swap(y, z);
            r = 2;
        }
        return r;
    }

    private void selectionSort(int first, int last, int d) {
        int lm1 = last - 1;
        for (; first != lm1; first++) {
            int m = first;
            for (int i = first + 1; i < last; i++) {
                if (less(i, m, d)) {
                    m = i;
                }
            }
            if (m != first) {
                swap(first, m);
            }
        }
    }

    /** libc++ {@code std::nth_element} over idx[first, last), comparing coordinate d. */
    private void nthElement(int first, int nth, int last, int d) {
        final int limit = 7;
        while (true) {
            if (nth == last) {
                return;
            }
            int len = last - first;
            switch (len) {
                case 0:
                case 1:
                    return;
                case 2:
                    if (less(last - 1, first, d)) {
                        swap(first, last - 1);
                    }
                    return;
                case 3:
                    sort3(first, first + 1, last - 1, d);
                    return;
                default:
                    break;
            }
            if (len <= limit) {
                selectionSort(first, last, d);
                return;
            }
            int m = first + len / 2;
            int lm1 = last - 1;
            int nSwaps = sort3(first, m, lm1, d);
            int i = first;
            int j = lm1;
            boolean restart = false;
            if (!less(i, m, d)) {
                // find guard
                boolean guard = false;
                while (true) {
                    if (i == --j) {
                        break;
                    }
                    if (less(j, m, d)) {
                        guard = true;
                        break;
                    }
                }
                if (guard) {
                    swap(i, j);
                    nSwaps++;
                } else {
                    i++;
                    j = last;
                    if (!less(first, --j, d)) {
                        while (true) {
                            if (i == j) {
                                return;
                            } else if (less(first, i, d)) {
                                swap(i, j);
                                nSwaps++;
                                i++;
                                break;
                            }
                            i++;
                        }
                    }
                    if (i == j) {
                        return;
                    }
                    while (true) {
                        while (!less(first, i, d)) {
                            i++;
                        }
                        while (less(first, --j, d)) {
                            // scan down
                        }
                        if (i >= j) {
                            break;
                        }
                        swap(i, j);
                        nSwaps++;
                        i++;
                    }
                    if (nth < i) {
                        return;
                    }
                    first = i;
                    restart = true;
                }
            }
            if (restart) {
                continue;
            }
            i++;
            if (i < j) {
                while (true) {
                    while (less(i, m, d)) {
                        i++;
                    }
                    while (!less(--j, m, d)) {
                        // scan down
                    }
                    if (i >= j) {
                        break;
                    }
                    swap(i, j);
                    nSwaps++;
                    if (m == i) {
                        m = j;
                    }
                    i++;
                }
            }
            if (i != m && less(m, i, d)) {
                swap(i, m);
                nSwaps++;
            }
            if (nth == i) {
                return;
            }
            if (nSwaps == 0) {
                if (nth < i) {
                    j = m = first;
                    boolean sorted = false;
                    while (true) {
                        if (++j == i) {
                            sorted = true;
                            break;
                        }
                        if (less(j, m, d)) {
                            break;
                        }
                        m = j;
                    }
                    if (sorted) {
                        return;
                    }
                } else {
                    j = m = i;
                    boolean sorted = false;
                    while (true) {
                        if (++j == last) {
                            sorted = true;
                            break;
                        }
                        if (less(j, m, d)) {
                            break;
                        }
                        m = j;
                    }
                    if (sorted) {
                        return;
                    }
                }
            }
            if (nth < i) {
                last = i;
            } else {
                first = ++i;
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------- query

    // the search's state, reused query to query (a tree is used from one thread): node infos in a pool, and scipy's
    // own binary heap over pool indices (ties fall where its sift puts them)
    private int[] poolNode = new int[64];
    private double[] poolMin = new double[64];
    private double[] poolSide = new double[64 * 3];
    private int poolN;
    private double[] heapPr = new double[64];
    private int[] heapIt = new int[64];
    private int heapN;

    private int alloc() {
        if (poolN == poolNode.length) {
            int c = poolN * 2;
            poolNode = Arrays.copyOf(poolNode, c);
            poolMin = Arrays.copyOf(poolMin, c);
            poolSide = Arrays.copyOf(poolSide, c * 3);
        }
        return poolN++;
    }

    private void push(double p, int x) {
        if (heapN == heapPr.length) {
            heapPr = Arrays.copyOf(heapPr, heapN * 2 + 1);
            heapIt = Arrays.copyOf(heapIt, heapN * 2 + 1);
        }
        int i = heapN++;
        heapPr[i] = p;
        heapIt[i] = x;
        while (i > 0 && heapPr[i] < heapPr[(i - 1) / 2]) {
            int u = (i - 1) / 2;
            double tp = heapPr[u];
            int ti = heapIt[u];
            heapPr[u] = heapPr[i];
            heapIt[u] = heapIt[i];
            heapPr[i] = tp;
            heapIt[i] = ti;
            i = u;
        }
    }

    private int pop() {
        int top = heapIt[0];
        heapPr[0] = heapPr[heapN - 1];
        heapIt[0] = heapIt[heapN - 1];
        heapN--;
        int nn = heapN;
        int i = 0;
        int j = 1;
        int k = 2;
        while ((j < nn && heapPr[i] > heapPr[j]) || (k < nn && heapPr[i] > heapPr[k])) {
            int l = (k < nn && heapPr[j] > heapPr[k]) ? k : j;
            double tp = heapPr[l];
            int ti = heapIt[l];
            heapPr[l] = heapPr[i];
            heapIt[l] = heapIt[i];
            heapPr[i] = tp;
            heapIt[i] = ti;
            i = l;
            j = 2 * i + 1;
            k = 2 * i + 2;
        }
        return top;
    }

    /**
     * The index of the point nearest (x, y, z), as {@code cKDTree.query(x)[1]}: scipy's search step for step, so of
     * points equally near it returns the one scipy returns.
     */
    int nearest(double x0, double x1, double x2) {
        double[] x = {x0, x1, x2};
        poolN = 0;
        heapN = 0;
        int ni1 = alloc();
        poolNode[ni1] = 0;
        poolMin[ni1] = 0;
        for (int i = 0; i < 3; i++) {
            double s = 0;
            double t = x[i] - rawMaxes[i];
            if (t > s) {
                s = t;
            } else {
                t = rawMins[i] - x[i];
                if (t > s) {
                    s = t;
                }
            }
            s = s * s;
            poolSide[ni1 * 3 + i] = 0;
            poolMin[ni1] += s - poolSide[ni1 * 3 + i];
            poolSide[ni1 * 3 + i] = s;
        }
        double ub = Double.POSITIVE_INFINITY;
        int best = -1;
        while (true) {
            int node = poolNode[ni1];
            if (nDim[node] == -1) {
                for (int i = nStart[node]; i < nEnd[node]; i++) {
                    int p = idx[i] * 3;
                    double s = 0;
                    double dd = data[p] - x0;
                    s += dd * dd;
                    dd = data[p + 1] - x1;
                    s += dd * dd;
                    dd = data[p + 2] - x2;
                    s += dd * dd;
                    if (s < ub) {
                        best = idx[i];
                        ub = s;
                    }
                }
                if (heapN == 0) {
                    break;
                }
                ni1 = pop();
            } else {
                if (poolMin[ni1] > ub) {
                    break;
                }
                int sd = nDim[node];
                double split = nSplit[node];
                int ni2 = alloc();
                poolMin[ni2] = poolMin[ni1];
                System.arraycopy(poolSide, ni1 * 3, poolSide, ni2 * 3, 3);
                double side;
                if (x[sd] < split) {
                    poolNode[ni1] = nLess[node];
                    poolNode[ni2] = nGreater[node];
                    side = split - x[sd];
                } else {
                    poolNode[ni1] = nGreater[node];
                    poolNode[ni2] = nLess[node];
                    side = x[sd] - split;
                }
                side = side * side;
                poolMin[ni2] += side - poolSide[ni2 * 3 + sd];
                poolSide[ni2 * 3 + sd] = side;
                if (poolMin[ni1] > poolMin[ni2]) {
                    int t = ni1;
                    ni1 = ni2;
                    ni2 = t;
                }
                if (poolMin[ni2] <= ub) {
                    push(poolMin[ni2], ni2);
                }
            }
        }
        return best;
    }

    /**
     * {@code cKDTree.query(x)[0]}: the distance to the nearest point. A distance does not depend on which of equally
     * near points is found, so this is a plain depth-first search; each point's squared distance is summed as scipy
     * sums it, and a box is skipped only when its own squared distance, summed the same way, is larger than the best
     * so far (a lower bound that rounding cannot push past a point inside it).
     */
    double distance(double x, double y, double z) {
        double[] q = {x, y, z};
        double[] side = new double[3];
        for (int i = 0; i < 3; i++) {
            double s = q[i] < rawMins[i] ? rawMins[i] - q[i] : q[i] > rawMaxes[i] ? q[i] - rawMaxes[i] : 0;
            side[i] = s * s;
        }
        double[] best = {Double.POSITIVE_INFINITY};
        descend(0, q, side[0], side[1], side[2], best);
        return Math.sqrt(best[0]);
    }

    private void descend(int node, double[] q, double s0, double s1, double s2, double[] best) {
        double b = 0;
        b += s0;
        b += s1;
        b += s2;
        if (b > best[0]) {
            return;
        }
        if (nDim[node] == -1) {
            double x = q[0];
            double y = q[1];
            double z = q[2];
            for (int i = nStart[node]; i < nEnd[node]; i++) {
                int p = idx[i] * 3;
                double s = 0;
                double dd = data[p] - x;
                s += dd * dd;
                dd = data[p + 1] - y;
                s += dd * dd;
                dd = data[p + 2] - z;
                s += dd * dd;
                if (s < best[0]) {
                    best[0] = s;
                }
            }
            return;
        }
        int d = nDim[node];
        double split = nSplit[node];
        boolean lessFirst = q[d] < split;
        double far = lessFirst ? split - q[d] : q[d] - split;
        far = far * far;
        int near = lessFirst ? nLess[node] : nGreater[node];
        int other = lessFirst ? nGreater[node] : nLess[node];
        descend(near, q, s0, s1, s2, best);
        // the far child's points lie across the split: at least |q - split| away on this axis
        descend(other, q, d == 0 ? Math.max(s0, far) : s0, d == 1 ? Math.max(s1, far) : s1, d == 2 ? Math.max(s2, far) : s2, best);
    }
}
