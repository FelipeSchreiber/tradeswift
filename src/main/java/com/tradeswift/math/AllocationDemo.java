package com.tradeswift.math;

import com.tradeswift.domain.StrategyPortfolio.Portfolio;
import com.tradeswift.domain.StrategyPortfolio.Strategy;
import java.util.ArrayList;
import java.util.Formatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Portfolio objects and allocation report built from the dashboard simulator. */
public final class AllocationDemo {
    private AllocationDemo() {}

    public static List<Strategy> simulateStrategies(long seed, int periods) {
        if (periods < 2 || seed < 0) throw new IllegalArgumentException("Invalid seed or periods");
        var strategies = new ArrayList<Strategy>();
        for (var spec : StrategySimulation.generate(periods, .12, .18, new NumpyRandom(seed))) {
            String name = (String) spec.get("name"), model = (String) spec.get("model");
            var data = new ArrayList<Map<String, Object>>();
            for (Object item : (List<?>) spec.get("returns")) {
                var point = (Map<?, ?>) item;
                data.add(Map.of("date", point.get("date") + "T00:00:00", "returns", point.get("return")));
            }
            var metadata = new LinkedHashMap<String, Object>();
            ((Map<?, ?>) spec.get("params")).forEach((k, v) -> metadata.put((String) k, v));
            var params = new LinkedHashMap<>(metadata);
            metadata.put("model", model);
            params.put("id", spec.get("id"));
            params.put("seed", seed);
            var portfolio = new Portfolio(name, data, metadata);
            strategies.add(new Strategy(name, "SIMULATED", model, portfolio, params, List.of()));
        }
        return strategies;
    }

    public static String report(long seed, int periods) {
        var strategies = simulateStrategies(seed, periods);
        var matrix = StrategyAllocation.returnsMatrix(strategies);
        var allocations = new LinkedHashMap<String, Map<String, Double>>();
        allocations.put("equal_weight (1/N)", StrategyAllocation.equalWeight(strategies));
        allocations.put("markowitz", StrategyAllocation.markowitz(strategies));
        allocations.put("risk_parity", StrategyAllocation.riskParity(strategies));
        try (var out = new Formatter(Locale.ROOT)) {
            out.format("Pesos por estrategia (colunas = alocadores):%n%n");
            out.format("%47s%11s%13s%n", allocations.keySet().toArray());
            for (String name : matrix.names()) {
                out.format("%-27s", name);
                out.format("%20.4f%11.4f%13.4f%n", allocations.values().stream().map(a -> a.get(name)).toArray());
            }
            out.format("%nSoma dos pesos (deve ser 1):%n");
            allocations.forEach((label, weights) -> out.format("%-21s%.4f%n",
                    label, weights.values().stream().mapToDouble(Double::doubleValue).sum()));
            out.format("%nMinimo peso (deve ser >= 0, sem short):%n");
            allocations.forEach((label, weights) -> out.format("%-21s%.4f%n",
                    label, weights.values().stream().mapToDouble(Double::doubleValue).min().orElseThrow()));
            out.format("%nMetricas anualizadas da carteira combinada:%n%n");
            out.format("%29s%11s%8s%n", "ret_anual", "vol_anual", "sharpe");
            allocations.forEach((label, weights) -> {
                var metrics = StrategyAllocation.portfolioMetrics(matrix, weights);
                out.format("%-18s%11.4f%11.4f%8.4f%n", label, metrics.get("ret_anual"),
                        metrics.get("vol_anual"), metrics.get("sharpe"));
            });
            return out.toString();
        }
    }

    public static void main(String[] args) {
        if (args.length > 2) throw new IllegalArgumentException("Usage: AllocationDemo [seed [periods]]");
        System.out.print(report(args.length > 0 ? Long.parseLong(args[0]) : 7,
                args.length > 1 ? Integer.parseInt(args[1]) : 756));
    }
}
