package com.tradeswift.math;

import java.util.*;
import java.util.function.ToDoubleFunction;

/**
 * Long-only portfolio optimizer over a row-major daily-return matrix.
 * Supports analytical baselines, seeded Monte Carlo, constrained local search,
 * and differential evolution over long-only portfolio weights.
 */
public final class PortfolioOptimizer {
    private PortfolioOptimizer() {}

    public record Result(double[] weights, Map<String, Double> metrics, int evaluations,
                         List<Map<String, Object>> history) {}

    private static final List<String> METRICS = List.of("sharpe", "sortino", "calmar",
            "ann_return", "total_return", "hit_ratio", "ann_vol", "max_drawdown",
            "mdd_vol", "var", "cvar", "worst");

    public static List<String> metricIds() { return METRICS; }

    public static Result optimize(double[][] returns, String metric, String direction,
                                  String algorithm, long seed, int iterations) {
        validate(returns, metric, direction, algorithm, iterations);
        int assets = returns[0].length;
        NumpyRandom numpyRandom = new NumpyRandom(seed);
        Tracker tracker = new Tracker(returns, metric, direction);
        if (algorithm.equals("equal_weight")) {
            double[] weights = new double[assets]; Arrays.fill(weights, 1.0 / assets); tracker.evaluate(weights);
        } else if (algorithm.equals("random_search")) {
            for (int k = 0; k < iterations; k++) tracker.evaluate(dirichletOne(numpyRandom, assets));
        } else if (algorithm.equals("min_variance") || algorithm.equals("max_sharpe")) {
            double[] weights = analyticalWeights(returns, algorithm);
            double sum = Arrays.stream(weights).sum();
            if (Math.abs(sum) > 1e-12) {
                for (int i = 0; i < weights.length; i++) weights[i] /= sum;
            } else {
                Arrays.fill(weights, 1.0 / weights.length);
            }
            tracker.evaluate(projectSimplex(weights));
        } else if (algorithm.equals("slsqp")) {
            int maxIterations = 200;
            for (int restart = 0; restart < 6; restart++)
                localSearch(x -> tracker.evaluate(normalizeClip(x)), dirichletOne(numpyRandom, assets), maxIterations, 1e-10, 0);
        } else {
            DifferentialEvolution.solve(assets, numpyRandom, x -> tracker.evaluate(softmax(x)));
        }
        return tracker.result(assets);
    }

    /** Markowitz objective with optional ridge penalty on the long-only weights. */
    public static Result optimizeMarkowitz(double[][] returns, double riskFree, double l2Regularization,
                                           int maxIterations) {
        validate(returns, "sharpe", "higher", "slsqp", Math.max(1, maxIterations));
        if (!Double.isFinite(riskFree) || !Double.isFinite(l2Regularization) || l2Regularization < 0)
            throw new IllegalArgumentException("risk_free and l2_reg must be finite; l2_reg must be non-negative");
        int observations = returns.length, assets = returns[0].length;
        double[] mean = new double[assets];
        for (double[] row : returns) for (int j = 0; j < assets; j++) mean[j] += row[j] / observations;
        double[][] covariance = new double[assets][assets];
        for (double[] row : returns) for (int i = 0; i < assets; i++) for (int j = 0; j < assets; j++)
            covariance[i][j] += (row[i] - mean[i]) * (row[j] - mean[j]) / Math.max(1, observations - 1);
        final int[] evaluations = {0};
        final double[] best = {Double.POSITIVE_INFINITY};
        final List<Map<String, Object>> history = new ArrayList<>();
        ToDoubleFunction<double[]> objective = weights -> {
            evaluations[0]++;
            double excessReturn = 0, variance = 0, concentration = 0;
            for (int i = 0; i < assets; i++) {
                excessReturn += weights[i] * (mean[i] - riskFree);
                concentration += weights[i] * weights[i];
                for (int j = 0; j < assets; j++) variance += weights[i] * covariance[i][j] * weights[j];
            }
            double volatility = Math.sqrt(Math.max(0, variance + l2Regularization * concentration));
            double value = volatility <= 1e-12 ? 0 : -excessReturn / volatility;
            if (value < best[0]) {
                best[0] = value;
                Map<String, Object> point = new LinkedHashMap<>(); point.put("n", evaluations[0]); point.put("value", -value); history.add(point);
            }
            return value;
        };
        double[] initial = new double[assets]; Arrays.fill(initial, 1.0 / assets);
        double[] weights = normalizeClip(localSearch(objective, initial, Math.max(1, maxIterations), 1e-10, 0));
        return new Result(weights, metrics(portfolioReturns(returns, weights)), evaluations[0], List.copyOf(history));
    }

