package com.tradeswift.etl;

import com.tradeswift.math.NumpyRandom;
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

/** Seeded geometric-Brownian OHLCV generator from generate_mock_ohlc.py. */
public final class MockOhlcvGenerator {
    public record Bar(LocalDate date, double open, double high, double low, double close, long volume) {}
    private MockOhlcvGenerator() {}

    public static List<Bar> generate(int nDays, double startPrice, long seed, double annualVol,
                                     double drift, LocalDate endDate) {
        if (nDays < 0) throw new IllegalArgumentException("n_days must not be negative");
        NumpyRandom rng = new NumpyRandom(seed);
        List<LocalDate> dates = businessDates(endDate, nDays);
        double dt = 1.0 / 252.0;
        double[] close = new double[nDays];
        double cumulative = 0;
        for (int i = 0; i < nDays; i++) {
            double shock = rng.normal();
            double logReturn = (drift - 0.5 * annualVol * annualVol) * dt + annualVol * Math.sqrt(dt) * shock;
            cumulative += logReturn;
            close[i] = startPrice * Math.exp(cumulative);
        }
        double[] open = new double[nDays];
        for (int i = 0; i < nDays; i++) {
            double gap = rng.normal() * 0.002;
            open[i] = (i == 0 ? startPrice : close[i - 1]) * (1.0 + gap);
        }
        double[] highExtra = new double[nDays];
        for (int i = 0; i < nDays; i++) highExtra[i] = Math.exp(-6.0 + 0.5 * rng.normal());
        double[] lowExtra = new double[nDays];
        for (int i = 0; i < nDays; i++) lowExtra[i] = Math.exp(-6.0 + 0.5 * rng.normal());
        long[] volume = new long[nDays];
        for (int i = 0; i < nDays; i++) volume[i] = (long) Math.exp(Math.log(1_000_000.0) + 0.4 * rng.normal());

        List<Bar> bars = new ArrayList<>(nDays);
        for (int i = 0; i < nDays; i++) {
            double high = Math.max(open[i], close[i]) * (1.0 + highExtra[i]);
            double low = Math.min(open[i], close[i]) * (1.0 - lowExtra[i]);
            bars.add(new Bar(dates.get(i), round4(open[i]), round4(high), round4(low), round4(close[i]), volume[i]));
        }
        return bars;
    }

    public static Path saveMock(String asset, Path outputRoot, int nDays, double startPrice, long seed,
                                double annualVol, double drift, LocalDate endDate) throws IOException {
        if (asset == null || !asset.matches("[A-Za-z0-9_-]+"))
            throw new IllegalArgumentException("Invalid asset name: " + asset);
        Path directory = outputRoot.resolve("data_extracted/data_base/equity_b3");
        Files.createDirectories(directory);
        Path target = directory.resolve("prices_" + asset + ".csv");
        try (var writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "O", "H", "L", "C", "V").setRecordSeparator("\n").build())) {
            for (Bar bar : generate(nDays, startPrice, seed, annualVol, drift, endDate))
                printer.printRecord(bar.date(), bar.open(), bar.high(), bar.low(), bar.close(), bar.volume());
        }
        return target;
    }

    private static List<LocalDate> businessDates(LocalDate end, int count) {
        List<LocalDate> reversed = new ArrayList<>(count);
        for (LocalDate day = end; reversed.size() < count; day = day.minusDays(1))
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY)
                reversed.add(day);
        List<LocalDate> dates = new ArrayList<>(count);
        for (int i = reversed.size() - 1; i >= 0; i--) dates.add(reversed.get(i));
        return dates;
    }

    private static double round4(double value) { return Math.rint(value * 10_000.0) / 10_000.0; }
}
