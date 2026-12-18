package com.tradeswift.math;

/** Legacy NumPy RandomState MT19937 stream with its cached polar Gaussian. */
public final class LegacyNumpyRandom {
    private final int[] state = new int[624];
    private int index = 624;
    private boolean hasGaussian;
    private double cachedGaussian;

    public LegacyNumpyRandom(int seed) {
        state[0] = seed;
        for (int i = 1; i < state.length; i++)
            state[i] = 1812433253 * (state[i - 1] ^ (state[i - 1] >>> 30)) + i;
    }

    int nextUInt32() {
        if (index >= 624) {
            for (int i = 0; i < 624; i++) {
                int y = (state[i] & 0x80000000) | (state[(i + 1) % 624] & 0x7fffffff);
                state[i] = state[(i + 397) % 624] ^ (y >>> 1) ^ ((y & 1) == 0 ? 0 : 0x9908b0df);
            }
            index = 0;
        }
        int y = state[index++];
        y ^= y >>> 11;
        y ^= (y << 7) & 0x9d2c5680;
        y ^= (y << 15) & 0xefc60000;
        y ^= y >>> 18;
        return y;
    }

    /** NumPy RandomState.permutation over [0, size), using masked rejection. */
    public int[] permutation(int size) {
        if (size < 0) throw new IllegalArgumentException("negative permutation size");
        int[] order = java.util.stream.IntStream.range(0, size).toArray();
        shuffle(order);
        return order;
    }

    int indexBelow(int bound) {
        if (bound == 1) return 0;
        int mask = (Integer.highestOneBit(bound - 1) << 1) - 1;
        int j;
        do { j = nextUInt32() & mask; } while (j >= bound);
        return j;
    }

    void shuffle(int[] order) {
        for (int i = order.length - 1; i > 0; --i) {
            int j = indexBelow(i + 1);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
    }

    public double uniform() {
        int a = nextUInt32() >>> 5;
        int b = nextUInt32() >>> 6;
        return (a * 67108864.0 + b) / 9007199254740992.0;
    }

    public double normal() {
        if (hasGaussian) {
            hasGaussian = false;
            return cachedGaussian;
        }
        double x1, x2, r2;
        do {
            x1 = 2 * uniform() - 1;
            x2 = 2 * uniform() - 1;
            r2 = x1 * x1 + x2 * x2;
        } while (r2 >= 1 || r2 == 0);
        double factor = Math.sqrt(-2 * Math.log(r2) / r2);
        cachedGaussian = factor * x1;
        hasGaussian = true;
        return factor * x2;
    }
}
