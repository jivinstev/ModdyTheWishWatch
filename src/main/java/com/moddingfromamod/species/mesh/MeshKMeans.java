package com.moddingfromamod.species.mesh;

/**
 * scipy's {@code kmeans2(data, k, minit="++", seed=s)} (10 iterations; an empty cluster keeps its previous centre), as
 * the prototype's {@code trimesh24.features} and {@code palette_regions} call it with seed 7: k-means++ start from a
 * legacy {@code RandomState}, then nearest-centre labels and centre means. Held to scipy by {@code MeshKMeansTest}.
 */
public final class MeshKMeans {

    private MeshKMeans() {
    }

    /** The result: k centres (rows) and each point's label (from the last assignment, as scipy returns it). */
    public record Result(double[][] centres, int[] labels) {
    }

    public static Result kmeans2(double[][] data, int k, long seed) {
        NumpyRandom.RandomState rng = new NumpyRandom.RandomState(seed);
        return kmeans2(data, k, n -> (int) rng.randint(n), rng::uniform);
    }

    /**
     * The same with {@code seed=np.random.default_rng(seed)} (a Generator, as {@code sculptfit2.palette2} passes it):
     * the first centre from {@code Generator.integers}, the rest from {@code Generator.uniform}.
     */
    public static Result kmeans2(double[][] data, int k, NumpyRandom.Generator rng) {
        return kmeans2(data, k, n -> (int) rng.integers(n), rng::random);
    }

    private static Result kmeans2(double[][] data, int k, java.util.function.IntUnaryOperator first,
                                  java.util.function.DoubleSupplier uniform) {
        int n = data.length;
        int d = data[0].length;
        double[][] code = new double[k][];
        double[] d2 = new double[n];
        for (int i = 0; i < k; i++) {
            int idx;
            if (i == 0) {
                idx = first.applyAsInt(n);
            } else {
                // the squared distance to the nearest centre so far (cdist sqeuclidean, min over centres)
                double[] last = code[i - 1];
                for (int p = 0; p < n; p++) {
                    double s = 0;
                    for (int a = 0; a < d; a++) {
                        double t = last[a] - data[p][a];
                        s += t * t;
                    }
                    d2[p] = i == 1 ? s : Math.min(d2[p], s);
                }
                double total = NumpyRandom.sum(d2);
                double[] cum = new double[n];
                double c = 0;
                for (int p = 0; p < n; p++) {
                    c += d2[p] / total;
                    cum[p] = c;
                }
                idx = NumpyRandom.searchsortedLeft(cum, uniform.getAsDouble());
            }
            code[i] = data[idx].clone();
        }
        int[] label = new int[n];
        for (int it = 0; it < 10; it++) {
            for (int p = 0; p < n; p++) {
                int best = 0;
                double bd = Double.POSITIVE_INFINITY;
                for (int j = 0; j < k; j++) {
                    double s = 0;
                    for (int a = 0; a < d; a++) {
                        double t = data[p][a] - code[j][a];
                        s += t * t;
                    }
                    if (s < bd) {
                        bd = s;
                        best = j;
                    }
                }
                label[p] = best;
            }
            double[][] sum = new double[k][d];
            int[] cnt = new int[k];
            for (int p = 0; p < n; p++) {
                for (int a = 0; a < d; a++) {
                    sum[label[p]][a] += data[p][a];
                }
                cnt[label[p]]++;
            }
            for (int j = 0; j < k; j++) {
                if (cnt[j] > 0) {
                    for (int a = 0; a < d; a++) {
                        sum[j][a] /= cnt[j];
                    }
                    code[j] = sum[j];
                }
            }
        }
        return new Result(code, label);
    }
}
