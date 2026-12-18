package com.tradeswift.math;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ObservedVolatility {
    private static final String[] PIVOT_NAMES = {"c5", "c10", "c25", "atm", "p25", "p10", "p5"};
    private static final double[] PIVOT_DELTAS = {.05, .10, .25, .50, .75, .90, .95};

    private ObservedVolatility() {}

    public static Map<String, Object> generate(MarketSurface.Parameters p) {
        if (!Double.isFinite(p.spot()) || !Double.isFinite(p.domesticRate())
                || !Double.isFinite(p.foreignRate()) || !Double.isFinite(p.noiseBps())
                || p.noiseBps() < 0) throw new IllegalArgumentException("invalid market parameters");
        NumpyRandom random = new NumpyRandom(p.seed().add(BigInteger.ONE));
        List<Double> ks = new ArrayList<>(), times = new ArrayList<>();
        List<String> tenors = new ArrayList<>();
        List<List<Double>> z = new ArrayList<>();
        List<Map<String, Object>> points = new ArrayList<>(), smile = new ArrayList<>();
        for (int i = 0; i < 9; i++) ks.add(round(grid(i, 8, -.22, .22), 10000));
        for (var tenor : MarketSurface.tenors()) {
            double t = tenor.time();
            double forward = BlackScholes.forward(p.spot(), p.domesticRate(), p.foreignRate(), t);
            List<Double> vols = new ArrayList<>();
            for (int i = 0; i < 9; i++) {
                double k = grid(i, 8, -.22, .22);
                double strike = forward * Math.exp(k);
                String option = k < 0 ? "put" : "call";
                double trueVol = VolatilityModels.marketVolatility(k, t);
                double price = BlackScholes.price(p.spot(), strike, t, p.domesticRate(), p.foreignRate(),
                        trueVol, option) * (1 + random.normal() * (p.noiseBps() / 10000));
                double vol = BlackScholes.impliedVol(price, p.spot(), strike, t, p.domesticRate(),
                        p.foreignRate(), option);
                if (!Double.isFinite(vol)) vol = trueVol;
                if (!Double.isFinite(price) || !Double.isFinite(vol)) throw new ArithmeticException("non-finite output");
                vols.add(vol);
                points.add(Map.of("tenor", tenor.name(), "T", t, "k", round(k, 10000),
                        "K", round(strike, 10000), "option", option,
                        "price", round(price, 100000), "iv", round(vol, 1000000)));
            }
            tenors.add(tenor.name());
            times.add(t);
            z.add(vols);
            smile.add(smile(p, tenor, forward, vols));
        }
        return Map.of("ks", ks, "Ts", times, "z", z, "tenors", tenors, "points", points, "smile", smile);
    }

    private record DeltaVol(double delta, double vol) {}

    private static Map<String, Object> smile(MarketSurface.Parameters p, MarketSurface.Tenor tenor,
            double forward, List<Double> vols) {
        List<DeltaVol> dense = new ArrayList<>();
        for (int i = 0; i <= 200; i++) {
            double k = grid(i, 200, -.22, .22);
            double index = (k + .22) / (.44 / 8);
            int lower = Math.max(0, Math.min(7, (int) Math.floor(index)));
            double weight = Math.max(0, Math.min(1, index - lower));
            double vol = vols.get(lower) + weight * (vols.get(lower + 1) - vols.get(lower));
            double delta = BlackScholes.delta(p.spot(), forward * Math.exp(k), tenor.time(),
                    p.domesticRate(), p.foreignRate(), vol, "call");
            if (!Double.isFinite(delta)) throw new ArithmeticException("non-finite delta");
            dense.add(new DeltaVol(delta, vol));
        }
        dense.sort(Comparator.comparingDouble(DeltaVol::delta));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tenor", tenor.name());
        result.put("T", tenor.time());
        result.put("du", (int) Math.rint(tenor.time() * 252));
        for (int i = 0; i < PIVOT_DELTAS.length; i++) {
            double target = PIVOT_DELTAS[i];
            Double iv = null;
            if (target >= dense.get(0).delta() && target <= dense.get(200).delta()) {
                int j = 1;
                while (j < 201 && dense.get(j).delta() < target) j++;
                var left = dense.get(j - 1);
                var right = dense.get(j);
                double weight = (target - left.delta()) / (right.delta() - left.delta());
                iv = round(left.vol() + weight * (right.vol() - left.vol()), 1000000);
            }
            result.put(PIVOT_NAMES[i], iv);
        }
        return result;
    }

    private static double grid(int i, int last, double min, double max) {
        return i == last ? max : min + i * ((max - min) / last);
    }

    private static double round(double value, double factor) {
        double result = Math.rint(value * factor) / factor;
        if (!Double.isFinite(result)) throw new ArithmeticException("non-finite output");
        return result;
    }
}
