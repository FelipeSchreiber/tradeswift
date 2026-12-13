package com.tradeswift.cvm;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;

/** Local raw-file discovery and UTF-8 output wrappers for the CVM statement builders. */
public final class CvmStatementFiles {
    private CvmStatementFiles() {}
    private static final Pattern BALANCE = Pattern.compile("_(BPA|BPP)_(con|ind)_\\d{4}\\.csv$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INCOME = Pattern.compile("_(DRE|DVA)_(con|ind)_\\d{4}\\.csv$", Pattern.CASE_INSENSITIVE);
    private static final Charset CVM_CHARSET = StandardCharsets.ISO_8859_1;
    private static final CSVFormat INPUT_FORMAT = CSVFormat.DEFAULT.builder().setDelimiter(';').setHeader()
            .setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    private static final CSVFormat OUTPUT_FORMAT = CSVFormat.DEFAULT;

    public static List<BalanceSheetProcessor.Row> loadBalanceSheets(Path rawRoot) throws IOException {
        List<BalanceSheetProcessor.Input> rows = new ArrayList<>();
        for (SourceFile source : discover(rawRoot, BALANCE)) for (CSVRecord record : read(source.path())) {
            rows.add(new BalanceSheetProcessor.Input(text(record, "CNPJ_CIA"), date(record, "DT_REFER"),
                    text(record, "VERSAO"), text(record, "DENOM_CIA"), text(record, "CD_CVM"),
                    text(record, "ESCALA_MOEDA"), text(record, "ORDEM_EXERC"), date(record, "DT_FIM_EXERC"),
                    text(record, "CD_CONTA"), text(record, "DS_CONTA"), text(record, "VL_CONTA"),
                    text(record, "ST_CONTA_FIXA"), source.statement().equals("BPA") ? "ativo" : "passivo", source.scope()));
        }
        return BalanceSheetProcessor.build(rows);
    }

    public static List<IncomeStatementProcessor.Row> loadIncomeStatements(Path rawRoot) throws IOException {
        List<IncomeStatementProcessor.Input> rows = new ArrayList<>();
        for (SourceFile source : discover(rawRoot, INCOME)) for (CSVRecord record : read(source.path())) {
            rows.add(new IncomeStatementProcessor.Input(text(record, "CNPJ_CIA"), date(record, "DT_REFER"),
                    text(record, "VERSAO"), text(record, "DENOM_CIA"), text(record, "CD_CVM"),
                    text(record, "ESCALA_MOEDA"), text(record, "ORDEM_EXERC"), date(record, "DT_INI_EXERC"),
                    date(record, "DT_FIM_EXERC"), text(record, "CD_CONTA"), text(record, "DS_CONTA"),
                    text(record, "VL_CONTA"), source.statement(), source.scope()));
        }
        return IncomeStatementProcessor.build(rows);
    }

    public static void writeBalanceSheets(Path outputDir, List<BalanceSheetProcessor.Row> rows) throws IOException {
        Files.createDirectories(outputDir);
        try (CSVPrinter printer = printer(outputDir.resolve("bp_timeseries.csv"),
                "cnpj", "cd_cvm", "denom_cia", "scope", "side", "dt_fim_exerc", "quarter", "cd_conta",
                "ds_conta", "level", "is_pl", "vl_reais")) {
            for (var row : rows) printer.printRecord(row.cnpj(), row.cvmCode(), row.companyName(), row.scope(),
                    row.side(), row.endDate(), row.quarter(), row.accountCode(), row.accountDescription(),
                    row.level(), row.equity(), row.value());
        }
        try (CSVPrinter printer = printer(outputDir.resolve("bp_companies.csv"),
                "cd_cvm", "cnpj", "denom_cia", "n_periodos", "primeiro", "ultimo", "scopes")) {
            for (var row : BalanceSheetProcessor.companiesIndex(rows)) printer.printRecord(row.cvmCode(), row.cnpj(),
                    row.companyName(), row.periodCount(), row.firstPeriod(), row.lastPeriod(), row.scopes());
        }
    }

    public static void writeIncomeStatements(Path outputDir, List<IncomeStatementProcessor.Row> rows) throws IOException {
        Files.createDirectories(outputDir);
        try (CSVPrinter printer = printer(outputDir.resolve("dre_timeseries.csv"),
                "cnpj", "cd_cvm", "denom_cia", "scope", "dt_ini_exerc", "dt_fim_exerc", "quarter", "item",
                "cd_conta", "ds_conta", "ytd", "ltm")) {
            for (var row : rows) printer.printRecord(row.cnpj(), row.cvmCode(), row.companyName(), row.scope(),
                    row.startDate(), row.endDate(), row.quarter(), row.item(), row.accountCode(),
                    row.accountDescription(), row.ytd(), row.ltm());
        }
    }

    private static List<SourceFile> discover(Path root, Pattern pattern) throws IOException {
        if (!Files.isDirectory(root)) throw new IOException("CVM raw directory does not exist: " + root);
        List<SourceFile> found = new ArrayList<>();
        for (String document : List.of("DFP", "ITR")) {
            Path dir = root.resolve(document);
            if (!Files.isDirectory(dir)) continue;
            try (var paths = Files.list(dir)) {
                for (Path path : paths.filter(Files::isRegularFile).sorted().toList()) {
                    Matcher matcher = pattern.matcher(path.getFileName().toString());
                    if (matcher.find()) found.add(new SourceFile(path, matcher.group(1).toUpperCase(Locale.ROOT),
                            matcher.group(2).toLowerCase(Locale.ROOT)));
                }
            }
        }
        if (found.isEmpty()) throw new IOException("No matching CVM statement CSV files under " + root);
        return found;
    }

    private static List<CSVRecord> read(Path path) throws IOException {
        try (CSVParser parser = CSVParser.parse(path, CVM_CHARSET, INPUT_FORMAT)) {
            return parser.getRecords();
        }
    }
    private static CSVPrinter printer(Path path, String... header) throws IOException {
        BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
        return new CSVPrinter(writer, OUTPUT_FORMAT.builder().setHeader(header).build());
    }
    private static String text(CSVRecord record, String column) {
        try { return record.get(column).strip(); }
        catch (IllegalArgumentException missing) { throw new IllegalArgumentException("Required CVM CSV column missing: " + column, missing); }
    }
    private static LocalDate date(CSVRecord record, String column) {
        String value = text(record, column);
        if (value.isEmpty()) return null;
        try { return LocalDate.parse(value); }
        catch (DateTimeParseException ignored) {
            try { return LocalDate.parse(value, DateTimeFormatter.ofPattern("dd/MM/uuuu")); }
            catch (DateTimeParseException invalid) { return null; }
        }
    }
    private record SourceFile(Path path, String statement, String scope) {}
}
