package com.tradeswift.funds;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** CSV adapter for the NAV returns and inverse-volatility hedge-fund index core. */
public final class HedgeFundIndexFiles {
    private static final CSVFormat INPUT = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();

    private HedgeFundIndexFiles() {}

    public static List<HedgeFundIndex.EquityPoint> run(Path navCsv, Path outputCsv) throws IOException {
        List<HedgeFundIndex.NavInput> observations = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(navCsv, StandardCharsets.UTF_8, INPUT)) {
            var headers = parser.getHeaderNames();
            int fund = headers.indexOf("CNPJ_FUNDO");
            int date = headers.indexOf("DT_COMPTC");
            int quota = headers.indexOf("VL_QUOTA");
            if (fund < 0 || date < 0 || quota < 0)
                throw new IllegalArgumentException("NAV CSV must contain CNPJ_FUNDO, DT_COMPTC, and VL_QUOTA columns");
            for (var row : parser) {
                String rawQuota = row.get(quota).strip();
                Double value = rawQuota.isEmpty() || rawQuota.equalsIgnoreCase("nan")
                        || rawQuota.equalsIgnoreCase("na") ? null : parseNumber(rawQuota);
                observations.add(new HedgeFundIndex.NavInput(row.get(fund), row.get(date), value));
            }
        }
        var fundReturns = HedgeFundIndex.calculateEwmaVolatility(observations, 0.94);
        var equity = HedgeFundIndex.generateEquityCurve(
                HedgeFundIndex.createRiskParityIndex(fundReturns), 100.0);
        if (outputCsv.getParent() != null) Files.createDirectories(outputCsv.getParent());
        try (var writer = Files.newBufferedWriter(outputCsv, StandardCharsets.UTF_8);
             var printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                     .setHeader("date", "Returns", "EquityCurve").setRecordSeparator("\n").build())) {
            for (var point : equity) printer.printRecord(point.date(), point.returns(), point.equityCurve());
        }
        return equity;
    }

    private static double parseNumber(String raw) {
        try { return Double.parseDouble(raw); }
        catch (NumberFormatException error) {
            throw new IllegalArgumentException("Invalid VL_QUOTA value: " + raw, error);
        }
    }
}
