package com.tradeswift.math;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class StrategySimulation {
    private static final SecureRandom ENTROPY = new SecureRandom();
    private static final double DT = 1.0 / 252;

    private StrategySimulation() {}

    public static List<Map<String, Object>> generate(int n, double mu, double sigma) {
        return generate(n, mu, sigma, new NumpyRandom(new BigInteger(128, ENTROPY)));
    }

    static List<Map<String, Object>> generate(int n, double mu, double sigma, NumpyRandom random) {
        List<LocalDate> dates = businessDates(n);
        double[] gbm = new double[n], ou = new double[n], jump = new double[n];
        double drift = (mu - .5 * sigma * sigma) * DT;
        double diffusion = sigma * Math.sqrt(DT);
        for (int i = 0; i < n; i++) gbm[i] = drift + diffusion * random.normal();
        double mean = mu / 252;
        ou[0] = mean;
        for (int i = 1; i < n; i++)
            ou[i] = ou[i - 1] + 15 * (mean - ou[i - 1]) * DT + diffusion * random.normal();
        for (int i = 0; i < n; i++) jump[i] = drift + diffusion * random.normal();
        int[] counts = new int[n];
        double limit = Math.exp(-25 * DT);
        for (int i = 0; i < n; i++) {
            double product = 1;
            do {
                counts[i]++;
                product *= random.uniform();
            } while (product > limit);
            counts[i]--;
        }
        for (int i = 0; i < n; i++)
            jump[i] += counts[i] * -.010 + Math.sqrt(counts[i]) * .030 * random.normal();
        return List.of(
                strategy("gbm", "Tendência (GBM)", "Movimento Browniano Geométrico",
                        "Retornos i.i.d. gaussianos com tendência e volatilidade constantes.",
                        Map.of("mu", mu, "sigma", sigma), dates, gbm),
                strategy("ou", "Reversão à média (OU)", "Ornstein-Uhlenbeck",
                        "Retornos com reversão à média (processo mean-reverting).",
                        Map.of("theta", 15.0, "mu", mean, "sigma", sigma), dates, ou),
                strategy("jump", "Difusão com saltos (Merton)", "Merton Jump-Diffusion",
                        "Difusão gaussiana com saltos de Poisson — caudas pesadas e assimetria.",
                        Map.of("mu", mu, "sigma", sigma, "lambda", 25.0, "jump_mu", -.010,
                                "jump_sigma", .030), dates, jump));
    }

    private static List<LocalDate> businessDates(int n) {
        List<LocalDate> result = new ArrayList<>(n);
        LocalDate date = LocalDate.of(2025, 12, 31);
        while (result.size() < n) {
            if (date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY)
                result.add(date);
            date = date.minusDays(1);
        }
        Collections.reverse(result);
        return result;
    }

    private static Map<String, Object> strategy(String id, String name, String model, String description,
            Map<String, Double> params, List<LocalDate> dates, double[] returns) {
        List<Map<String, Object>> values = new ArrayList<>(returns.length);
        for (int i = 0; i < returns.length; i++) {
            if (!Double.isFinite(returns[i]) || returns[i] <= -1)
                throw new IllegalArgumentException("simulated simple return is invalid");
            values.add(Map.of("date", dates.get(i).toString(), "return", returns[i]));
        }
        return Map.of("id", id, "name", name, "model", model, "description", description,
                "params", params, "returns", values);
    }
}
