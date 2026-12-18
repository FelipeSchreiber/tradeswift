package com.tradeswift.math;

import java.math.BigInteger;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PortfolioAssets {
    public record Simulation(List<String> dates, double[][] returns, List<Map<String, Object>> assets) {}
    private static final double DT = 1.0 / 252;

    private PortfolioAssets() {}

    public static Simulation generate(BigInteger seed, int nAssets, int n) {
        if (nAssets < 0 || n < 0) throw new IllegalArgumentException("negative simulation dimensions");
        if (n > 100_000 || nAssets > 100_000 || (long) n * nAssets > 5_000_000)
            throw new IllegalArgumentException("portfolio simulation exceeds resource limits");
        NumpyRandom random = new NumpyRandom(seed);
        double[] market = new double[n], betas = new double[nAssets];
        double[] means = new double[nAssets], sigmas = new double[nAssets];
        for (int i = 0; i < n; i++) market[i] = (.08 - .5 * .16 * .16) * DT + .16 * Math.sqrt(DT) * random.normal();
        for (int i = 0; i < nAssets; i++) betas[i] = .2 + 1.2 * random.uniform();
        for (int i = 0; i < nAssets; i++) means[i] = -.05 + .33 * random.uniform();
        for (int i = 0; i < nAssets; i++) sigmas[i] = .10 + .35 * random.uniform();
        double[][] returns = new double[n][nAssets];
        for (int j = 0; j < nAssets; j++) {
            double drift = (means[j] - .5 * sigmas[j] * sigmas[j]) * DT;
            double diffusion = sigmas[j] * Math.sqrt(DT);
            for (int i = 0; i < n; i++) returns[i][j] = betas[j] * market[i] + drift + diffusion * random.normal();
        }
        List<String> dates = new ArrayList<>(n);
        LocalDate date = LocalDate.of(2021, 1, 1);
        while (dates.size() < n) {
            if (date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY)
                dates.add(date.toString());
            date = date.plusDays(1);
        }
        List<Map<String, Object>> assets = new ArrayList<>(nAssets);
        for (int j = 0; j < nAssets; j++) {
            if (n == 0) throw new IllegalArgumentException("empty return series");
            double capital = 1, sum = 0, m2 = 0;
            for (int i = 0; i < n; i++) { capital *= 1 + returns[i][j]; sum += returns[i][j]; }
            double mean = sum / n;
            for (int i = 0; i < n; i++) m2 += (returns[i][j] - mean) * (returns[i][j] - mean);
            double annualized = StrategyEvaluation.annualizedReturn(capital, n);
            double vol = StrategyEvaluation.sampleDeviation(m2, n) * Math.sqrt(252);
            double sharpe = vol > 0 ? annualized / vol : 0;
            if (!Double.isFinite(annualized) || !Double.isFinite(vol) || !Double.isFinite(sharpe))
                throw new ArithmeticException("portfolio asset metrics are non-finite");
            assets.add(Map.of("id", j, "name", String.format(Locale.ROOT, "A%02d", j + 1),
                    "ann_return", annualized, "ann_vol", vol, "sharpe", sharpe, "beta", betas[j]));
        }
        return new Simulation(dates, returns, assets);
    }
}
