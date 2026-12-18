package com.tradeswift.cvm;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/** CLI entry points for the Python balance-sheet and income-statement processors. */
public final class CvmStatementProcessorCli {
    private CvmStatementProcessorCli() {}

    public static void balance(String[] args) throws Exception {
        Paths paths = paths(args);
        var rows = CvmStatementFiles.loadBalanceSheets(paths.raw());
        CvmStatementFiles.writeBalanceSheets(paths.output(), rows);
        Set<String> companies = new HashSet<>(); Set<LocalDate> periods = new HashSet<>();
        for (var row : rows) { companies.add(row.cvmCode()); periods.add(row.endDate()); }
        System.out.printf("bp_timeseries: %,d linhas, %d empresas -> %s%n", rows.size(), companies.size(), paths.output().resolve("bp_timeseries.csv"));
        System.out.printf("bp_companies:  %,d empresas -> %s%n", BalanceSheetProcessor.companiesIndex(rows).size(), paths.output().resolve("bp_companies.csv"));
        System.out.printf("períodos: %s … %s%n", periods.stream().min(LocalDate::compareTo).orElse(null), periods.stream().max(LocalDate::compareTo).orElse(null));
    }

    public static void income(String[] args) throws Exception {
        Paths paths = paths(args);
        List<IncomeStatementProcessor.Row> rows = CvmStatementFiles.loadIncomeStatements(paths.raw());
        CvmStatementFiles.writeIncomeStatements(paths.output(), rows);
        Set<String> companies = new HashSet<>(); Set<LocalDate> periods = new HashSet<>();
        TreeMap<String,int[]> coverage = new TreeMap<>();
        for (var row : rows) {
            companies.add(row.cvmCode()); periods.add(row.endDate());
            int[] counts = coverage.computeIfAbsent(row.item(), ignored -> new int[2]); counts[1]++; if (row.ltm() != null) counts[0]++;
        }
        System.out.printf("dre_timeseries: %,d linhas, %d empresas -> %s%n", rows.size(), companies.size(), paths.output().resolve("dre_timeseries.csv"));
        System.out.printf("períodos: %s … %s%n", periods.stream().min(LocalDate::compareTo).orElse(null), periods.stream().max(LocalDate::compareTo).orElse(null));
        coverage.forEach((item, counts) -> System.out.printf("%s: %.0f%% com LTM%n", item, 100.0 * counts[0] / counts[1]));
    }

    private static Paths paths(String[] args) {
        String lake = System.getenv().getOrDefault("TRADESWIFT_DATA_LAKE", "data_lake");
        Path raw = Path.of(lake, "cvm", "balancos_cia_aberta");
        Path output = raw.resolve("processed");
        if (args.length > 2) throw new IllegalArgumentException("Usage: [raw-dir] [output-dir]");
        if (args.length > 0) raw = Path.of(args[0]);
        if (args.length > 1) output = Path.of(args[1]);
        return new Paths(raw, output);
    }
    private record Paths(Path raw, Path output) {}
}
