package com.tradeswift.funds;

import java.util.Arrays;

/** Variance and covariance workflows from data/processors/funds/_utils.py. */
public final class FundRisk {
    private FundRisk() {}

    private static int validate(double[][] returns) {
        if (returns.length == 0 || returns[0].length == 0)
            throw new IllegalArgumentException("fund returns must be nonempty");
        int width = returns[0].length;
        for (double[] row : returns)
            if (row.length != width) throw new IllegalArgumentException("ragged returns");
        return width;
    }

    public static double[][] ewmaCovariance(double[][] returns, double decay) {
        int n = validate(returns);
        double[][] result = new double[returns.length][n * (n - 1) / 2];
        for (int t = 0; t < returns.length; ++t) {
            int k = 0;
            for (int i = 0; i < n; ++i) for (int j = i + 1; j < n; ++j) {
                double value = returns[t][i] * returns[t][j];
                result[t][k] = t == 0 ? value : decay * result[t - 1][k] + (1 - decay) * value;
                ++k;
            }
        }
        return result;
    }

    public static double[][] ewmaRiskMeasure(double[][] returns, double decay, String output) {
        int n = validate(returns);
        if (Arrays.stream(returns[0]).anyMatch(Double::isNaN)) {
            returns = Arrays.stream(returns).filter(row -> !Double.isNaN(row[0])).toArray(double[][]::new);
            if (returns.length == 0 || Arrays.stream(returns[0]).anyMatch(Double::isNaN))
                throw new IllegalArgumentException("first row contains NaN");
        }
        if ("covariance".equals(output)) return ewmaCovariance(returns, decay);
        double factor = switch (output) {
            case "vol" -> 1;
            case "daily_to_anual_vol" -> 252;
            case "weekly_to_anual_vol" -> 52;
            case "montly_to_anual_vol" -> 12;
            default -> 0;
        };
        double[][] result = new double[returns.length][n];
        for (int j = 0; j < n; ++j) {
            double variance = 0;
            for (int t = 0; t < returns.length; ++t) {
                double value = returns[t][j] * returns[t][j];
                variance = t == 0 ? value : decay * variance + (1 - decay) * value;
                result[t][j] = factor == 0 ? variance : Math.sqrt(variance) * Math.sqrt(factor);
            }
        }
        return result;
    }

    public static double[][][] dailyEwmaCovariances(double[][] returns, double decay) {
        int n = validate(returns);
        double[][][] result = new double[returns.length][n][n];
        double[] sums = new double[n], delta = new double[n];
        int[] counts = new int[n];
        for (int t = 0; t < returns.length; ++t) {
            for (int j = 0; j < n; ++j) {
                double value = returns[t][j];
                if (!Double.isNaN(value)) {
                    sums[j] += value;
                    ++counts[j];
                }
                // Later days use the expanding mean including today's observation.
                delta[j] = t > 0 && counts[j] > 0 ? value - sums[j] / counts[j] : value;
            }
            for (int i = 0; i < n; ++i) for (int j = 0; j < n; ++j) {
                double outer = delta[i] * delta[j];
                result[t][i][j] = t == 0 ? outer : decay * result[t - 1][i][j] + (1 - decay) * outer;
            }
        }
        return result;
    }
}
