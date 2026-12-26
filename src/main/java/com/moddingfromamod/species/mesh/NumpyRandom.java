package com.moddingfromamod.species.mesh;

import java.math.BigInteger;
import java.util.Arrays;

/**
 * numpy's random number generators, draw for draw, so the Java triangles step samples what the prototype
 * sampled: the legacy {@code RandomState} (MT19937; what scipy's {@code kmeans2(..., seed=7)} uses) and the
 * {@code Generator} {@code default_rng(seed)} gives (PCG64 seeded through {@code SeedSequence}; what
 * {@code trimesh24.snap_planes} samples with). Held to numpy's own draws by {@code NumpyRandomTest}.
 *
 * <p>Ported from numpy's generators (github.com/numpy/numpy, BSD-3-Clause; the MT19937 and PCG64 notices numpy
 * carries): row in THIRD_PARTY.md, the texts in {@code third_party/mesh-numpy-random.LICENSE.txt}.
 */
public final class NumpyRandom {

    private NumpyRandom() {
    }

    // ------------------------------------------------------------------------------- RandomState (MT19937, legacy)

    /** {@code np.random.RandomState(seed)} for an integer seed (init_genrand). */
    public static final class RandomState {
        private final int[] mt = new int[624];
        private int mti;

        public RandomState(long seed) {
            mt[0] = (int) (seed & 0xFFFFFFFFL);
            for (int i = 1; i < 624; i++) {
                mt[i] = (int) (1812433253L * (Integer.toUnsignedLong(mt[i - 1]) ^ (Integer.toUnsignedLong(mt[i - 1]) >>> 30)) + i);
            }
            mti = 624;
        }

        /** The next 32 random bits (genrand_int32), as an unsigned value. */
        public long nextUint32() {
            if (mti >= 624) {
                for (int k = 0; k < 624; k++) {
                    int y = (mt[k] & 0x80000000) | (mt[(k + 1) % 624] & 0x7fffffff);
                    mt[k] = mt[(k + 397) % 624] ^ (y >>> 1) ^ ((y & 1) != 0 ? 0x9908b0df : 0);
                }
                mti = 0;
            }
            int y = mt[mti++];
            y ^= y >>> 11;
            y ^= (y << 7) & 0x9d2c5680;
            y ^= (y << 15) & 0xefc60000;
            y ^= y >>> 18;
            return Integer.toUnsignedLong(y);
        }

        /** {@code random_sample()} / {@code uniform()}: 53 bits from two draws. */
        public double uniform() {
            long a = nextUint32() >>> 5;
            long b = nextUint32() >>> 6;
            return (a * 67108864.0 + b) / 9007199254740992.0;
        }

        /** {@code randint(0, n)} (int64): masked rejection on 32-bit draws for a range under 2^32. */
        public long randint(long n) {
            long rng = n - 1;
            if (rng == 0) {
                return 0;
            }
            if (rng > 0xFFFFFFFFL) {
                throw new IllegalArgumentException("ranges past 2^32 are not ported");
            }
            long mask = rng;
            mask |= mask >>> 1;
            mask |= mask >>> 2;
            mask |= mask >>> 4;
            mask |= mask >>> 8;
            mask |= mask >>> 16;
            long v;
            do {
                v = nextUint32() & mask;
            } while (v > rng);
            return v;
        }
    }

    // ------------------------------------------------------------------------ Generator (PCG64 + SeedSequence)

    private static final int INIT_A = 0x43b0d7e5;
    private static final int MULT_A = 0x931e8875;
    private static final int INIT_B = 0x8b51f9dd;
    private static final int MULT_B = 0x58f38ded;
    private static final int MIX_MULT_L = 0xca01f9dd;
    private static final int MIX_MULT_R = 0x4973f715;

