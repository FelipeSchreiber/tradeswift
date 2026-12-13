package com.tradeswift.math;

import com.tradeswift.domain.StrategyPortfolio;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Strategy-level allocation helpers from quant.signals.laboratorio_allocation. */
public final class StrategyAllocation {
    private static final int TRADING_DAYS = 252;
    private StrategyAllocation() {}

    public record ReturnsMatrix(List<String> dates, List<String> names, double[][] values) {}

    public static ReturnsMatrix returnsMatrix(List<StrategyPortfolio.Strategy> strategies) {
        if (strategies == null || strategies.isEmpty()) throw new IllegalArgumentException("Lista de estrategias vazia.");
        List<String> names = new ArrayList<>();
        List<Map<String, Double>> byStrategy = new ArrayList<>();
        TreeSet<String> common = null;
        for (var strategy : strategies) {
            String name = strategy.name();
            if (names.contains(name)) name = name + "_" + names.size();
            names.add(name);
            Map<String, Double> series = new LinkedHashMap<>();
            for (Map<String, Object> point : strategy.portfolio().data()) {
                Object dateValue = point.get("date");
                if (dateValue == null) throw new IllegalArgumentException("Strategy return date is missing");
                String date = dateValue.toString();
                Object raw = point.get("returns");
                Double value = raw == null ? null : raw instanceof Number number ? number.doubleValue() : null;
                if (raw != null && value == null) throw new IllegalArgumentException("Strategy returns must be numeric");
                if (series.containsKey(date)) throw new IllegalArgumentException("Duplicate strategy return date: " + date);
                series.put(date, value);
            }
            byStrategy.add(series);
            if (common == null) common = new TreeSet<>(series.keySet()); else common.retainAll(series.keySet());
        }
        TreeSet<String> complete = new TreeSet<>();
        if (common != null) for (String date : common) {
            boolean valid = true;
            for (Map<String, Double> series : byStrategy) {
                Double value = series.get(date);
                if (value == null || value.isNaN()) { valid = false; break; }
            }
            if (valid) complete.add(date);
        }
        if (complete.isEmpty()) throw new IllegalArgumentException("Sem datas em comum entre as estrategias apos alinhamento.");
        List<String> dates = List.copyOf(complete);
        double[][] values = new double[dates.size()][strategies.size()];
        for (int row = 0; row < dates.size(); row++) for (int column = 0; column < strategies.size(); column++)
            values[row][column] = byStrategy.get(column).get(dates.get(row));
        return new ReturnsMatrix(dates, List.copyOf(names), values);
    }

    public static Map<String, Double> equalWeight(List<StrategyPortfolio.Strategy> strategies) {
        ReturnsMatrix matrix = returnsMatrix(strategies);
        double[] weights = new double[matrix.names().size()];
        Arrays.fill(weights, 1.0 / weights.length);
        return namedWeights(matrix.names(), weights);
    }

    public static Map<String, Double> markowitz(List<StrategyPortfolio.Strategy> strategies) {
        return markowitz(strategies, 0.0, 0.0, 1000);
    }

    public static Map<String, Double> markowitz(List<StrategyPortfolio.Strategy> strategies, double riskFree) {
        return markowitz(strategies, riskFree, 0.0, 1000);
    }

    public static Map<String, Double> markowitz(List<StrategyPortfolio.Strategy> strategies,
                                                 double riskFree, double l2Regularization) {
        return markowitz(strategies, riskFree, l2Regularization, 1000);
    }

    public static Map<String, Double> markowitz(List<StrategyPortfolio.Strategy> strategies,
                                                 double riskFree, double l2Regularization,
                                                 int iterations) {
        if (!Double.isFinite(riskFree) || !Double.isFinite(l2Regularization) || l2Regularization < 0)
            throw new IllegalArgumentException("risk_free and l2_reg must be finite; l2_reg must be non-negative");
        ReturnsMatrix matrix = returnsMatrix(strategies);
        var result = PortfolioOptimizer.optimizeMarkowitz(matrix.values(), riskFree, l2Regularization, Math.max(iterations, 1));
        return namedWeights(matrix.names(), normalize(result.weights()));
    }

    public static Map<String, Double> riskParity(List<StrategyPortfolio.Strategy> strategies) {
        ReturnsMatrix matrix = returnsMatrix(strategies);
        if (matrix.values().length < 2) throw new IllegalArgumentException("risk parity requires at least two common dates");
        double[][] covariance = covariance(matrix.values());
        double[] budget = new double[covariance.length]; Arrays.fill(budget, 1.0 / budget.length);
        double variance = 0;
        for (int i = 0; i < budget.length; i++) for (int j = 0; j < budget.length; j++) variance += budget[i] * covariance[i][j] * budget[j];
        if (variance <= 1e-18) return namedWeights(matrix.names(), budget);
        return namedWeights(matrix.names(), PortfolioOptimizer.calculateRiskBudgetWeights(covariance, budget));
    }

    public static Map<String, Double> portfolioMetrics(ReturnsMatrix matrix, Map<String, Double> weights) {
        double[] w = new double[matrix.names().size()];
        for (int i = 0; i < w.length; i++) w[i] = weights.getOrDefault(matrix.names().get(i), 0.0);
        double[] returns = new double[matrix.values().length];
        for (int r = 0; r < returns.length; r++) for (int c = 0; c < w.length; c++) returns[r] += matrix.values()[r][c] * w[c];
        double mean = Arrays.stream(returns).average().orElseThrow();
        double variance = 0;
        for (double value : returns) variance += (value - mean) * (value - mean);
        double vol = returns.length > 1 ? Math.sqrt(variance / (returns.length - 1)) : Double.NaN;
        LinkedHashMap<String, Double> result = new LinkedHashMap<>();
        double annualReturn = mean * TRADING_DAYS, annualVolatility = vol * Math.sqrt(TRADING_DAYS);
        result.put("ret_anual", annualReturn); result.put("vol_anual", annualVolatility);
        result.put("sharpe", annualVolatility > 0 ? annualReturn / annualVolatility : Double.NaN);
        return result;
    }

    private static double[][] covariance(double[][] values) {
        int rows = values.length, columns = values[0].length;
        double[] means = new double[columns];
        for (double[] row : values) for (int c = 0; c < columns; c++) means[c] += row[c] / rows;
        double[][] covariance = new double[columns][columns];
        for (double[] row : values) for (int i = 0; i < columns; i++) for (int j = 0; j < columns; j++)
            covariance[i][j] += (row[i] - means[i]) * (row[j] - means[j]) / (rows - 1);
        return covariance;
    }

    private static double[] normalize(double[] weights) {
        double total = 0;
        for (int i = 0; i < weights.length; i++) { weights[i] = Math.max(0, weights[i]); total += weights[i]; }
        if (total <= 0) Arrays.fill(weights, 1.0 / weights.length);
        else for (int i = 0; i < weights.length; i++) weights[i] /= total;
        return weights;
    }

    private static Map<String, Double> namedWeights(List<String> names, double[] weights) {
        LinkedHashMap<String, Double> result = new LinkedHashMap<>();
        for (int i = 0; i < names.size(); i++) result.put(names.get(i), weights[i]);
        return result;
    }
}
