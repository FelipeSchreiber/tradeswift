package com.tradeswift.cvm;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared transformations from data/processors/cvm_balancos/_common.py. */
public final class CvmFinancialUtils {
    private CvmFinancialUtils() {}

    public record Filing(Map<String, Object> values) {}

    public static String stripAccents(String text) {
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFKD);
        StringBuilder result = new StringBuilder(decomposed.length());
        decomposed.codePoints().filter(code -> {
            int type = Character.getType(code);
            return type != Character.NON_SPACING_MARK && type != Character.COMBINING_SPACING_MARK
                    && type != Character.ENCLOSING_MARK;
        }).forEach(result::appendCodePoint);
        return result.toString();
    }

    /** Python's str(value).strip().lower() after Unicode NFKD accent removal. */
    public static String normDescription(Object value) {
        return stripAccents(String.valueOf(value)).strip().toLowerCase(java.util.Locale.ROOT);
    }

    public static boolean isEquityDescription(String description) {
        return normDescription(description).startsWith("patrimonio liquido");
    }

    /** DRE item selection from income_statement_timeseries._item_dre. */
    public static String incomeStatementItem(String accountCode, String description) {
        if ("3.01".equals(accountCode)) return "receita";
        String normalized = normDescription(description);
        if (normalized.startsWith("resultado antes do resultado financeiro")) return "ebit";
        if (normalized.startsWith("lucro") && normalized.contains("do periodo") && !normalized.contains("antes"))
            return "lucro_liquido";
        return null;
    }

    public static String quarterLabel(int year, int month) {
        if (month < 1 || month > 12) throw new IllegalArgumentException("month must be 1..12");
        return year + "T" + ((month - 1) / 3 + 1);
    }

    /** Equivalent to current_only: discard rows whose ORDEM_EXERC starts with PEN. */
    public static List<Map<String, Object>> currentOnly(List<Map<String, Object>> rows) {
        if (rows == null) throw new IllegalArgumentException("rows are required");
        return rows.stream().filter(row -> !String.valueOf(row.get("ORDEM_EXERC")).toUpperCase(java.util.Locale.ROOT)
                .startsWith("PEN")).toList();
    }

    /** Parses numeric values like pandas.to_numeric(errors='coerce') and applies the source scale. */
    public static Double toReais(Object value, Object currencyScale) {
        Double numeric = numeric(value);
        if (numeric == null) return null;
        String scale = String.valueOf(currencyScale).toUpperCase(java.util.Locale.ROOT);
        double multiplier = switch (scale) {
            case "MIL" -> 1_000.0;
            case "UNIDADE" -> 1.0;
            case "MILHAO" -> 1_000_000.0;
            default -> 1.0;
        };
        return numeric * multiplier;
    }

    /** Sorts by DT_REFER then numeric VERSAO and keeps the last filing for each key. */
    public static List<Filing> keepLatestFiling(List<Filing> rows, List<String> keyColumns) {
        if (rows == null || keyColumns == null) throw new IllegalArgumentException("rows and key columns are required");
        List<IndexedFiling> sorted = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) sorted.add(new IndexedFiling(i, rows.get(i)));
        sorted.sort(Comparator.comparing((IndexedFiling row) -> parseDate(row.filing.values().get("DT_REFER")),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(row -> version(row.filing.values().get("VERSAO"))));

        Map<List<Object>, Integer> latest = new HashMap<>();
        for (int i = 0; i < sorted.size(); i++) {
            Filing filing = sorted.get(i).filing;
            List<Object> key = keyColumns.stream().map(filing.values()::get).toList();
            latest.put(key, i);
        }
        List<Filing> result = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            Filing filing = sorted.get(i).filing;
            List<Object> key = keyColumns.stream().map(filing.values()::get).toList();
            if (latest.get(key) == i) result.add(filing);
        }
        return result;
    }

    private record IndexedFiling(int originalIndex, Filing filing) {}

    private static Double numeric(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.doubleValue();
        try {
            String text = value.toString().strip();
            return text.isEmpty() ? null : Double.valueOf(text);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Double version(Object value) {
        Double parsed = numeric(value);
        return parsed == null || parsed.isNaN() ? 1.0 : parsed;
    }

    private static LocalDateTime parseDate(Object value) {
        if (value == null) return null;
        String text = value.toString().strip();
        try { return LocalDateTime.parse(text.replace(' ', 'T')); }
        catch (DateTimeParseException ignored) {
            try { return LocalDate.parse(text).atStartOfDay(); }
            catch (DateTimeParseException invalid) { return null; }
        }
    }
}
