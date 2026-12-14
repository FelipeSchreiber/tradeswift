package com.tradeswift.funds;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;

/** Streaming CVM holdings classification from classify_master_feeder_role.py. */
public final class FundRoleFiles {
    private FundRoleFiles() {}

    static final CSVFormat FUNDS = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).build();
    private static final CSVFormat CDA = FUNDS.builder().setDelimiter(';').setQuote(null).build();
    static final CSVFormat OUTPUT = CSVFormat.DEFAULT.builder().setRecordSeparator("\n").build();
    private static final Set<String> MISSING = Set.of("", "NA", "NaN", "nan", "NULL", "null", "N/A", "None", "<NA>");

    public static Set<String> loadFundUniverse(Path path) throws IOException {
        Set<String> universe = new HashSet<>();
        try (CSVParser parser = CSVParser.parse(path, StandardCharsets.UTF_8, FUNDS)) {
            var header = parser.getHeaderMap();
            var name = header.containsKey("\ufeffCNPJ_FUNDO") ? "\ufeffCNPJ_FUNDO" : "CNPJ_FUNDO";
            if (!header.containsKey(name)) throw new IOException("missing CNPJ_FUNDO");
            for (var row : parser) {
                if (row.isSet(name) && !MISSING.contains(row.get(name))) universe.add(row.get(name));
            }
        }
        return universe;
    }

    private static int column(Map<String,Integer> header, String... names) throws IOException {
        for (String name : names) if (header.containsKey(name)) return header.get(name);
        throw new IOException("missing CDA column " + names[0]);
    }

    public static Map<String,Map<String,Double>> aggregateCotasPositions(Path directory, Set<String> universe)
            throws IOException {
        // Deterministic file and insertion order preserve the first destination when totals tie.
        Map<String,Map<String,Double>> totals = new LinkedHashMap<>();
        readCotas(directory, false, (investor, destination, value) -> {
            if (universe.contains(investor)) {
                totals.computeIfAbsent(investor, unused -> new LinkedHashMap<>()).merge(destination, value, Double::sum);
            }
        });
        return totals;
    }

    private interface CotaConsumer {
        void accept(String investor, String dimension, double amount);
    }

    public static Map<String,Double> loadMonthlyCotasTotals(Path directory) throws IOException {
        Map<String,Double> totals = new java.util.HashMap<>();
        readCotas(directory, true, (investor, date, value) -> {
            String month = java.time.YearMonth.from(java.time.LocalDate.parse(date)).toString();
            totals.merge(FundAumByCategory.key(investor, month), value, Double::sum);
        });
        return totals;
    }

    private static void readCotas(Path directory, boolean monthly, CotaConsumer consumer) throws IOException {
        if (Files.notExists(directory)) return;
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().startsWith("cda_fi_BLC_2_")
                            && p.getFileName().toString().endsWith(".csv")).sorted().toList()) {
                try (var parser = CSVParser.parse(file, StandardCharsets.ISO_8859_1, CDA)) {
                    var header = parser.getHeaderMap();
                    int investor = column(header, "CNPJ_FUNDO_CLASSE", "CNPJ_FUNDO");
                    int dimension = monthly ? column(header, "DT_COMPTC")
                            : column(header, "CNPJ_FUNDO_CLASSE_COTA", "CNPJ_FUNDO_COTA");
                    int type = column(header, "TP_APLIC"), amount = column(header, "VL_MERC_POS_FINAL");
                    int last = Math.max(Math.max(investor, dimension), Math.max(type, amount));
                    for (var row : parser) {
                        if (row.size() > header.size() || row.size() <= last || MISSING.contains(row.get(dimension)))
                            continue;
                        if (MISSING.contains(row.get(investor))
                                || !row.get(type).toLowerCase(Locale.ROOT).contains("cotas de fundo")) continue;
                        double value;
                        try {
                            value = Double.parseDouble(row.get(amount));
                        } catch (NumberFormatException ignored) {
                            continue;
                        }
                        if (!Double.isFinite(value)) continue;
                        consumer.accept(row.get(investor), row.get(dimension), value);
                    }
                }
            }
        }
    }

    public static int classify(Path funds, Path directory, Path output) throws IOException {
        var universe = loadFundUniverse(funds);
        var roles = FundRoles.buildRoleTable(universe, aggregateCotasPositions(directory, universe));
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        try (CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(output), OUTPUT)) {
            printer.printRecord("CNPJ_FUNDO", "HAS_CDA_COTAS_POSITION", "TOP_PCT_COTAS", "TOP_DESTINO_CNPJ",
                    "IS_FEEDER", "IS_MASTER", "ROLE");
            for (var role : roles) {
                printer.printRecord(role.cnpj(), role.hasCdaPosition() ? "True" : "False",
                        role.topPercentage(), role.topDestination(), role.feeder() ? "True" : "False",
                        role.master() ? "True" : "False", role.label());
            }
        }
        return roles.size();
    }

    public static void main(String[] args) throws IOException {
        if (args.length > 3)
            throw new IllegalArgumentException("Usage: FundRoleFiles [tp_fundo_corrigido.csv] [cda_dir] [role_corrigido.csv]");
        String lake = System.getenv("TRADESWIFT_DATA_LAKE");
        Path root = Path.of(lake == null || lake.isEmpty() ? "data_lake" : lake);
        Path funds = args.length > 0 ? Path.of(args[0]) : root.resolve("cvm/asset_nav_aum/tp_fundo_corrigido.csv");
        Path directory = args.length > 1 ? Path.of(args[1]) : root.resolve("cvm/cda_cotas_fundos");
        Path output = args.length > 2 ? Path.of(args[2]) : root.resolve("funds/role_corrigido.csv");
        int count = classify(funds, directory, output);
        System.out.printf("Salvo %s (%d linhas)%n", output, count);
    }
}
