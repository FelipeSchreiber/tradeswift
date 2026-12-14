package com.tradeswift.math;

import java.util.ArrayList;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;

/** Deferred best/1/bin on normalized coordinates, followed by bounded logit refinement. */
final class DifferentialEvolution {
    private DifferentialEvolution() {}

    private static int solverSeed(NumpyRandom stream) {
        // Generator.integers draws the lower 32-bit word first.
        long bound = 1_000_000_000L;
        while (true) {
            long bits = stream.nextLong();
            for (int offset = 0; offset < 64; offset += 32) {
                long product = ((bits >>> offset) & 0xffffffffL) * bound;
                if ((product & 0xffffffffL) >= (1L << 32) % bound) return (int) (product >>> 32);
            }
        }
    }

    private static double[][] sobol(LegacyNumpyRandom rng, int n) {
        if (n > SobolDirections.TABLE.length)
            throw new IllegalArgumentException("Sobol supports up to 500 assets");
        int size = Integer.highestOneBit(15 * n - 1) << 1;
        double[][] points = new double[size][n];
        int[] shifts = new int[n];
        for (int j = 0; j < n; j++)
            for (int i = 0; i < 30; i++) shifts[j] |= (rng.nextUInt32() & 1) << i;
        for (int j = 0; j < n; j++) {
            int[] columns = new int[13];
            // Draw all matrix entries, including the discarded upper triangle.
            for (int row = 0; row < 30; row++) {
                int mask = 1 << (29 - row);
                for (int k = 0; k < 30; k++) {
                    int bit = rng.nextUInt32() & 1;
                    if (k < row && bit != 0) mask |= 1 << (29 - k);
                }
                for (int k = 0; k < columns.length; k++) {
                    int parity = Integer.bitCount((mask >>> 17) & SobolDirections.TABLE[j][k]) & 1;
                    columns[k] |= parity << (29 - row);
                }
            }
            int value = shifts[j];
            points[0][j] = value * 0x1p-30;
            for (int i = 1; i < size; i++) {
                value ^= columns[Integer.numberOfTrailingZeros(i)];
                points[i][j] = value * 0x1p-30;
            }
        }
        return points;
    }

    private static double[] logits(double[] x) {
        double[] result = new double[x.length];
        for (int j = 0; j < x.length; j++) result[j] = 8 * (x[j] - .5);
        return result;
    }

    private static void promote(double[][] points, double[] energy) {
        int best = 0;
        for (int i = 1; i < energy.length; i++) if (energy[i] < energy[best]) best = i;
        double temp = energy[0];
        energy[0] = energy[best];
        energy[best] = temp;
        double[] row = points[0];
        points[0] = points[best];
        points[best] = row;
    }

    static void solve(int n, NumpyRandom stream, ToDoubleFunction<double[]> evaluate) {
        var rng = new LegacyNumpyRandom(solverSeed(stream));
        var points = sobol(rng, n);
        int size = points.length;
        double[] energy = new double[size];
        int[] order = IntStream.range(0, size).toArray();
        int[] forced = new int[size];
        for (int i = 0; i < size; i++) energy[i] = evaluate.applyAsDouble(logits(points[i]));
        promote(points, energy);
        for (int generation = 0; generation < 80; generation++) {
            double scale = .5 + .5 * rng.uniform();
            double[][] trial = new double[size][n];
            for (int i = 0; i < size; i++) {
                rng.shuffle(order);
                int a = order[0] == i ? 1 : 0;
                int b = order[a + 1] == i ? a + 2 : a + 1;
                for (int j = 0; j < n; j++)
                    trial[i][j] = points[0][j] + scale * (points[order[a]][j] - points[order[b]][j]);
            }
            for (int i = 0; i < size; i++) forced[i] = rng.indexBelow(n);
            for (int i = 0; i < size; i++)
                for (int j = 0; j < n; j++)
                    if (rng.uniform() >= .7 && j != forced[i]) trial[i][j] = points[i][j];
            for (double[] row : trial)
                for (int j = 0; j < n; j++) if (row[j] < 0 || row[j] > 1) row[j] = rng.uniform();
            for (int i = 0; i < size; i++) {
                double candidate = evaluate.applyAsDouble(logits(trial[i]));
                if (candidate <= energy[i]) {
                    points[i] = trial[i];
                    energy[i] = candidate;
                }
            }
            promote(points, energy);
            double mean = 0, ss = 0;
            for (double v : energy) mean += v;
            mean /= size;
            for (double v : energy) ss += (v - mean) * (v - mean);
            if (Math.sqrt(ss / size) <= 1e-8 * Math.abs(mean)) break;
        }
        polish(logits(points[0]), evaluate);
    }

