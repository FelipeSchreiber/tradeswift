package com.tradeswift.math;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class StrategyEvaluation {
    private StrategyEvaluation() {}

    public static double[] equityCurve(double[] returns) {
        double[] result = new double[returns.length];
        double capital = 1;
        for (int i = 0; i < returns.length; i++) result[i] = capital *= 1 + returns[i];
        return result;
    }

    public static double[] drawdownSeries(double[] returns) {
        double[] equity = equityCurve(returns), result = new double[returns.length];
        double peak = 0;
        for (int i = 0; i < equity.length; i++) {
            peak = Math.max(peak, equity[i]);
            result[i] = equity[i] / peak - 1;
        }
        return result;
    }

    public static Map<String, Object> computeMetrics(double[] returns, int frequency) {
        if (returns.length == 0) return null;
        return metrics(returns, frequency, 0.05);
    }

    public static Map<String, Object> computeMetrics(double[] returns) {
        return computeMetrics(returns, 252);
    }

    public static Map<String, Object> metricsForRange(List<LocalDate> dates, double[] returns,
                                                      LocalDate start, LocalDate end, int frequency) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < returns.length; i++) order.add(i);
        order.sort(Comparator.comparing(dates::get));
        double[] selected = order.stream().filter(i -> (start == null || !dates.get(i).isBefore(start))
                        && (end == null || !dates.get(i).isAfter(end)))
                .mapToDouble(i -> returns[i]).toArray();
        return computeMetrics(selected, frequency);
    }

    public static List<Map<String, Object>> metricsByPeriod(List<LocalDate> dates, double[] returns,
                                                              int frequency, String by) {
        Map<String, List<Double>> groups = new TreeMap<>();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < returns.length; i++) order.add(i);
        order.sort(Comparator.comparing(dates::get));
        for (int i : order) {
            LocalDate date = dates.get(i);
            String period = switch (by.toLowerCase()) {
                case "year", "y", "a", "annual" -> String.format("%04d", date.getYear());
                case "quarter", "q" -> String.format("%04dQ%d", date.getYear(), date.get(IsoFields.QUARTER_OF_YEAR));
                case "month", "m" -> String.format("%04d-%02d", date.getYear(), date.getMonthValue());
                default -> throw new IllegalArgumentException("unsupported period frequency: " + by);
            };
            groups.computeIfAbsent(period, ignored -> new ArrayList<>()).add(returns[i]);
        }
        List<Map<String, Object>> result = new ArrayList<>();
        groups.forEach((period, values) -> result.add(Map.of("period", period,
                "metrics", computeMetrics(values.stream().mapToDouble(Double::doubleValue).toArray(), frequency))));
        result.add(Map.of("period", "Total", "metrics", computeMetrics(returns, frequency)));
        return result;
    }

    public static List<List<Map<String, Object>>> drawdownEpisodes(double[] equity,
                                                                   List<LocalDate> dates, int topN) {
        if (equity.length == 0) throw new IllegalArgumentException("equity must not be empty");
        if (equity.length != dates.size()) throw new IllegalArgumentException("equity and dates must have equal lengths");
        List<Map<String, Object>> all = episodes(equity, dates);
        List<Map<String, Object>> depth = all.stream()
                .sorted(Comparator.comparingDouble(e -> ((Number) e.get("depth_pct")).doubleValue()))
                .limit(Math.max(0, topN)).toList();
        List<Map<String, Object>> duration = all.stream()
                .sorted(Comparator.comparingInt((Map<String, Object> e) -> ((Number) e.get("duration_days")).intValue()).reversed())
                .limit(Math.max(0, topN)).toList();
        return List.of(depth, duration);
    }

    public static double totalReturn(double[] returns) {
        return returns.length == 0 ? 0 : equityCurve(returns)[returns.length - 1] - 1;
    }

    public static double annualizedReturn(double[] returns, int frequency) {
        if (returns.length == 0) return Double.NaN;
        return Math.pow(equityCurve(returns)[returns.length - 1], (double) frequency / returns.length) - 1;
    }

    public static double annualizedVolatility(double[] returns, int frequency) {
        return sampleDeviation(sumSquaredDeviations(returns), returns.length) * Math.sqrt(frequency);
    }

    public static double downsideVolatility(double[] returns, int frequency) {
        double[] negative = Arrays.stream(returns).filter(value -> value < 0).toArray();
        double mean = Arrays.stream(negative).average().orElse(0);
        double squares = Arrays.stream(negative).map(value -> (value - mean) * (value - mean)).sum();
        return sampleDeviation(squares, negative.length) * Math.sqrt(frequency);
    }

    public static double sharpeRatio(double[] returns, int frequency) {
        double volatility = annualizedVolatility(returns, frequency);
        return volatility > 0 ? annualizedReturn(returns, frequency) / volatility : 0;
    }

    public static double sortinoRatio(double[] returns, int frequency) {
        double volatility = downsideVolatility(returns, frequency);
        return volatility > 0 ? annualizedReturn(returns, frequency) / volatility : 0;
    }

    public static double maxDrawdown(double[] returns) {
        return Arrays.stream(drawdownSeries(returns)).min().orElse(0);
    }

    public static double calmarRatio(double[] returns, int frequency) {
        double drawdown = Math.abs(maxDrawdown(returns));
        return drawdown > 0 ? annualizedReturn(returns, frequency) / drawdown : 0;
    }

    public static double valueAtRisk(double[] returns, double alpha) {
        if (returns.length == 0) return 0;
        if (!(alpha >= 0 && alpha <= 1)) throw new IllegalArgumentException("alpha must be between 0 and 1");
        double[] sorted = returns.clone();
        Arrays.sort(sorted);
        double position = alpha * (sorted.length - 1);
        int lower = (int) position;
        return sorted[lower] + (sorted[(int) Math.ceil(position)] - sorted[lower]) * (position - lower);
    }

    public static double conditionalValueAtRisk(double[] returns, double alpha) {
        if (returns.length == 0) return 0;
        double var = valueAtRisk(returns, alpha), sum = 0;
        int count = 0;
        for (double value : returns) if (value <= var) { sum += value; count++; }
        return count == 0 ? var : sum / count;
    }

    public static double worstReturn(double[] returns) {
        return Arrays.stream(returns).min().orElse(0);
    }

    public static double maximumDrawdownToVolatility(double[] returns, int frequency) {
        double volatility = annualizedVolatility(returns, frequency);
        return volatility > 0 ? Math.abs(maxDrawdown(returns)) / volatility : 0;
    }

    public static double hitRatio(double[] returns) {
        return returns.length == 0 ? 0 : (double) Arrays.stream(returns).filter(value -> value > 0).count() / returns.length;
    }

    public static double omegaRatio(double[] returns, double threshold) {
        double gains = 0, losses = 0;
        for (double value : returns) {
            if (value > threshold) gains += value - threshold;
            else if (value < threshold) losses += threshold - value;
        }
        return losses > 0 ? gains / losses : Double.POSITIVE_INFINITY;
    }

    public static double skewness(double[] returns) {
        if (returns.length <= 2) return 0;
        double mean = Arrays.stream(returns).average().orElse(0), m2 = 0, m3 = 0;
        for (double value : returns) {
            double delta = value - mean, square = delta * delta;
            m2 += square;
            m3 += square * delta;
        }
        m2 /= returns.length;
        m3 /= returns.length;
        return m2 == 0 ? Double.NaN : m3 / Math.pow(m2, 1.5);
    }

    public static double excessKurtosis(double[] returns) {
        if (returns.length <= 3) return 0;
        double mean = Arrays.stream(returns).average().orElse(0), m2 = 0, m4 = 0;
        for (double value : returns) {
            double delta = value - mean, square = delta * delta;
            m2 += square;
            m4 += square * square;
        }
        m2 /= returns.length;
        m4 /= returns.length;
        return m2 == 0 ? Double.NaN : m4 / (m2 * m2) - 3;
    }

    public static double valueAtRisk(double[] returns) { return valueAtRisk(returns, 0.05); }
    public static double conditionalValueAtRisk(double[] returns) { return conditionalValueAtRisk(returns, 0.05); }
    public static double sharpeRatio(double[] returns) { return sharpeRatio(returns, 252); }
    public static double sortinoRatio(double[] returns) { return sortinoRatio(returns, 252); }
    public static double annualizedReturn(double[] returns) { return annualizedReturn(returns, 252); }
    public static double annualizedVolatility(double[] returns) { return annualizedVolatility(returns, 252); }
    public static double downsideVolatility(double[] returns) { return downsideVolatility(returns, 252); }
    public static double calmarRatio(double[] returns) { return calmarRatio(returns, 252); }
    public static double maximumDrawdownToVolatility(double[] returns) { return maximumDrawdownToVolatility(returns, 252); }

    private static double sumSquaredDeviations(double[] values) {
        if (values.length == 0) return 0;
        double mean = Arrays.stream(values).average().orElse(0), squares = 0;
        for (double value : values) squares += (value - mean) * (value - mean);
        return squares;
    }

    public static Map<String, Object> evaluate(List<LocalDate> dates, List<Double> values, String id, String name, String model) {
        int n = values.size();
        double[] r = values.stream().mapToDouble(Double::doubleValue).toArray();
        double[] equity = new double[n], drawdown = new double[n];
        double capital = 1, peak = 0;
        Map<Integer, List<Double>> years = new TreeMap<>();
        for (int i = 0; i < n; i++) {
            if (dates.get(i).isBefore(LocalDate.of(1677, 9, 22)) || dates.get(i).isAfter(LocalDate.of(2262, 4, 11)))
                throw new ArithmeticException("Date is outside the supported range");
            capital *= 1 + r[i];
            equity[i] = capital;
            peak = Math.max(peak, capital);
            drawdown[i] = capital / peak - 1;
            years.computeIfAbsent(dates.get(i).getYear(), k -> new ArrayList<>()).add(r[i]);
        }
        List<Map<String, Object>> episodes = episodes(equity, dates);
        List<Map<String, Object>> depth = episodes.stream().sorted(Comparator.comparingDouble(e -> (double) e.get("depth_pct"))).limit(10).toList();
        List<Map<String, Object>> duration = episodes.stream().sorted(Comparator.comparingInt((Map<String, Object> e) -> (int) e.get("duration_days")).reversed()).limit(10).toList();
        Map<String, Object> metrics = metrics(r, 252, 0.05);
        List<Map<String, Object>> periods = new ArrayList<>();
        years.forEach((year, series) -> periods.add(Map.of("period", year.toString(), "metrics", metrics(series.stream().mapToDouble(Double::doubleValue).toArray(), 252, 0.05))));
        periods.add(Map.of("period", "Total", "metrics", metrics));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dates", dates.stream().map(LocalDate::toString).toList());
        result.put("equity", equity);
        result.put("drawdown", drawdown);
        result.put("returns", r);
        result.put("worst_drawdowns", depth);
        result.put("worst_underwater", duration);
        result.put("hist", histogram(r));
        result.put("metrics", metrics);
        result.put("by_period", periods);
        result.put("id", id);
        result.put("name", name);
        result.put("model", model);
        ensureFinite(result);
        return result;
    }

    private static List<Map<String, Object>> episodes(double[] equity, List<LocalDate> dates) {
        List<Map<String, Object>> result = new ArrayList<>();
        double peak = equity[0], min = peak;
        int start = -1;
        for (int i = 0; i < equity.length; i++) {
            if (equity[i] >= peak) {
                if (start >= 0) {
                    result.add(episode(dates, start, i - start, min, peak, true));
                    start = -1;
                }
                peak = equity[i];
            } else {
                if (start < 0) { start = i; min = equity[i]; }
                else min = Math.min(min, equity[i]);
            }
        }
        if (start >= 0) result.add(episode(dates, start, equity.length - start, min, peak, false));
        return result;
    }

    private static Map<String, Object> episode(List<LocalDate> dates, int start, int duration, double min, double peak, boolean recovered) {
        return Map.of("start", dates.get(start).toString(), "depth_pct", Math.rint((min / peak - 1) * 1_000_000) / 10_000,
                "duration_days", duration, "recovered", recovered);
    }

    private static Map<String, Object> histogram(double[] r) {
        double min = Arrays.stream(r).min().orElseThrow(), max = Arrays.stream(r).max().orElseThrow();
        if (min == max) { min -= 0.5; max += 0.5; }
        double step = (max - min) / 50;
        double[] edges = new double[51], centers = new double[50], density = new double[50];
        int[] counts = new int[50];
        for (int i = 0; i <= 50; i++) edges[i] = i == 50 ? max : min + i * step;
        for (double v : r) {
            int bin = Math.min(49, (int) ((v - min) / (max - min) * 50));
            if (bin > 0 && v < edges[bin]) bin--;
            if (bin < 49 && v >= edges[bin + 1]) bin++;
            counts[bin]++;
        }
        for (int i = 0; i < 50; i++) {
            centers[i] = (edges[i] + edges[i + 1]) / 2;
            density[i] = counts[i] / (edges[i + 1] - edges[i]) / r.length;
        }
        return Map.of("x", centers, "density", density);
    }

    private static Map<String, Object> metrics(double[] r, int frequency, double alpha) {
        int n = r.length, hits = 0, negatives = 0;
        double sum = 0, gains = 0, losses = 0, capital = 1, peak = 0, mdd = 0;
        double negativeSum = 0;
        for (double value : r) {
            sum += value;
            if (value > 0) { hits++; gains += value; }
            if (value < 0) { negatives++; losses -= value; negativeSum += value; }
            capital *= 1 + value;
            peak = Math.max(peak, capital);
            mdd = Math.min(mdd, capital / peak - 1);
        }
        double mean = sum / n, m2 = 0, m3 = 0, m4 = 0, downside = 0;
        double negativeMean = negatives == 0 ? 0 : negativeSum / negatives;
        for (double value : r) {
            double delta = value - mean, square = delta * delta;
            m2 += square;
            m3 += square * delta;
            m4 += square * square;
            if (value < 0) downside += (value - negativeMean) * (value - negativeMean);
        }
        double volDaily = sampleDeviation(m2, n);
        double vol = volDaily * Math.sqrt(frequency);
        double dvol = negatives > 1 ? Math.sqrt(downside / (negatives - 1)) * Math.sqrt(frequency) : 0;
        double ann = annualizedReturn(capital, n, frequency);
        double[] sorted = r.clone();
        Arrays.sort(sorted);
        double pos = alpha * (n - 1);
        int lo = (int) pos;
        double var = sorted[lo] + (sorted[(int) Math.ceil(pos)] - sorted[lo]) * (pos - lo);
        double tail = 0;
        int tailCount = 0;
        for (double v : r) if (v <= var) { tail += v; tailCount++; }
        double variance = m2 / n;
        boolean effectivelyConstant = variance <= Math.pow(Math.ulp(1.0) * mean, 2);
        double skew = n <= 2 ? 0 : effectivelyConstant ? Double.NaN : (m3 / n) / Math.pow(variance, 1.5);
        double kurtosis = n <= 3 ? 0 : effectivelyConstant ? Double.NaN : (m4 / n) / (variance * variance) - 3;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("n", n);
        result.put("total_return", capital - 1);
        result.put("ann_return", ann);
        result.put("ann_vol", vol);
        result.put("sharpe", vol > 0 ? ann / vol : 0);
        result.put("sortino", dvol > 0 ? ann / dvol : 0);
        result.put("calmar", mdd != 0 ? ann / Math.abs(mdd) : 0);
        result.put("max_drawdown", mdd);
        result.put("mdd_vol", vol > 0 ? Math.abs(mdd) / vol : 0);
        result.put("var", var);
        result.put("cvar", tailCount > 0 ? tail / tailCount : var);
        result.put("hit_ratio", (double) hits / n);
        result.put("omega", losses > 0 ? gains / losses : Double.POSITIVE_INFINITY);
        result.put("skew", skew);
        result.put("kurtosis", kurtosis);
        result.put("best", sorted[n - 1]);
        result.put("worst", sorted[0]);
        result.put("mean_daily", mean);
        result.put("vol_daily", volDaily);
        return result;
    }

    static double sampleDeviation(double squaredDeviations, int count) {
        return count > 1 ? Math.sqrt(squaredDeviations / (count - 1)) : 0;
    }

    static double annualizedReturn(double capital, int count) {
        return Math.pow(capital, 252.0 / count) - 1;
    }

    private static double annualizedReturn(double capital, int count, int frequency) {
        return Math.pow(capital, (double) frequency / count) - 1;
    }

    private static void ensureFinite(Object value) {
        if (value instanceof Double d && !Double.isFinite(d)) throw new ArithmeticException("Evaluation produced non-finite output");
        if (value instanceof double[] array) for (double d : array) ensureFinite(d);
        if (value instanceof Map<?, ?> map) map.values().forEach(StrategyEvaluation::ensureFinite);
        if (value instanceof Iterable<?> values) values.forEach(StrategyEvaluation::ensureFinite);
    }
}
