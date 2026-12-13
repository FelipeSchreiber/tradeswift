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
        Random random = new Random(seed);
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
            for (int restart = 0; restart < 6; restart++) localSearch(tracker::evaluate, dirichletOne(numpyRandom, assets), maxIterations);
        } else {
            int populationSize = Math.max(5, 15 * assets);
            int generations = 80;
            double[][] population = new double[populationSize][assets];
            double[] fitness = new double[populationSize];
            for (int p = 0; p < populationSize; p++) {
                for (int j = 0; j < assets; j++) population[p][j] = -4 + 8 * random.nextDouble();
                fitness[p] = tracker.evaluate(softmax(population[p]));
            }
            for (int generation = 0; generation < generations; generation++) {
                double[][] nextPopulation = new double[populationSize][];
                for (int p = 0; p < populationSize; p++) nextPopulation[p] = population[p].clone();
                double[] nextFitness = fitness.clone();
                for (int p = 0; p < populationSize; p++) {
                    int a, b, c;
                    do { a = random.nextInt(populationSize); } while (a == p);
                    do { b = random.nextInt(populationSize); } while (b == p || b == a);
                    do { c = random.nextInt(populationSize); } while (c == p || c == a || c == b);
                    int forced = random.nextInt(assets); double[] trial = population[p].clone();
                    for (int j = 0; j < assets; j++) if (j == forced || random.nextDouble() < .7)
                        trial[j] = Math.max(-4, Math.min(4, population[a][j] + .8 * (population[b][j] - population[c][j])));
                    double value = tracker.evaluate(softmax(trial));
                    if (value < fitness[p]) { nextPopulation[p] = trial; nextFitness[p] = value; }
                }
                population = nextPopulation; fitness = nextFitness;
            }
            int bestIndex = 0; for (int i = 1; i < populationSize; i++) if (fitness[i] < fitness[bestIndex]) bestIndex = i;
            localSearch(tracker::evaluate, softmax(population[bestIndex]), Math.min(20, iterations));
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
        final double[][] bestWeights = {new double[assets]};
        final Map<String, Double>[] bestMetrics = new Map[]{Map.of()};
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
                best[0] = value; bestWeights[0] = weights.clone(); bestMetrics[0] = metrics(portfolioReturns(returns, weights));
                Map<String, Object> point = new LinkedHashMap<>(); point.put("n", evaluations[0]); point.put("value", -value); history.add(point);
            }
            return value;
        };
        double[] initial = new double[assets]; Arrays.fill(initial, 1.0 / assets);
        localSearch(objective, initial, Math.max(1, maxIterations));
        return new Result(bestWeights[0], bestMetrics[0], evaluations[0], List.copyOf(history));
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

    private static void localSearch(ToDoubleFunction<double[]> evaluate, double[] initial, int maxIterations) {
        double[] weights = normalizeClip(initial); double value = evaluate.applyAsDouble(weights);
        int n = weights.length; double[][] hessian = new double[n][n];
        for (int i = 0; i < n; i++) hessian[i][i] = 1;
        for (int iteration = 0; iteration < maxIterations; iteration++) {
            double[] gradient = new double[n];
            for (int j = 0; j < n; j++) {
                double[] shifted = weights.clone(); shifted[j] += 1e-6;
                gradient[j] = (evaluate.applyAsDouble(projectSimplex(shifted)) - value) / 1e-6;
            }
            double[] inverseGradient, inverseOnes;
            try { inverseGradient = solveSystem(hessian, gradient); inverseOnes = solveSystem(hessian, ones(n)); }
            catch (IllegalArgumentException singular) { break; }
            double numerator = 0, denominator = 0;
            for (int i = 0; i < n; i++) { numerator += inverseGradient[i]; denominator += inverseOnes[i]; }
            if (Math.abs(denominator) < 1e-14) break;
            double multiplier = -numerator / denominator; double[] direction = new double[n]; double norm = 0;
            for (int i = 0; i < n; i++) { direction[i] = -inverseGradient[i] - multiplier * inverseOnes[i]; norm = Math.max(norm, Math.abs(direction[i])); }
            if (norm < 1e-10) break;
            boolean accepted = false; double step = 1; double[] next = null; double nextValue = value;
            for (int backtrack = 0; backtrack < 32; backtrack++, step *= .5) {
                double[] trial = new double[n]; for (int j = 0; j < n; j++) trial[j] = weights[j] + step * direction[j];
                trial = projectSimplex(trial); double candidate = evaluate.applyAsDouble(trial);
                if (candidate < value - 1e-12) { next = trial; nextValue = candidate; accepted = true; break; }
            }
            if (!accepted) break;
            double[] nextGradient = new double[n];
            for (int j = 0; j < n; j++) { double[] shifted = next.clone(); shifted[j] += 1e-6; nextGradient[j] = (evaluate.applyAsDouble(projectSimplex(shifted)) - nextValue) / 1e-6; }
            double[] s = new double[n], y = new double[n], bs = new double[n]; double sy = 0, sbs = 0;
            for (int i = 0; i < n; i++) { s[i] = next[i] - weights[i]; y[i] = nextGradient[i] - gradient[i]; for (int j = 0; j < n; j++) bs[i] += hessian[i][j] * s[j]; sy += s[i] * y[i]; sbs += s[i] * bs[i]; }
            if (sy > 1e-12 && sbs > 1e-12) for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) hessian[i][j] += y[i] * y[j] / sy - bs[i] * bs[j] / sbs;
            weights = next; value = nextValue;
        }
    }

    private static double[] ones(int n) { double[] values = new double[n]; Arrays.fill(values, 1); return values; }
    private static double[] solveSystem(double[][] matrix, double[] rhs) {
        int n = rhs.length; double[][] augmented = new double[n][n + 1];
        for (int i = 0; i < n; i++) { System.arraycopy(matrix[i], 0, augmented[i], 0, n); augmented[i][n] = rhs[i]; }
        return solve(augmented);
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

    private static double[] analyticalWeights(double[][] r, String algorithm) {
        int n = r[0].length;
        double[] mean = new double[n];
        double[][] cov = new double[n][n];
        for (double[] row : r) for (int j = 0; j < n; j++) mean[j] += row[j] / r.length;
        for (double[] row : r) for (int i = 0; i < n; i++) for (int j = 0; j < n; j++)
            cov[i][j] += (row[i] - mean[i]) * (row[j] - mean[j]) / Math.max(1, r.length - 1);
        double[][] a = new double[n][n + 1];
        for (int i = 0; i < n; i++) {
            System.arraycopy(cov[i], 0, a[i], 0, n);
            a[i][i] += 1e-10;
            a[i][n] = algorithm.equals("min_variance") ? 1.0 : mean[i];
        }
        double[] x = solve(a);
        return x;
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
        double objective = riskBudgetObjective(covariance, weights, riskBudget);
        for (int iteration = 0; iteration < 10_000; iteration++) {
            double[] gradient = riskBudgetGradient(covariance, weights, riskBudget);
            double step = 1.0;
            double[] next = weights;
            double nextObjective = objective;
            for (int backtrack = 0; backtrack < 60; backtrack++, step *= 0.5) {
                double[] trial = new double[n];
                for (int i = 0; i < n; i++) trial[i] = weights[i] - step * gradient[i];
                trial = projectSimplex(trial);
                double trialObjective = riskBudgetObjective(covariance, trial, riskBudget);
                if (trialObjective < objective) { next = trial; nextObjective = trialObjective; break; }
            }
            double movement = 0;
            for (int i = 0; i < n; i++) movement = Math.max(movement, Math.abs(next[i] - weights[i]));
            if (next == weights || movement < 1e-12) break;
            weights = next; objective = nextObjective;
        }
        return weights;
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

    private static double[] riskBudgetGradient(double[][] covariance, double[] weights, double[] budget) {
        int n = weights.length; double[] sigmaW = new double[n], denominatorGradient = new double[n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
            sigmaW[i] += covariance[i][j] * weights[j];
            denominatorGradient[i] += covariance[i][j] * weights[j] + covariance[j][i] * weights[j];
        }
        double variance = 0; for (int i = 0; i < n; i++) variance += weights[i] * sigmaW[i];
        double[] contribution = new double[n], gradient = new double[n];
        for (int i = 0; i < n; i++) contribution[i] = weights[i] * sigmaW[i] / variance;
        for (int k = 0; k < n; k++) for (int i = 0; i < n; i++) {
            double derivative = ((i == k ? sigmaW[i] : 0) + weights[i] * covariance[i][k]) / variance
                    - weights[i] * sigmaW[i] * denominatorGradient[k] / (variance * variance);
            gradient[k] += 2 * (contribution[i] - budget[i]) * derivative;
        }
        return gradient;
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