    /** {@code SeedSequence(seed).generate_state(nWords, uint64)} for a small non-negative integer seed (pool size 4). */
    static long[] seedState(long seed, int nWords) {
        int[] entropy = seed > 0xFFFFFFFFL
                ? new int[]{(int) seed, (int) (seed >>> 32)}
                : new int[]{(int) seed};
        int[] pool = new int[4];
        int[] hc = {INIT_A};
        for (int i = 0; i < 4; i++) {
            pool[i] = hashmix(i < entropy.length ? entropy[i] : 0, hc);
        }
        for (int s = 0; s < 4; s++) {
            for (int d = 0; d < 4; d++) {
                if (s != d) {
                    pool[d] = mix(pool[d], hashmix(pool[s], hc));
                }
            }
        }
        for (int s = 4; s < entropy.length; s++) {
            for (int d = 0; d < 4; d++) {
                pool[d] = mix(pool[d], hashmix(entropy[s], hc));
            }
        }
        int[] words = new int[nWords * 2];
        int h = INIT_B;
        for (int i = 0; i < words.length; i++) {
            int v = pool[i % 4];
            v ^= h;
            h *= MULT_B;
            v *= h;
            v ^= v >>> 16;
            words[i] = v;
        }
        long[] out = new long[nWords];
        for (int i = 0; i < nWords; i++) {
            out[i] = Integer.toUnsignedLong(words[2 * i]) | ((long) words[2 * i + 1] << 32);
        }
        return out;
    }

    private static int hashmix(int value, int[] hc) {
        value ^= hc[0];
        hc[0] *= MULT_A;
        value *= hc[0];
        value ^= value >>> 16;
        return value;
    }

    private static int mix(int x, int y) {
        int r = MIX_MULT_L * x - MIX_MULT_R * y;
        r ^= r >>> 16;
        return r;
    }

    /** {@code np.random.default_rng(seed)}: PCG64 (XSL-RR 128/64). */
    public static final class Generator {
        private static final BigInteger MASK128 = BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE);
        private static final long MUL_HI = 0x2360ED051FC65DA4L;
        private static final long MUL_LO = 0x4385DF649FCCF645L;
        private long sHi;
        private long sLo;
        private long iHi;
        private long iLo;

        public Generator(long seed) {
            long[] v = seedState(seed, 4);
            // pcg64_set_seed: state seed = (v0 << 64 | v1), sequence = (v2 << 64 | v3)
            BigInteger initstate = u128(v[0], v[1]);
            BigInteger initseq = u128(v[2], v[3]);
            BigInteger inc = initseq.shiftLeft(1).or(BigInteger.ONE).and(MASK128);
            iHi = inc.shiftRight(64).longValue();
            iLo = inc.longValue();
            sHi = 0;
            sLo = 0;
            step();
            BigInteger s = u128(sHi, sLo).add(initstate).and(MASK128);
            sHi = s.shiftRight(64).longValue();
            sLo = s.longValue();
            step();
        }

        private static BigInteger u128(long hi, long lo) {
            return new BigInteger(Long.toUnsignedString(hi)).shiftLeft(64).or(new BigInteger(Long.toUnsignedString(lo)));
        }

        private void step() {
            // state = state * MUL + inc (mod 2^128)
            long lo = sLo * MUL_LO;
            long hi = Math.multiplyHigh(sLo, MUL_LO) + ((sLo >> 63) & MUL_LO) + ((MUL_LO >> 63) & sLo)
                    + sLo * MUL_HI + sHi * MUL_LO;
            long nlo = lo + iLo;
            long carry = Long.compareUnsigned(nlo, lo) < 0 ? 1 : 0;
            sHi = hi + iHi + carry;
            sLo = nlo;
        }

        /** The next 64 random bits. */
        public long nextUint64() {
            step();
            long x = sHi ^ sLo;
            int rot = (int) (sHi >>> 58);
            return Long.rotateRight(x, rot);
        }

        /** {@code Generator.random()}: 53 bits. */
        public double random() {
            return (nextUint64() >>> 11) * (1.0 / 9007199254740992.0);
        }

        /**
         * {@code Generator.integers(n)} (int64, one draw): Lemire's bounded method on the low then high half of a fresh
         * 64-bit draw for a range under 2^32, as numpy's {@code random_bounded_uint64_fill} does.
         */
        public long integers(long n) {
            long rng = n - 1;
            if (rng == 0) {
                return 0;
            }
            if (rng > 0xFFFFFFFFL || rng == 0xFFFFFFFFL) {
                throw new UnsupportedOperationException("integers over 2^32");
            }
            long buf = 0;
            int bcnt = 0;
            long rngExcl = rng + 1;
            long[] state = {buf, bcnt};
            long m = (next32(state) & 0xFFFFFFFFL) * rngExcl;
            long leftover = m & 0xFFFFFFFFL;
            if (leftover < rngExcl) {
                long threshold = Long.remainderUnsigned(0xFFFFFFFFL - rng, rngExcl);
                while (leftover < threshold) {
                    m = (next32(state) & 0xFFFFFFFFL) * rngExcl;
                    leftover = m & 0xFFFFFFFFL;
                }
            }
            return m >>> 32;
        }