    private record Update(double[] s, double[] y, double rho) {}

    private static double dot(double[] a, double[] b) {
        double sum = 0;
        for (int j = 0; j < a.length; j++) sum += a[j] * b[j];
        return sum;
    }

    private static double[] gradient(double[] x, double value, ToDoubleFunction<double[]> evaluate) {
        double[] point = x.clone(), g = new double[x.length];
        for (int j = 0; j < x.length; j++) {
            point[j] += x[j] + 1e-8 <= 4 ? 1e-8 : -1e-8;
            g[j] = (evaluate.applyAsDouble(point) - value) / (point[j] - x[j]);
            point[j] = x[j];
        }
        return g;
    }

    // Apply the limited-memory inverse Hessian to the projected negative gradient.
    private static void polish(double[] x, ToDoubleFunction<double[]> evaluate) {
        var updates = new ArrayList<Update>();
        int n = x.length;
        double value = evaluate.applyAsDouble(x);
        double[] g = gradient(x, value, evaluate);
        for (int iteration = 0; iteration < 15000; iteration++) {
            double[] d = new double[n], alpha = new double[updates.size()];
            double norm = 0;
            for (int j = 0; j < n; j++) {
                d[j] = Math.clamp(x[j] - g[j], -4, 4) - x[j];
                norm = Math.max(norm, Math.abs(d[j]));
            }
            if (norm <= 1e-5) return;
            for (int k = updates.size() - 1; k >= 0; k--) {
                Update u = updates.get(k);
                alpha[k] = dot(u.s, d) * u.rho;
                for (int j = 0; j < n; j++) d[j] -= alpha[k] * u.y[j];
            }
            if (!updates.isEmpty()) {
                Update u = updates.getLast();
                double scale = 1 / (u.rho * dot(u.y, u.y));
                for (int j = 0; j < n; j++) d[j] *= scale;
            }
            for (int k = 0; k < updates.size(); k++) {
                Update u = updates.get(k);
                double beta = dot(u.y, d) * u.rho;
                for (int j = 0; j < n; j++) d[j] += (alpha[k] - beta) * u.s[j];
            }
            double step = 1;
            double[] trial = new double[n], s = new double[n], y = new double[n];
            boolean accepted = false;
            for (int line = 0; line < 20; line++, step *= .5) {
                for (int j = 0; j < n; j++) {
                    trial[j] = Math.clamp(x[j] + step * d[j], -4, 4);
                    s[j] = trial[j] - x[j];
                }
                double candidate = evaluate.applyAsDouble(trial);
                double[] next = gradient(trial, candidate, evaluate);
                if (candidate > value + 1e-4 * dot(g, s)) continue;
                if (value - candidate <= 2.220446049250313e-9 *
                        Math.max(1, Math.max(Math.abs(value), Math.abs(candidate)))) return;
                for (int j = 0; j < n; j++) y[j] = next[j] - g[j];
                double sy = dot(s, y);
                if (sy > 0) {
                    if (updates.size() == 10) updates.removeFirst();
                    updates.add(new Update(s, y, 1 / sy));
                }
                x = trial;
                value = candidate;
                g = next;
                accepted = true;
                break;
            }
            if (!accepted) return;
        }
    }
}
