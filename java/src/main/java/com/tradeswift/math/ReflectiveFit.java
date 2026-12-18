package com.tradeswift.math;

import java.util.function.Function;

/** Bounded least squares for the three- and five-parameter volatility fits. */
final class ReflectiveFit {
    private ReflectiveFit() {}

    private static double dot(double[] a, double[] b) {
        double result = 0;
        for (int i = 0; i < a.length; ++i) result += a[i] * b[i];
        return result;
    }

    private static double norm(double[] x) {
        return Math.sqrt(dot(x, x));
    }

    private static double[] scale(double[] x, double factor) {
        double[] result = x.clone();
        for (int i = 0; i < x.length; ++i) result[i] *= factor;
        return result;
    }

    private static double[] product(double[][] h, double[] x) {
        double[] result = new double[x.length];
        for (int i = 0; i < x.length; ++i) result[i] = dot(h[i], x);
        return result;
    }

    // Partial pivoting on the damped normal equations.
    private static double[] solve(double[][] h, double shift, double[] rhs) {
        int n = rhs.length;
        double[][] a = new double[n][];
        double[] b = rhs.clone();
        for (int i = 0; i < n; ++i) {
            a[i] = h[i].clone();
            a[i][i] += shift;
        }
        for (int k = 0; k < n; ++k) {
            int pivot = k;
            for (int i = k + 1; i < n; ++i)
                if (Math.abs(a[i][k]) > Math.abs(a[pivot][k])) pivot = i;
            double[] row = a[k];
            a[k] = a[pivot];
            a[pivot] = row;
            double temp = b[k];
            b[k] = b[pivot];
            b[pivot] = temp;
            if (Math.abs(a[k][k]) < 1e-20) a[k][k] += 1e-12;
            double divisor = a[k][k];
            for (int j = k; j < n; ++j) a[k][j] /= divisor;
            b[k] /= divisor;
            for (int i = 0; i < n; ++i) {
                if (i == k) continue;
                double factor = a[i][k];
                for (int j = k; j < n; ++j) a[i][j] -= factor * a[k][j];
                b[i] -= factor * b[k];
            }
        }
        return b;
    }

    private record Step(double[] direction, double damping) {}

    // Find the damping parameter for which the step reaches the trust radius.
    private static Step trustStep(double[][] h, double[] g, double radius, double mu, boolean full) {
        double[] direction = scale(g, -1);
        double low = 0, high = norm(g) / radius;
        if (full) {
            double[] p = solve(h, 0, direction);
            double length = norm(p);
            if (length <= radius) return new Step(p, 0);
            low = (length - radius) * length / dot(p, solve(h, 0, p));
        }
        for (int i = 0; i < 10; ++i) {
            if (!(mu > 0 && mu >= low && mu <= high))
                mu = Math.max(.001 * high, Math.sqrt(low * high));
            double[] p = solve(h, mu, direction);
            double length = norm(p);
            if (length < radius) high = mu;
            double correction = (length - radius) * length / dot(p, solve(h, mu, p));
            low = Math.max(low, mu + correction);
            mu += length / radius * correction;
            if (Math.abs(length - radius) < .01 * radius) break;
        }
        double[] p = solve(h, mu, direction);
        return new Step(scale(p, radius / norm(p)), mu);
    }

    private record Model(double[][] h, double[] g, double[] lower, double[] upper) {
        double distance(int i, double[] start, double[] v) {
            if (v[i] == 0) return Double.POSITIVE_INFINITY;
            return ((v[i] > 0 ? upper[i] : lower[i]) - start[i]) / v[i];
        }

        double bound(double[] start, double[] v) {
            double t = Double.POSITIVE_INFINITY;
            for (int i = 0; i < g.length; ++i) t = Math.min(t, distance(i, start, v));
            return t;
        }

        double value(double[] step) {
            return dot(g, step) + .5 * dot(step, product(h, step));
        }

        double[] consider(double[] best, double[] start, double[] v, double begin, double end) {
            if (begin > end) return best;
            double[] hv = product(h, v);
            double t = Math.clamp(-(dot(g, v) + dot(start, hv)) / dot(v, hv), begin, end);
            double[] trial = start.clone();
            for (int i = 0; i < g.length; ++i) trial[i] += t * v[i];
            return value(trial) < value(best) ? trial : best;
        }