    private static final class Tracker {
        final double[][] returns; final String metric, direction;
        double bestValue; boolean hasBest; double[] bestWeights; Map<String, Double> bestMetrics;
        int evaluations; final List<Map<String, Object>> history = new ArrayList<>();
        Tracker(double[][] returns, String metric, String direction) { this.returns = returns; this.metric = metric; this.direction = direction; }
        double evaluate(double[] weights) {
            Map<String, Double> values = metrics(portfolioReturns(returns, weights)); evaluations++;
            double value = values.get(metric);
            if (!hasBest || (direction.equals("higher") ? value > bestValue : value < bestValue)) {
                hasBest = true; bestValue = value; bestWeights = weights.clone(); bestMetrics = values;
                Map<String,Object> point = new LinkedHashMap<>(); point.put("n", evaluations); point.put("value", value); history.add(point);
            }
            return direction.equals("higher") ? -value : value;
        }
        Result result(int assets) {
            if (!hasBest) { double[] fallback = new double[assets]; Arrays.fill(fallback, 1.0 / assets); evaluate(fallback); }
            return new Result(bestWeights.clone(), Map.copyOf(bestMetrics), evaluations, List.copyOf(history));
        }
    }

    private static double dot(double[] a, double[] b) {
        double result = 0;
        for (int i = 0; i < a.length; i++) result += a[i] * b[i];
        return result;
    }

    // Solve on a face of the unit simplex. Nonnegativity and unit sum imply
    // the upper bound. A negative multiplier releases a previously fixed asset.
    private static double[] quadraticStep(double[][] h, double[] w, double[] g, double floor) {
        int n = w.length;
        double[] step = new double[n];
        boolean[] active = new boolean[n];
        int[] free = new int[n];
        for (int pass = 0; pass < 4 * n + 4; pass++) {
            int m = 0;
            double total = 0, movement = 0;
            for (int i = 0; i < n; i++) {
                if (!active[i]) free[m++] = i;
                total += w[i];
                movement += step[i];
            }
            double[][] kkt = new double[m + 1][m + 2];
            for (int i = 0; i < m; i++) {
                for (int j = 0; j < m; j++) kkt[i][j] = h[free[i]][free[j]];
                kkt[i][m] = kkt[m][i] = 1;
                kkt[i][m + 1] = -g[free[i]] - dot(h[free[i]], step);
            }
            kkt[m][m + 1] = 1 - total - movement;
            double[] delta = solve(kkt);
            double scale = 1;
            int hit = n;
            for (int i = 0; i < m; i++) {
                int j = free[i];
                double slack = Math.max(0, w[j] + step[j] - floor);
                if (delta[i] * scale < -slack - 1e-14) {
                    scale = -slack / delta[i];
                    hit = j;
                }
            }
            for (int i = 0; i < m; i++) step[free[i]] += scale * delta[i];
            if (hit < n) {
                active[hit] = true;
                step[hit] = floor - w[hit];
                continue;
            }
            double lowest = -1e-12;
            for (int i = 0; i < n; i++) if (active[i]) {
                double multiplier = g[i] + dot(h[i], step) + delta[m];
                if (multiplier < lowest) {
                    lowest = multiplier;
                    hit = i;
                }
            }
            if (hit == n) return step;
            active[hit] = false;
        }
        throw new IllegalArgumentException("simplex subproblem did not converge");
    }

    private static double[] gradient(ToDoubleFunction<double[]> evaluate, double[] w, double value) {
        double[] x = w.clone(), g = new double[w.length];
        double eps = 0x1p-26;
        for (int j = 0; j < w.length; j++) {
            x[j] += w[j] + eps <= 1 ? eps : -eps;
            g[j] = (evaluate.applyAsDouble(x) - value) / (x[j] - w[j]);
            x[j] = w[j];
        }
        return g;
    }

