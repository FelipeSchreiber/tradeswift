package com.tradeswift.math;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class StrategyEvaluation {
    private StrategyEvaluation() {}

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
        Map<String, Object> metrics = metrics(r);
        List<Map<String, Object>> periods = new ArrayList<>();
        years.forEach((year, series) -> periods.add(Map.of("period", year.toString(), "metrics", metrics(series.stream().mapToDouble(Double::doubleValue).toArray()))));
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

    private static Map<String, Object> metrics(double[] r) {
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
        double vol = volDaily * Math.sqrt(252);
        double dvol = negatives > 1 ? Math.sqrt(downside / (negatives - 1)) * Math.sqrt(252) : 0;
        double ann = annualizedReturn(capital, n);
        double[] sorted = r.clone();
        Arrays.sort(sorted);
        double pos = 0.05 * (n - 1);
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

    private static void ensureFinite(Object value) {
        if (value instanceof Double d && !Double.isFinite(d)) throw new ArithmeticException("Evaluation produced non-finite output");
        if (value instanceof double[] array) for (double d : array) ensureFinite(d);
        if (value instanceof Map<?, ?> map) map.values().forEach(StrategyEvaluation::ensureFinite);
        if (value instanceof Iterable<?> values) values.forEach(StrategyEvaluation::ensureFinite);
    }
}
