package com.tradeswift.funds;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** All-benchmark quantitative fund AUM statistics from index_of_hedge_funds.py. */
public final class QuantAumReport {
    private QuantAumReport() {}

    private static final class Stats {
        final TreeSet<LocalDate> days = new TreeSet<>();
        long count;
        double mean, m2, low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;

        void add(double value) {
            double delta = value - mean;
            mean += delta / ++count;
            m2 += delta * (value - mean);
            low = Math.min(low, value);
            high = Math.max(high, value);
        }

        double average() {
            return count == 0 ? Double.NaN : mean;
        }
    }

    private static String amount(double value) {
        return Double.isFinite(value) ? String.format(Locale.US, "R$ %,.0f", Math.rint(value)) : "R$ nan";
    }

    private static CSVPrinter create(Path file, String... header) throws IOException {
        return new CSVPrinter(Files.newBufferedWriter(file),
                CSVFormat.DEFAULT.builder().setHeader(header).setRecordSeparator("\n").build());
    }

    public static void generate(Path input, Path output, Path registry) throws IOException {
        Map<String,String> eligible = registry == null ? Map.of()
                : QuantHedgeFundIndexFiles.readEligibleFunds(registry, false);
        var totals = new TreeMap<LocalDate,Double>();
        var stats = new TreeMap<String,Stats>();
        Files.createDirectories(output);
        Path cache = output.resolve("all_quant_funds_aum.csv");
        if (registry != null && Files.exists(cache) && (Files.isSameFile(input, cache) || Files.isSameFile(registry, cache)))
            throw new IllegalArgumentException("input and filtered output must differ");
        var format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setAllowMissingColumnNames(true).build();
        try (var parser = CSVParser.parse(input, StandardCharsets.UTF_8, format);
             var filtered = registry == null ? null : create(cache, "CNPJ_FUNDO", "DT_COMPTC", "VL_PATRIM_LIQ")) {
            for (var row : parser) {
                String fund = row.get("CNPJ_FUNDO").strip();
                if (fund.isEmpty() || (registry != null && !eligible.containsKey(fund))) continue;
                String date = row.get("DT_COMPTC");
                LocalDate day = LocalDate.parse(date.substring(0, Math.min(date.length(), 10)));
                String end = eligible.get(fund);
                if (end != null && day.toString().compareTo(end) > 0) continue;
                Stats state = stats.computeIfAbsent(fund, ignored -> new Stats());
                state.days.add(day);
                String text = row.get("VL_PATRIM_LIQ");
                double value = 0;
                if (!text.isEmpty() && !text.equals("NaN") && !text.equals("NA")) {
                    value = Double.parseDouble(text);
                    if (!Double.isFinite(value)) throw new IllegalArgumentException("invalid AUM");
                    state.add(value);
                }
                totals.merge(day, value, Double::sum);
                if (filtered != null) filtered.printRecord(fund, day, text);
            }
        }
        if (stats.isEmpty()) throw new IllegalArgumentException("no eligible AUM observations");
        try (var series = create(output.resolve("quant_hedge_funds_aum.csv"), "DT_COMPTC", "Total_AUM")) {
            for (var row : totals.entrySet()) series.printRecord(row.getKey(), row.getValue());
        }
        long span = ChronoUnit.DAYS.between(totals.firstKey(), totals.lastKey());
        var order = Comparator.comparingDouble((Stats s) -> s.count == 0 ? Double.NEGATIVE_INFINITY : s.mean).reversed();
        try (var summary = create(output.resolve("quant_hedge_funds_aum_by_fund.csv"),
                "CNPJ_FUNDO", "Avg_AUM", "Max_AUM", "Min_AUM", "Std_AUM", "Days_Count", "Start_Date", "End_Date",
                "Unique_Days", "Coverage_Pct", "Avg_AUM_Formatted", "Max_AUM_Formatted", "Min_AUM_Formatted")) {
            for (var row : stats.entrySet().stream().sorted(Map.Entry.comparingByValue(order)).toList()) {
                Stats s = row.getValue();
                String coverage = span == 0 ? (s.count > 0 ? "inf" : "")
                        : Double.toString(Math.rint((double)s.count / span * 10000) / 100);
                summary.printRecord(row.getKey(), s.count > 0 ? s.mean : null, s.count > 0 ? s.high : null,
                        s.count > 0 ? s.low : null, s.count > 1 ? Math.sqrt(s.m2 / (s.count - 1)) : null,
                        s.count, s.days.first(), s.days.last(), s.days.size(), coverage,
                        amount(s.average()), amount(s.high), amount(s.low));
            }
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 2 || args.length > 3)
            throw new IllegalArgumentException("Usage: QuantAumReport <observations.csv> <output_dir> [registry.csv]");
        generate(Path.of(args[0]), Path.of(args[1]), args.length == 3 ? Path.of(args[2]) : null);
    }
}
