package com.tradeswift.math;

import java.util.function.DoubleBinaryOperator;

public final class LogSpotSimulation {
    public record Result(double[] terminal, double[] timeGrid, double[][] paths) {}

    private LogSpotSimulation() {}

    public static Result evolve(double spot, double domesticRate, double foreignRate,
            double time, double[][] normalDraws, boolean keepFull, DoubleBinaryOperator localVolatility) {
        int steps = normalDraws.length;
        if (steps == 0) throw new IllegalArgumentException("At least one time step is required");
        int count = normalDraws[0].length;
        for (double[] draws : normalDraws) {
            if (draws.length != count) throw new IllegalArgumentException("Inconsistent draw counts");
        }
        return evolveInternal(spot, domesticRate, foreignRate, time, steps, count, keepFull,
                localVolatility, (step, path) -> normalDraws[step][path]);
    }

    public static Result evolveSeeded(double spot, double domesticRate, double foreignRate,
            double time, int steps, int count, long seed, boolean keepFull,
            DoubleBinaryOperator localVolatility) {
        if (steps <= 0) throw new IllegalArgumentException("At least one time step is required");
        if (count < 0) throw new IllegalArgumentException("Path count must be non-negative");
        NumpyRandom random = new NumpyRandom(seed);
        return evolveInternal(spot, domesticRate, foreignRate, time, steps, count, keepFull,
                localVolatility, (step, path) -> random.normal());
    }

    @FunctionalInterface
    private interface Draw {
        double get(int step, int path);
    }

    private static Result evolveInternal(double spot, double domesticRate, double foreignRate,
            double time, int steps, int count, boolean keepFull, DoubleBinaryOperator localVolatility,
            Draw draw) {
        double dt = time / steps;
        double sqrtDt = Math.sqrt(dt);
        double drift = (domesticRate - foreignRate) * dt;
        double[] logSpot = new double[count];
        java.util.Arrays.fill(logSpot, Math.log(spot));
        double[][] paths = keepFull ? new double[steps + 1][count] : null;
        if (keepFull) paths[0] = logSpot.clone();
        for (int i = 0; i < steps; i++) {
            double midpoint = i * dt + dt / 2;
            for (int j = 0; j < count; j++) {
                double sigma = Math.max(1e-3, Math.min(5, localVolatility.applyAsDouble(Math.exp(logSpot[j]), midpoint)));
                logSpot[j] += drift - .5 * sigma * sigma * dt + sigma * sqrtDt * draw.get(i, j);
            }
            if (keepFull) paths[i + 1] = logSpot.clone();
        }
        double[] grid = new double[steps + 1];
        for (int i = 0; i < steps; i++) grid[i] = i * dt;
        grid[steps] = time;
        return new Result(logSpot, grid, paths);
    }
}
