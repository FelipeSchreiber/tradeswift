package com.tradeswift.math;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

public final class LocalVolSurface {
    public record Slice(double time, DoubleUnaryOperator variance) {}
    public record Decomposition(double k, double time, double w, double impliedVol,
            double dwdk, double d2wdk2, double dwdT, double termSkew, double termQuartic,
            double termCurvature, double denominator, double localVariance, double localVol) {}

    private final List<Slice> slices;
    private final double spot;
    private final double domesticRate;
    private final double foreignRate;

    public LocalVolSurface(List<Slice> slices, double spot, double domesticRate, double foreignRate) {
        var sorted = new ArrayList<>(slices);
        sorted.sort(Comparator.comparingDouble(Slice::time));
        this.slices = List.copyOf(sorted);
        this.spot = spot;
        this.domesticRate = domesticRate;
        this.foreignRate = foreignRate;
    }

    public double totalVariance(double k, double time) {
        Slice first = slices.getFirst(), last = slices.getLast();
        if (time <= first.time()) return first.variance().applyAsDouble(k) * (time / first.time());
        if (time >= last.time()) return last.variance().applyAsDouble(k) * (time / last.time());
        if (Double.isNaN(time)) throw new IllegalArgumentException("Time is not comparable");
        int index = 1;
        while (index < slices.size() && slices.get(index).time() < time) index++;
        if (index == slices.size()) throw new IllegalArgumentException("Time is not comparable");
        Slice low = slices.get(index - 1), high = slices.get(index);
        double weight = (time - low.time()) / (high.time() - low.time());
        return (1 - weight) * low.variance().applyAsDouble(k)
                + weight * high.variance().applyAsDouble(k);
    }

    public double impliedVol(double k, double time) {
        return Math.sqrt(Math.max(totalVariance(k, time), 1e-10) / time);
    }

    public Decomposition decompose(double k, double time) {
        double dk = 1e-3;
        double dt = Math.max(1e-4, time * 1e-3);
        double w = Math.max(totalVariance(k, time), 1e-8);
        double plus = totalVariance(k + dk, time), minus = totalVariance(k - dk, time);
        double dwdk = (plus - minus) / (2 * dk);
        double d2wdk2 = (plus - 2 * w + minus) / (dk * dk);
        double tp = time + dt, tm = Math.max(time - dt, 1e-6);
        double dwdT = (totalVariance(k, tp) - totalVariance(k, tm)) / (tp - tm);
        double skew = -(k / w) * dwdk;
        double quartic = .25 * (-.25 - 1 / w + k * k / (w * w)) * dwdk * dwdk;
        double curvature = .5 * d2wdk2;
        double denominator = Math.max(1 + skew + quartic + curvature, 1e-6);
        double localVariance = Math.max(Math.max(dwdT, 1e-8) / denominator, 1e-8);
        return new Decomposition(k, time, w, Math.sqrt(Math.max(w, 1e-10) / time), dwdk,
                d2wdk2, dwdT, skew, quartic, curvature, denominator,
                localVariance, Math.sqrt(localVariance));
    }

    public double localVol(double k, double time) {
        return decompose(k, time).localVol();
    }

    public double localVolFromSpot(double value, double time) {
        double effectiveTime = Math.max(time, 1e-6);
        double f = BlackScholes.forward(spot, domesticRate, foreignRate, effectiveTime);
        return localVol(Math.log(value / f), effectiveTime);
    }

    /** Seeded Euler simulation matching quant.models.options.local_vol.mc_price. */
    public double[] monteCarloPrice(double strike, double time, String option,
                                    int paths, int steps, long seed) {
        if (paths < 2 || steps < 1 || !(time > 0))
            throw new IllegalArgumentException("time must be positive, paths at least two, and steps positive");
        NumpyRandom random = new NumpyRandom(seed);
        double dt = time / steps, sqrtDt = Math.sqrt(dt), drift = (domesticRate - foreignRate) * dt;
        double[] logSpot = new double[paths];
        java.util.Arrays.fill(logSpot, Math.log(spot));
        double[] normals = new double[paths];
        for (int step = 0; step < steps; step++) {
            double t = step * dt;
            for (int i = 0; i < paths; i++) normals[i] = random.normal();
            for (int i = 0; i < paths; i++) {
                double value = Math.exp(logSpot[i]);
                double sigma = Math.max(1e-3, Math.min(5.0, localVolFromSpot(value, t + dt / 2)));
                logSpot[i] += drift - .5 * sigma * sigma * dt + sigma * sqrtDt * normals[i];
            }
        }
        double mean = 0, m2 = 0, discount = Math.exp(-domesticRate * time);
        for (int i = 0; i < paths; i++) {
            double terminal = Math.exp(logSpot[i]);
            double payoff = "call".equals(option) ? Math.max(terminal - strike, 0) : Math.max(strike - terminal, 0);
            double value = payoff * discount;
            double delta = value - mean;
            mean += delta / (i + 1);
            m2 += delta * (value - mean);
        }
        return new double[]{mean, Math.sqrt(m2 / (paths - 1) / paths)};
    }
}