    private static double[] localSearch(ToDoubleFunction<double[]> evaluate, double[] initial,
                                        int maxIterations, double tolerance, double floor) {
        int n = initial.length;
        double[] w = initial;
        double[][] h = new double[n][n];
        for (int i = 0; i < n; i++) h[i][i] = 1;
        double value = evaluate.applyAsDouble(w);
        double[] g = gradient(evaluate, w, value);
        for (int iter = 0; iter + 1 < maxIterations; iter++) {
            double[] d;
            try { d = quadraticStep(h, w, g, floor); }
            catch (IllegalArgumentException singular) { return initial; }
            double slope = dot(g, d);
            if (slope >= -tolerance) return w;
            double[] next = new double[n], step = new double[n], y = new double[n], bs = new double[n];
            double candidate = value, alpha = 1;
            for (int line = 0; line <= 10; line++) {
                for (int j = 0; j < n; j++) {
                    next[j] = Math.clamp(w[j] + alpha * d[j], floor, 1);
                    step[j] = next[j] - w[j];
                }
                candidate = evaluate.applyAsDouble(next);
                double change = candidate - value;
                if (change <= .1 * alpha * slope) break;
                alpha *= Math.max(.1, .5 * alpha * slope / (alpha * slope - change));
            }
            if (Math.abs(candidate - value) < tolerance || Math.sqrt(dot(step, step)) < tolerance)
                return next;
            double[] nextG = gradient(evaluate, next, candidate);
            for (int i = 0; i < n; i++) {
                y[i] = nextG[i] - g[i];
                bs[i] = dot(h[i], step);
            }
            double sy = dot(step, y), sbs = dot(step, bs);
            if (sy < .2 * sbs) {
                double theta = .8 * sbs / (sbs - sy);
                for (int i = 0; i < n; i++) y[i] = theta * y[i] + (1 - theta) * bs[i];
                sy = .2 * sbs;
            }
            if (sy > 0 && sbs > 0)
                for (int i = 0; i < n; i++)
                    for (int j = 0; j < n; j++)
                        h[i][j] += y[i] * y[j] / sy - bs[i] * bs[j] / sbs;
            w = next;
            g = nextG;
            value = candidate;
        }
        return initial;
    }

    private static double[] normalizeClip(double[] values) {
        double[] weights = values.clone(); double sum = 0;
        for (int i = 0; i < weights.length; i++) { weights[i] = Math.max(0, weights[i]); sum += weights[i]; }
        if (!(sum > 0)) { Arrays.fill(weights, 1.0 / weights.length); return weights; }
        for (int i = 0; i < weights.length; i++) weights[i] /= sum;
        return weights;
    }

    private static double[] softmax(double[] logits) {
        double max = Arrays.stream(logits).max().orElse(0); double[] weights = new double[logits.length]; double sum = 0;
        for (int i = 0; i < logits.length; i++) { weights[i] = Math.exp(logits[i] - max); sum += weights[i]; }
        for (int i = 0; i < weights.length; i++) weights[i] /= sum;
        return weights;
    }

    // Cyclic Jacobi diagonalization of the symmetric sample covariance.
    // Apply the Moore-Penrose inverse to the RHS without constructing the inverse.
    private static double[] analyticalWeights(double[][] r, String algorithm) {
        int n = r[0].length;
        double[] rhs = new double[n], result = new double[n];
        double[][] a = new double[n][n], v = new double[n][n];
        for (double[] row : r)
            for (int j = 0; j < n; ++j) rhs[j] += row[j];
        for (int i = 0; i < n; i++) rhs[i] /= r.length;
        for (double[] row : r)
            for (int i = 0; i < n; ++i)
                for (int j = i; j < n; ++j)
                    a[i][j] += (row[i] - rhs[i]) * (row[j] - rhs[j]);
        for (int i = 0; i < n; ++i) {
            v[i][i] = 1;
            for (int j = i; j < n; ++j)
                a[j][i] = a[i][j] = a[i][j] / Math.max(1, r.length - 1);
        }
        if (algorithm.equals("min_variance")) Arrays.fill(rhs, 1.);
        for (int sweep = 0; sweep < 64; ++sweep) {
            boolean changed = false;
            for (int p = 0; p < n; ++p) for (int q = p + 1; q < n; ++q) {
                double off = a[p][q];
                if (Math.abs(off) <= Math.ulp(1.) *
                    Math.max(Math.abs(a[p][p]), Math.abs(a[q][q]))) continue;
                changed = true;
                double tau = (a[q][q] - a[p][p]) / (2 * off);
                double t = Math.copySign(1., tau) / (Math.abs(tau) + Math.hypot(1., tau));
                double c = 1 / Math.sqrt(1 + t*t), s = t*c;
                a[p][p] -= t * off;
                a[q][q] += t * off;
                a[p][q] = a[q][p] = 0;
                for (int i = 0; i < n; ++i) {
                    if (i != p && i != q) {
                        double x = a[i][p], y = a[i][q];
                        a[p][i] = a[i][p] = c*x - s*y;
                        a[q][i] = a[i][q] = s*x + c*y;
                    }
                    double x = v[i][p], y = v[i][q];
                    v[i][p] = c*x - s*y;
                    v[i][q] = s*x + c*y;
                }
            }
            if (!changed) break;
        }
        double largest = 0;
        for (int i = 0; i < n; ++i) largest = Math.max(largest, Math.abs(a[i][i]));
        for (int k = 0; k < n; ++k) {
            if (Math.abs(a[k][k]) <= 1e-15 * largest) continue;
            double projection = 0;
            for (int i = 0; i < n; ++i) projection += v[i][k] * rhs[i];
            for (int i = 0; i < n; ++i) result[i] += v[i][k] * (projection / a[k][k]);
        }
        return result;
    }

