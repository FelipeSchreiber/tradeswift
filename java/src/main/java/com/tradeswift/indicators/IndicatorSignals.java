package com.tradeswift.indicators;

import com.tradeswift.domain.StrategyPortfolio;
import com.tradeswift.domain.StrategyPortfolio.Portfolio;
import com.tradeswift.domain.StrategyPortfolio.Strategy;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

public final class IndicatorSignals {
    private IndicatorSignals() {}

    @FunctionalInterface
    private interface Processor {
        void process(Path prices, Path output) throws IOException;
    }

    private record Indicator(String id, String suffix, Processor processor) {}
    private static final List<Indicator> INDICATORS = List.of(
        new Indicator("macd", "macd", MacdFileWorkflow::process),
        new Indicator("adx", "adx", AdxFileWorkflow::process),
        new Indicator("bb", "bb", BollingerFileWorkflow::process),
        new Indicator("cci", "cci", CciFileWorkflow::process),
        new Indicator("ichimoku", "ichimoku", IchimokuFileWorkflow::process),
        new Indicator("ma_cross", "ma_slow", MovingAverageFileWorkflow::process),
        new Indicator("psar", "psar", PsarFileWorkflow::process),
        new Indicator("rsi", "rsi", RsiFileWorkflow::process),
        new Indicator("stoch", "stoch", StochasticFileWorkflow::process));

    private static void validate(String asset, Path input) {
        if (!asset.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("Invalid asset name");
        if (!Files.isRegularFile(input)) throw new IllegalArgumentException("Missing price file");
    }

    private static Object field(String column, String value) {
        if (value.isEmpty() || value.equals("NaN") || value.equals("NA")) return null;
        if (column.equals("date"))
            return value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") ? value + "T00:00:00" : value;
        try {
            double number = Double.parseDouble(value);
            return Double.isFinite(number) ? number : null;
        } catch (NumberFormatException ignored) {
            return value;
        }
    }

    public static Strategy buildStrategy(String asset, String id, Path input, Path output) throws IOException {
        validate(asset, input);
        Indicator indicator = INDICATORS.stream().filter(item -> item.id.equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown indicator"));
        Path file = output.resolve(asset + "_" + indicator.suffix + "_signals.csv");
        if (Files.exists(file)) throw new IllegalArgumentException("Signal file already exists");
        Files.createDirectories(output);
        indicator.processor.process(input, file);
        List<Map<String, Object>> signals = new ArrayList<>();
        var format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build();
        try (var parser = CSVParser.parse(file, StandardCharsets.UTF_8, format)) {
            var columns = parser.getHeaderNames();
            for (var record : parser) {
                if (!record.isConsistent()) throw new IOException("Invalid signal row");
                Map<String, Object> row = new LinkedHashMap<>();
                for (String column : columns) row.put(column, field(column, record.get(column)));
                signals.add(row);
            }
        }
        String name = asset + "_" + id;
        var returns = StrategyPortfolio.computeReturnsFromSignal(new ArrayList<>(signals), "C", "signal");
        var portfolio = new Portfolio(name, returns, Map.of("asset", asset, "indicator", id));
        return new Strategy(name, asset, id, portfolio, Map.of(), signals);
    }

    public static List<Strategy> buildAll(String asset, Path input, Path directory) throws IOException {
        validate(asset, input);
        Files.createDirectories(directory.toAbsolutePath().getParent());
        Files.createDirectory(directory);
        List<Strategy> strategies = new ArrayList<>();
        for (var indicator : INDICATORS) {
            Strategy strategy = buildStrategy(asset, indicator.id, input, directory);
            strategy.save(directory.resolve("objetos_portfolio").resolve(strategy.name() + "_strategy.json"));
            strategies.add(strategy);
        }
        return strategies;
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 3) throw new IllegalArgumentException("Usage: IndicatorSignals <asset> <prices.csv> <new-output-dir>");
        var batch = buildAll(args[0], Path.of(args[1]), Path.of(args[2]));
        System.out.println("Wrote " + batch.size() + " signal and portfolio pairs to " + args[2]);
    }
}
