package com.tradeswift.math;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

public final class NumpyRandom {
    private static final long MULTIPLIER_HIGH = 2549297995355413924L;
    private static final long MULTIPLIER_LOW = 4865540595714422341L;
    private static final double R = 3.6541528853610088;
    private static final double AREA = 0.004928673233974658;
    private static final double SCALE = 0x1.0p52;
    private static final double[] WIDTHS = new double[256];
    private static final double[] DENSITIES = new double[256];
    private static final long[] THRESHOLDS = new long[256];

    static {
        double tailDensity = Math.exp(-0.5 * R * R);
        double tailWidth = AREA / tailDensity;
        WIDTHS[0] = tailWidth / SCALE;
        DENSITIES[0] = 1;
        THRESHOLDS[0] = (long) (R / tailWidth * SCALE);
        WIDTHS[255] = R / SCALE;
        DENSITIES[255] = tailDensity;
        double previous = R;
        for (int i = 254; i >= 1; i--) {
            double boundary = Math.sqrt(-2 * Math.log(
                    AREA / previous + Math.exp(-0.5 * previous * previous)));
            THRESHOLDS[i + 1] = (long) (boundary / previous * SCALE);
            WIDTHS[i] = boundary / SCALE;
            DENSITIES[i] = Math.exp(-0.5 * boundary * boundary);
            previous = boundary;
        }
    }

    private long high;
    private long low;
    private final long incrementHigh;
    private final long incrementLow;

    public NumpyRandom(long seed) {
        this(BigInteger.valueOf(seed));
    }

    public NumpyRandom(BigInteger seed) {
        if (seed.signum() < 0) throw new IllegalArgumentException("seed must be non-negative");
        long[] words = seedWords(seed);
        incrementHigh = (words[2] << 1) | (words[3] >>> 63);
        incrementLow = (words[3] << 1) | 1;
        advance();
        long previous = low;
        low += words[1];
        high += words[0] + (Long.compareUnsigned(low, previous) < 0 ? 1 : 0);
        advance();
    }

    private static int hashWord(int value, int[] multiplier) {
        value ^= multiplier[0];
        multiplier[0] *= 0x931e8875;
        value *= multiplier[0];
        return value ^ (value >>> 16);
    }

    private static long[] seedWords(BigInteger seed) {
        List<Integer> entropy = new ArrayList<>();
        do {
            entropy.add(seed.intValue());
            seed = seed.shiftRight(32);
        } while (seed.signum() != 0);
        int[] pool = new int[4];
        int[] multiplier = {0x43b0d7e5};
        for (int i = 0; i < pool.length; i++) {
            int word = i < entropy.size() ? entropy.get(i) : 0;
            pool[i] = hashWord(word, multiplier);
        }
        for (int source = 0; source < pool.length; source++) {
            for (int destination = 0; destination < pool.length; destination++) {
                if (source != destination) {
                    int value = 0xca01f9dd * pool[destination]
                            - 0x4973f715 * hashWord(pool[source], multiplier);
                    pool[destination] = value ^ (value >>> 16);
                }
            }
        }
        for (int source = pool.length; source < entropy.size(); source++) {
            for (int destination = 0; destination < pool.length; destination++) {
                int value = 0xca01f9dd * pool[destination]
                        - 0x4973f715 * hashWord(entropy.get(source), multiplier);
                pool[destination] = value ^ (value >>> 16);
            }
        }
        int[] words = new int[8];
        int factor = 0x8b51f9dd;
        for (int i = 0; i < words.length; i++) {
            int value = pool[i % pool.length] ^ factor;
            factor *= 0x58f38ded;
            value *= factor;
            words[i] = value ^ (value >>> 16);
        }
        long[] result = new long[4];
        for (int i = 0; i < result.length; i++)
            result[i] = Integer.toUnsignedLong(words[2 * i])
                    | (Integer.toUnsignedLong(words[2 * i + 1]) << 32);
        return result;
    }

    private void advance() {
        long productHigh = Math.unsignedMultiplyHigh(low, MULTIPLIER_LOW)
                + high * MULTIPLIER_LOW + low * MULTIPLIER_HIGH;
        long productLow = low * MULTIPLIER_LOW;
        low = productLow + incrementLow;
        high = productHigh + incrementHigh + (Long.compareUnsigned(low, productLow) < 0 ? 1 : 0);
    }

    public long nextLong() {
        advance();
        return Long.rotateRight(high ^ low, (int) (high >>> 58));
    }

    public double uniform() {
        return (nextLong() >>> 11) * 0x1.0p-53;
    }

    public double standardExponential() {
        for (;;) {
            long bits = nextLong() >>> 3;
            int index = (int) (bits & 0xffL);
            bits >>>= 8;
            double value = bits * NumpyExponentialTables.WE[index];
            if (Long.compareUnsigned(bits, NumpyExponentialTables.KE[index]) < 0) return value;
            if (index == 0) return NumpyExponentialTables.EXP_R - Math.log1p(-uniform());
            if ((NumpyExponentialTables.FE[index - 1] - NumpyExponentialTables.FE[index]) * uniform()
                    + NumpyExponentialTables.FE[index] < Math.exp(-value)) return value;
        }
    }

    public double normal() {
        for (;;) {
            long bits = nextLong();
            int index = (int) (bits & 255);
            long magnitude = (bits >>> 9) & 0x000fffffffffffffL;
            double value = magnitude * WIDTHS[index];
            if (((bits >>> 8) & 1) != 0) value = -value;
            if (magnitude < THRESHOLDS[index]) return value;
            if (index == 0) {
                for (;;) {
                    double x = -Math.log1p(-uniform()) / R;
                    double y = -Math.log1p(-uniform());
                    if (2 * y > x * x)
                        return ((magnitude >>> 8) & 1) != 0 ? -(R + x) : R + x;
                }
            }
            if ((DENSITIES[index - 1] - DENSITIES[index]) * uniform()
                    + DENSITIES[index] < Math.exp(-0.5 * value * value))
                return value;
        }
    }
}