    private static double[] solve(double[][] a) {
        int n = a.length;
        for (int p = 0; p < n; p++) {
            int pivot = p;
            for (int i = p + 1; i < n; i++) if (Math.abs(a[i][p]) > Math.abs(a[pivot][p])) pivot = i;
            double[] tmp = a[p]; a[p] = a[pivot]; a[pivot] = tmp;
            if (Math.abs(a[p][p]) < 1e-14) throw new IllegalArgumentException("singular covariance matrix");
            double scale = a[p][p];
            for (int j = p; j <= n; j++) a[p][j] /= scale;
            for (int i = 0; i < n; i++) if (i != p) {
                double factor = a[i][p];
                for (int j = p; j <= n; j++) a[i][j] -= factor * a[p][j];
            }
        }
        double[] x = new double[n];
        for (int i = 0; i < n; i++) x[i] = a[i][n];
        return x;
    }

    public static double[] projectSimplex(double[] v) {
        if (v.length == 0) throw new IllegalArgumentException("weights cannot be empty");
        double[] sorted = v.clone(); Arrays.sort(sorted);
        double sum = 0, theta = 0;
        for (int i = 0; i < v.length; i++) {
            double value = sorted[v.length - 1 - i]; sum += value;
            double t = (sum - 1) / (i + 1);
            if (value - t > 0) theta = t;
        }
        double[] out = new double[v.length]; double total = 0;
        for (int i = 0; i < v.length; i++) { out[i] = Math.max(v[i] - theta, 0); total += out[i]; }
        if (!(total > 0)) { Arrays.fill(out, 1.0 / v.length); return out; }
        for (int i = 0; i < out.length; i++) out[i] /= total;
        return out;
    }

    /** Risk-budget allocation from data/processors/funds/_utils.py. */
    public static double[] calculateRiskBudgetWeights(double[][] covariance, double[] riskBudget) {
        if (riskBudget == null || riskBudget.length == 0) throw new IllegalArgumentException("risk_budget_weights list cannot be empty");
        int n = riskBudget.length;
        if (covariance == null || covariance.length != n) throw new IllegalArgumentException("covariance shape must match risk budgets");
        for (int i = 0; i < n; i++) {
            if (covariance[i] == null || covariance[i].length != n) throw new IllegalArgumentException("covariance must be square");
            if (!(riskBudget[i] > 0) || !Double.isFinite(riskBudget[i])) throw new IllegalArgumentException("risk budgets must be positive");
            for (double value : covariance[i]) if (!Double.isFinite(value)) throw new IllegalArgumentException("covariance must be finite");
        }
        double[] weights = new double[n]; Arrays.fill(weights, 1.0 / n);
        if (!Double.isFinite(riskBudgetObjective(covariance, weights, riskBudget)))
            throw new IllegalArgumentException("covariance must have positive portfolio variance");
        return localSearch(w -> riskBudgetObjective(covariance, w, riskBudget), weights, 100, 1e-6, 0);
    }

    static double[] riskParityWeights(double[][] covariance) {
        double[] target = new double[covariance.length];
        Arrays.fill(target, 1.0 / target.length);
        return normalizeClip(localSearch(w -> {
            double variance = 0;
            for (int i = 0; i < w.length; i++) variance += w[i] * dot(covariance[i], w);
            return variance <= 1e-18 ? 0 : riskBudgetObjective(covariance, w, target);
        }, target, 1000, 1e-14, 1e-6));
    }

    private static double riskBudgetObjective(double[][] covariance, double[] weights, double[] budget) {
        double[] sigmaW = new double[weights.length];
        for (int i = 0; i < weights.length; i++) for (int j = 0; j < weights.length; j++) sigmaW[i] += covariance[i][j] * weights[j];
        double variance = 0; for (int i = 0; i < weights.length; i++) variance += weights[i] * sigmaW[i];
        if (!(variance > 0)) return Double.POSITIVE_INFINITY;
        double objective = 0;
        for (int i = 0; i < weights.length; i++) { double delta = weights[i] * sigmaW[i] / variance - budget[i]; objective += delta * delta; }
        return objective;
    }

