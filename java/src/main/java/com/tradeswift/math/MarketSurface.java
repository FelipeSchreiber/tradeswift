package com.tradeswift.math;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.DoubleSummaryStatistics;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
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

    public static List<Tenor> optionsTenors() {
        return TENORS.subList(0, 8);
    }

    public static List<Point> generate(Parameters parameters) {
        return generate(parameters, 9);
    }

    public static List<Point> generate(Parameters parameters, int strikeCount) {
        return generate(parameters, strikeCount, TENORS);
    }

    public static List<Point> generate(Parameters parameters, int strikeCount, List<Tenor> tenors) {
        if (strikeCount < 0) throw new IllegalArgumentException("number of strikes must be non-negative");
        if (!Double.isFinite(parameters.spot()) || !Double.isFinite(parameters.domesticRate())
                || !Double.isFinite(parameters.foreignRate()) || !Double.isFinite(parameters.noiseBps()))
            throw new IllegalArgumentException("market inputs must be finite");
        if (parameters.noiseBps() < 0) throw new IllegalArgumentException("noise scale must be non-negative");
        NumpyRandom random = new NumpyRandom(parameters.seed());
        List<Point> points = new ArrayList<>(Math.multiplyExact(tenors.size(), strikeCount));
        double step = strikeCount > 1 ? .44 / (strikeCount - 1) : 0;
        for (Tenor tenor : tenors) {
            double forward = BlackScholes.forward(parameters.spot(), parameters.domesticRate(),
                    parameters.foreignRate(), tenor.time());
            if (!Double.isFinite(forward)) throw new ArithmeticException("market forward is non-finite");
            for (int i = 0; i < strikeCount; i++) {
                double k = i > 0 && i == strikeCount - 1 ? .22 : -.22 + i * step;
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
        return generateOptionsSurface(parameters, 9);
    }

    public static List<Point> generateOptionsSurface(Parameters parameters, int strikeCount) {
        return List.copyOf(generate(parameters, strikeCount, optionsTenors()));
    }

    public record Pivot(List<String> tenors, List<Double> logMoneyness, List<List<Double>> volatility) {}

    public static Pivot surfacePivot(List<Point> points) {
        return surfacePivot(points, TENORS);
    }

    public static Pivot surfacePivot(List<Point> points, List<Tenor> order) {
        Map<String,Double> maturity = new HashMap<>();
        for (Tenor tenor : order) maturity.put(tenor.name(), tenor.time());
        var columns = new TreeSet<Double>();
        var groups = new LinkedHashMap<String,Map<Double,DoubleSummaryStatistics>>();
        for (Point point : points) {
            var row = groups.computeIfAbsent(point.tenor(), key -> new HashMap<>());
            if (Double.isNaN(point.logMoneyness()) || Double.isNaN(point.impliedVolatility())) continue;
            // pandas groups positive and negative zero in the same column.
            double k = point.logMoneyness() == 0 ? 0 : point.logMoneyness();
            columns.add(k);
            row.computeIfAbsent(k, key -> new DoubleSummaryStatistics()).accept(point.impliedVolatility());
        }
        // Unknown maturities sort first in their order of appearance.
        var tenors = new ArrayList<>(groups.keySet());
        tenors.sort(Comparator.comparingDouble(t -> maturity.getOrDefault(t, 0.0)));
        List<List<Double>> values = new ArrayList<>();
        for (String tenor : tenors) {
            var cells = groups.get(tenor);
            values.add(columns.stream().map(k -> cells.containsKey(k)
                    ? cells.get(k).getAverage() : Double.NaN).toList());
        }
        return new Pivot(List.copyOf(tenors), List.copyOf(columns), List.copyOf(values));
    }
}
