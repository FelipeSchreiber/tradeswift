package com.tradeswift.math;

import java.util.Arrays;

public final class PortfolioWeights {
    private PortfolioWeights() {}

    public static double[] projectSimplex(double[] values) {
        validate(values);
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        double sum = 0, theta = 0;
        int size = values.length;
        for (int i = 0; i < size; i++) {
            double value = sorted[size - 1 - i];
            sum += value;
            double candidate = (sum - 1) / (i + 1);
            if (value - candidate > 0) theta = candidate;
        }
        double[] weights = new double[size];
        for (int i = 0; i < size; i++) weights[i] = Math.max(values[i] - theta, 0);
        return weights;
    }

    public static double[] softmax(double[] values) {
        validate(values);
        double max = Arrays.stream(values).max().orElseThrow(), sum = 0;
        double[] weights = new double[values.length];
        for (int i = 0; i < values.length; i++) {
            weights[i] = Math.exp(values[i] - max);
            sum += weights[i];
        }
        for (int i = 0; i < values.length; i++) weights[i] /= sum;
        return weights;
    }

    private static void validate(double[] values) {
        if (values.length == 0) throw new IllegalArgumentException("weights cannot be empty");
        for (double value : values)
            if (!Double.isFinite(value)) throw new IllegalArgumentException("weights must be finite");
    }
}