    private static double[] dirichletOne(NumpyRandom rng, int n) {
        double[] w = new double[n]; double sum = 0;
        for (int i = 0; i < n; i++) { w[i] = rng.standardExponential(); sum += w[i]; }
        for (int i = 0; i < n; i++) w[i] /= sum;
        return w;
    }

    private static double[] portfolioReturns(double[][] r, double[] w) {
        double[] p = new double[r.length];
        for (int i = 0; i < r.length; i++) for (int j = 0; j < w.length; j++) p[i] += r[i][j] * w[j];
        return p;
    }

    public static Map<String, Double> metrics(double[] r) {
        if (r.length == 0) throw new IllegalArgumentException("returns cannot be empty");
        int n = r.length, hits = 0, negatives = 0;
        double capital = 1, peak = 1, mdd = 0, sum = 0, gains = 0, losses = 0;
        double[] sorted = r.clone();
        for (double x : r) {
            if (!Double.isFinite(x) || x <= -1) throw new IllegalArgumentException("returns must be finite and greater than -100%");
            sum += x; if (x > 0) { hits++; gains += x; } if (x < 0) { negatives++; losses -= x; }
            capital *= 1 + x; peak = Math.max(peak, capital); mdd = Math.min(mdd, capital / peak - 1);
        }
        double mean = sum / n, variance = 0, downside = 0, negativeMean = 0;
        for (double x : r) if (x < 0) negativeMean += x;
        if (negatives > 0) negativeMean /= negatives;
        double m3 = 0, m4 = 0;
        for (double x : r) {
            double delta = x - mean, square = delta * delta;
            variance += square; m3 += square * delta; m4 += square * square;
            if (x < 0) downside += (x - negativeMean) * (x - negativeMean);
        }
        double volDaily = n > 1 ? Math.sqrt(variance / (n - 1)) : 0;
        double vol = volDaily * Math.sqrt(252), dvol = negatives > 1 ? Math.sqrt(downside / (negatives - 1)) * Math.sqrt(252) : 0;
        double ann = Math.pow(capital, 252.0 / n) - 1;
        double populationVariance = variance / n;
        double skew = n <= 2 ? 0 : populationVariance == 0 ? Double.NaN : (m3 / n) / Math.pow(populationVariance, 1.5);
        double kurtosis = n <= 3 ? 0 : populationVariance == 0 ? Double.NaN : (m4 / n) / (populationVariance * populationVariance) - 3;
        double omega = losses > 0 ? gains / losses : Double.POSITIVE_INFINITY;
        Arrays.sort(sorted); double q = .05 * (n - 1); int lo = (int) q;
        double var = sorted[lo] + (sorted[(int) Math.ceil(q)] - sorted[lo]) * (q - lo);
        double tail = 0; int count = 0; for (double x : r) if (x <= var) { tail += x; count++; }
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("sharpe", vol > 0 ? ann / vol : 0); m.put("sortino", dvol > 0 ? ann / dvol : 0);
        m.put("calmar", mdd != 0 ? ann / Math.abs(mdd) : 0); m.put("ann_return", ann);
        m.put("total_return", capital - 1); m.put("hit_ratio", (double) hits / n); m.put("ann_vol", vol);
        m.put("max_drawdown", mdd); m.put("mdd_vol", vol > 0 ? Math.abs(mdd) / vol : 0);
        m.put("var", var); m.put("cvar", count > 0 ? tail / count : var); m.put("worst", sorted[0]);
        m.put("n", (double) n); m.put("omega", omega); m.put("skew", skew); m.put("kurtosis", kurtosis);
        m.put("best", sorted[n - 1]); m.put("mean_daily", mean); m.put("vol_daily", volDaily);
        return m;
    }

    private static void validate(double[][] r, String metric, String direction, String algorithm, int iterations) {
        if (r == null || r.length == 0 || r[0] == null || r[0].length == 0) throw new IllegalArgumentException("returns matrix cannot be empty");
        int n = r[0].length;
        for (double[] row : r) {
            if (row == null || row.length != n) throw new IllegalArgumentException("returns matrix must be rectangular");
            for (double x : row) if (!Double.isFinite(x) || x <= -1) throw new IllegalArgumentException("invalid return");
        }
        if (!METRICS.contains(metric)) throw new IllegalArgumentException("unknown metric: " + metric);
        if (!Set.of("higher", "lower").contains(direction)) throw new IllegalArgumentException("invalid direction");
        if (!Set.of("equal_weight", "random_search", "min_variance", "max_sharpe", "slsqp", "differential_evolution").contains(algorithm))
            throw new IllegalArgumentException("unsupported algorithm: " + algorithm);
        if (iterations < 0 || iterations > 1_000_000) throw new IllegalArgumentException("invalid iteration count");
    }
}
