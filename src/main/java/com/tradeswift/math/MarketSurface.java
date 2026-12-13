package com.tradeswift.math;

import java.util.ArrayList;
import java.util.List;
import java.math.BigInteger;

public final class MarketSurface {
    public record Parameters(double spot, double domesticRate, double foreignRate,
            BigInteger seed, double noiseBps) {
        public Parameters(double spot, double domesticRate, double foreignRate, long seed, double noiseBps) {
            this(spot, domesticRate, foreignRate, BigInteger.valueOf(seed), noiseBps);
        }
    }
    public record Point(String tenor, double time, double forward, double logMoneyness,
            double strike, double impliedVolatility) {}
    public record Tenor(String name, double time) {}

    private static final List<Tenor> TENORS = List.of(
            new Tenor("1W", 1.0 / 52), new Tenor("2W", 2.0 / 52),
            new Tenor("1M", 1.0 / 12), new Tenor("2M", 2.0 / 12),
            new Tenor("3M", 3.0 / 12), new Tenor("6M", 6.0 / 12),
            new Tenor("9M", 9.0 / 12), new Tenor("1Y", 1),
            new Tenor("15M", 15.0 / 12), new Tenor("18M", 18.0 / 12),
            new Tenor("2Y", 2), new Tenor("3Y", 3), new Tenor("4Y", 4),
            new Tenor("5Y", 5), new Tenor("7Y", 7), new Tenor("10Y", 10),
            new Tenor("15Y", 15), new Tenor("20Y", 20));

    private MarketSurface() {}

    public static List<Tenor> tenors() {
        return TENORS;
    }

    public static List<Point> generate(Parameters parameters) {
        if (!Double.isFinite(parameters.spot()) || !Double.isFinite(parameters.domesticRate())
                || !Double.isFinite(parameters.foreignRate()) || !Double.isFinite(parameters.noiseBps()))
            throw new IllegalArgumentException("market inputs must be finite");
        if (parameters.noiseBps() < 0) throw new IllegalArgumentException("noise scale must be non-negative");
        NumpyRandom random = new NumpyRandom(parameters.seed());
        List<Point> points = new ArrayList<>(TENORS.size() * 9);
        for (Tenor tenor : TENORS) {
            double forward = BlackScholes.forward(parameters.spot(), parameters.domesticRate(),
                    parameters.foreignRate(), tenor.time());
            if (!Double.isFinite(forward)) throw new ArithmeticException("market forward is non-finite");
            for (int i = 0; i < 9; i++) {
                double k = i == 8 ? .22 : -.22 + i * (.44 / 8);
                double iv = Math.max(.02, VolatilityModels.marketVolatility(k, tenor.time())
                        + random.normal() * (parameters.noiseBps() / 10000));
                double strike = forward * Math.exp(k);
                if (!Double.isFinite(iv) || !Double.isFinite(strike))
                    throw new ArithmeticException("market surface is non-finite");
                points.add(new Point(tenor.name(), tenor.time(), forward, k, strike, iv));
            }
        }
        return points;
    }

    /** The mounted Python options router uses the original eight-tenor surface. */
    public static List<Point> generateOptionsSurface(Parameters parameters) {
        return List.copyOf(generate(parameters).subList(0, 8 * 9));
    }
}