        /** numpy's {@code buffered_uint32}: the low half of a new 64-bit draw, then its high half. */
        private long next32(long[] st) {
            if (st[1] == 0) {
                st[0] = nextUint64();
                st[1] = 1;
                return st[0] & 0xFFFFFFFFL;
            }
            st[0] = st[0] >>> 32;
            st[1] = 0;
            return st[0] & 0xFFFFFFFFL;
        }

        /**
         * {@code Generator.choice(a, size, replace=False, p=p)}: draws by the inverse CDF, removing what was found and
         * drawing again for the rest until {@code size} distinct items.
         */
        public int[] choice(int[] a, int size, double[] p) {
            double[] pp = p.clone();
            int[] found = new int[size];
            int nUniq = 0;
            while (nUniq < size) {
                double[] x = new double[size - nUniq];
                for (int i = 0; i < x.length; i++) {
                    x[i] = random();
                }
                for (int i = 0; i < nUniq; i++) {
                    pp[found[i]] = 0;
                }
                double[] cdf = new double[pp.length];
                double c = 0;
                for (int i = 0; i < pp.length; i++) {
                    c += pp[i];
                    cdf[i] = c;
                }
                double last = cdf[cdf.length - 1];
                for (int i = 0; i < cdf.length; i++) {
                    cdf[i] /= last;
                }
                int[] neu = new int[x.length];
                for (int i = 0; i < x.length; i++) {
                    neu[i] = searchsortedRight(cdf, x[i]);
                }
                // np.unique(new, return_index=True): each value's FIRST position, then in position order
                java.util.Map<Integer, Integer> firstAt = new java.util.HashMap<>();
                for (int i = 0; i < neu.length; i++) {
                    firstAt.putIfAbsent(neu[i], i);
                }
                int[] pos = firstAt.values().stream().mapToInt(Integer::intValue).sorted().toArray();
                for (int ps : pos) {
                    found[nUniq++] = neu[ps];
                }
            }
            int[] out = new int[size];
            for (int i = 0; i < size; i++) {
                out[i] = a[found[i]];
            }
            return out;
        }
    }

    /** {@code np.searchsorted(a, x, side='right')}. */
    static int searchsortedRight(double[] a, double x) {
        int lo = 0;
        int hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] <= x) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /** {@code np.searchsorted(a, x)} (side='left'). */
    static int searchsortedLeft(double[] a, double x) {
        int lo = 0;
        int hi = a.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < x) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /**
     * numpy's pairwise summation of a contiguous float64 array ({@code np.sum}, {@code add.reduce}): what
     * {@code D2.sum()} and {@code fa.sum()} compute, ulp for ulp.
     */
    public static double sum(double[] a) {
        return pairwise(a, 0, a.length);
    }

    private static double pairwise(double[] a, int off, int n) {
        if (n < 8) {
            double res = -0.0;
            for (int i = 0; i < n; i++) {
                res += a[off + i];
            }
            return res;
        } else if (n <= 128) {
            double[] r = new double[8];
            for (int k = 0; k < 8; k++) {
                r[k] = a[off + k];
            }
            int i;
            for (i = 8; i < n - (n % 8); i += 8) {
                for (int k = 0; k < 8; k++) {
                    r[k] += a[off + i + k];
                }
            }
            double res = ((r[0] + r[1]) + (r[2] + r[3])) + ((r[4] + r[5]) + (r[6] + r[7]));
            for (; i < n; i++) {
                res += a[off + i];
            }
            return res;
        } else {
            int n2 = n / 2;
            n2 -= n2 % 8;
            return pairwise(a, off, n2) + pairwise(a, off + n2, n - n2);
        }
    }

    static double[] cumsum(double[] a) {
        double[] c = new double[a.length];
        double s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i];
            c[i] = s;
        }
        return Arrays.copyOf(c, c.length);
    }
}
