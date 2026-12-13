package com.tradeswift.etl;

import com.tradeswift.math.LegacyNumpyRandom;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

/** Seeded synthetic GBM price files from simulated_prices/simulated_price.py. */
public final class SimulatedPriceFiles {
    private static final LocalDate START = LocalDate.of(2010, 1, 1);
    private static final LocalDate END = LocalDate.of(2023, 12, 31);
    public record PriceRow(LocalDate date, double close, Double logReturn) {}
    public record Asset(String suffix, double mu, double sigma, int seed) {}
    private SimulatedPriceFiles() {}

    public static List<PriceRow> generate(double mu, double sigma, int seed, LocalDate start, LocalDate end) {
        List<LocalDate> dates = businessDates(start, end);
        int n = dates.size();
        double dt = 1.0 / 252.0;
        LegacyNumpyRandom rng = new LegacyNumpyRandom(seed);
        double[] randomComponent = new double[n];
        for (int i = 0; i < n; i++) randomComponent[i] = Math.sqrt(dt) * rng.normal();
        double[] prices = new double[n];
        if (n > 0) {
            prices[0] = 100.0;
            for (int i = 1; i < n; i++)
                prices[i] = prices[i - 1] * Math.exp((mu - 0.5 * sigma * sigma) * dt + sigma * randomComponent[i]);
        }
        List<PriceRow> rows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            Double logReturn = i == 0 ? null : Math.log(prices[i]) - Math.log(prices[i - 1]);
            rows.add(new PriceRow(dates.get(i), prices[i], logReturn));
        }
        return rows;
    }

    public static Path generateAndSave(Path outputDirectory, String suffix, double mu, double sigma, int seed)
            throws IOException {
        return write(outputDirectory, suffix, generate(mu, sigma, seed, START, END));
    }

    public static List<Path> generateDefaultSet(Path outputDirectory) throws IOException {
        List<Asset> assets = List.of(new Asset("usdbrl", .05, .2, 42),
                new Asset("ibov", .07, .25, 43), new Asset("di", .06, .22, 44));
        List<Path> paths = new ArrayList<>(assets.size());
        for (Asset asset : assets) paths.add(generateAndSave(outputDirectory, asset.suffix(), asset.mu(), asset.sigma(), asset.seed()));
        return paths;
    }

    private static List<LocalDate> businessDates(LocalDate start, LocalDate end) {
        List<LocalDate> dates = new ArrayList<>();
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            DayOfWeek weekDay = day.getDayOfWeek();
            if (weekDay != DayOfWeek.SATURDAY && weekDay != DayOfWeek.SUNDAY) dates.add(day);
        }
        return dates;
    }

    private static Path write(Path outputDirectory, String suffix, List<PriceRow> rows) throws IOException {
        if (suffix == null || !suffix.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Invalid asset suffix: " + suffix);
        Files.createDirectories(outputDirectory);
        Path output = outputDirectory.resolve("price_data_" + suffix + ".csv");
        try (var writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "C", "returns").setRecordSeparator("\n").build())) {
            for (var row : rows) printer.printRecord(row.date(), row.close(), row.logReturn());
        }
        return output;
    }
}
