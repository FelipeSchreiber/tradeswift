package com.tradeswift.math;

/** Core calculation from {@code strategies/indicators/signals_others/volatility.py}. */
public final class EwmaVolatility {
    private EwmaVolatility() {}

    /**
     * Returns the pandas-compatible exponentially weighted standard deviation
     * of log returns for a close series. Uses {@code ewm(span=span).var()}:
     * adjusted weights, unbiased variance, and missing observations that age
     * prior weights without changing the estimate.
     */
    public static double[] calculate(double[] closes, int span) {
        if (closes == null) throw new IllegalArgumentException("closes must not be null");
        if (span < 1) throw new IllegalArgumentException("span must be positive");
        double alpha = 2.0 / (span + 1.0);
        double decay = 1.0 - alpha;
        double weight = 0.0, squaredWeight = 0.0, weightedSum = 0.0, weightedSquares = 0.0;
        double[] volatility = new double[closes.length];
        java.util.Arrays.fill(volatility, Double.NaN);
        for (int i = 0; i < closes.length; i++) {
            double logReturn = i == 0 || Double.isNaN(closes[i]) || Double.isNaN(closes[i - 1])
                    ? Double.NaN : Math.log(closes[i] / closes[i - 1]);
            weight *= decay;
            squaredWeight *= decay * decay;
            weightedSum *= decay;
            weightedSquares *= decay;
            if (!Double.isNaN(logReturn)) {
                weight += 1.0;
                squaredWeight += 1.0;
                weightedSum += logReturn;
                weightedSquares += logReturn * logReturn;
            }
            if (weight > 0.0) {
                double denominator = weight - squaredWeight / weight;
                if (denominator > 0.0) {
                    double variance = (weightedSquares - weightedSum * weightedSum / weight)
                            / denominator;
                    volatility[i] = Math.sqrt(Math.max(variance, 0.0));
                }
            }
        }
        return volatility;
    }
}