        // Compare the truncated step, reflection and scaled gradient direction.
        double[] feasibleStep(double[] p, double radius, double fraction) {
            double[] zero = new double[g.length];
            double crossing = bound(zero, p);
            if (crossing >= 1) return p;
            double[] reflected = p.clone();
            for (int i = 0; i < g.length; ++i)
                if (distance(i, zero, p) == crossing) reflected[i] *= -1;
            double[] edge = scale(p, crossing);
            double[] best = scale(edge, fraction);
            double a = dot(reflected, reflected), b = dot(edge, reflected);
            double circle = (Math.sqrt(Math.max(0, b*b + a*(radius*radius - dot(edge, edge)))) - b) / a;
            double wall = bound(edge, reflected), room = Math.min(circle, wall);
            if (room > 0)
                best = consider(best, edge, reflected, (1 - fraction) * crossing / room,
                        wall <= circle ? fraction * wall : circle);
            double[] descent = scale(g, -1);
            double limit = bound(zero, descent), length = radius / norm(g);
            return consider(best, zero, descent, 0, limit < length ? fraction * limit : length);
        }
    }

    static double[] fit(Function<double[], double[]> residual, double[] start, double[] lower, double[] upper) {
        int n = start.length;
        double[] x = start.clone();
        for (int i = 0; i < n; ++i) {
            if (x[i] < lower[i] || x[i] > upper[i])
                throw new IllegalArgumentException("initial fit parameters outside bounds");
            x[i] = Math.clamp(x[i], lower[i] + 1e-10 * Math.max(1, Math.abs(lower[i])),
                    upper[i] - 1e-10 * Math.max(1, Math.abs(upper[i])));
        }
        double[] f = residual.apply(x);
        double cost = .5 * dot(f, f), radius = 0, mu = 0;
        int evaluations = 1;
        while (evaluations < 5000) {
            double[][] columns = new double[n][f.length], h = new double[n][n];
            double[] g = new double[n], d = new double[n], lo = new double[n], hi = new double[n];
            double optimality = 0;
            for (int i = 0; i < n; ++i) {
                double dx = Math.sqrt(Math.ulp(1.0)) * Math.max(1, Math.abs(x[i])) * (x[i] < 0 ? -1 : 1);
                if (x[i] + dx > upper[i] || x[i] + dx < lower[i]) dx = -dx;
                double[] offset = x.clone();
                offset[i] += dx;
                double[] values = residual.apply(offset);
                for (int r = 0; r < f.length; ++r)
                    columns[i][r] = (values[r] - f[r]) / (offset[i] - x[i]);
                // Coleman-Li scaling by distance to the bound in the descent direction.
                double gradient = dot(columns[i], f);
                double v = gradient > 0 ? x[i] - lower[i] : gradient < 0 ? upper[i] - x[i] : 1;
                optimality = Math.max(optimality, Math.abs(gradient) * v);
                d[i] = Math.sqrt(v);
                g[i] = gradient * d[i];
                lo[i] = (lower[i] - x[i]) / d[i];
                hi[i] = (upper[i] - x[i]) / d[i];
                for (int r = 0; r < f.length; ++r) columns[i][r] *= d[i];
                for (int j = 0; j <= i; ++j) h[i][j] = h[j][i] = dot(columns[i], columns[j]);
                h[i][i] += Math.abs(gradient);
            }
            if (optimality < 1e-8) break;
            if (evaluations == 1) {
                double[] scaled = x.clone();
                for (int i = 0; i < n; ++i) scaled[i] /= d[i];
                radius = norm(scaled);
                if (radius == 0) radius = 1;
            }
            Model model = new Model(h, g, lo, hi);
            while (evaluations < 5000) {
                Step candidate = trustStep(h, g, radius, mu, f.length >= n);
                double[] step = model.feasibleStep(candidate.direction, radius, Math.max(.995, 1 - optimality));
                double prediction = -model.value(step), length = norm(step);
                double[] trial = x.clone();
                for (int i = 0; i < n; ++i) {
                    step[i] *= d[i];
                    trial[i] = Math.clamp(x[i] + step[i], Math.nextUp(lower[i]), Math.nextDown(upper[i]));
                }
                double[] next = residual.apply(trial);
                ++evaluations;
                double nextCost = .5 * dot(next, next);
                double gain = cost - nextCost, quality = prediction > 0 ? gain / prediction : 0;
                boolean stop = (gain < 1e-8 * cost && quality > .25) || norm(step) < 1e-8 * (1e-8 + norm(x));
                double oldRadius = radius;
                if (quality < .25) radius = .25 * length;
                else if (quality > .75 && length > .95 * radius) radius *= 2;
                if (radius <= 0) return x;
                mu = candidate.damping * (oldRadius / radius);
                if (gain > 0) {
                    x = trial;
                    f = next;
                    cost = nextCost;
                    if (stop) return x;
                    break;
                }
                if (stop) return x;
            }
        }
        return x;
    }
}
