package com.tradeswift.cvm;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** In-memory builder for the tidy DRE/DVA YTD and LTM series. */
public final class IncomeStatementProcessor {
    private IncomeStatementProcessor() {}

    public record Input(String cnpj, LocalDate referDate, String version, String companyName, String cvmCode,
                        String currencyScale, String order, LocalDate startDate, LocalDate endDate,
                        String accountCode, String accountDescription, String value,
                        String statement, String scope) {}
    public record Row(String cnpj, String cvmCode, String companyName, String scope,
                      LocalDate startDate, LocalDate endDate, String quarter, String item,
                      String accountCode, String accountDescription, double ytd, Double ltm) {}

    public static List<Row> build(List<Input> input) {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) {
            Input row = input.get(i);
            if (row.order() != null && row.order().toUpperCase(Locale.ROOT).startsWith("PEN")) continue;
            String statement = row.statement() == null ? "" : row.statement().toUpperCase(Locale.ROOT);
            String item;
            if (statement.equals("DVA")) {
                if (!"7.04.01".equals(row.accountCode())) continue;
                item = "da";
            } else if (statement.equals("DRE")) {
                if (row.accountCode() == null || row.accountCode().chars().filter(c -> c == '.').count() != 1) continue;
                item = CvmFinancialUtils.incomeStatementItem(row.accountCode(), row.accountDescription());
                if (item == null) continue;
            } else continue;
            Double amount = CvmFinancialUtils.toReais(row.value(), row.currencyScale());
            if (amount == null || amount.isNaN() || row.startDate() == null || row.endDate() == null) continue;
            candidates.add(new Candidate(i, row, item, amount));
        }

        // Select the earliest exercise start for each company, original filing, item and end date.
        Map<YearToDateKey, Candidate> earliest = new HashMap<>();
        for (Candidate candidate : candidates) {
            Input row = candidate.input;
            YearToDateKey key = new YearToDateKey(row.cvmCode(), row.referDate(), row.version(), candidate.item, row.endDate());
            Candidate old = earliest.get(key);
            if (old == null || row.startDate().isBefore(old.input.startDate())) earliest.put(key, candidate);
        }

        // Ref filings: latest report date, then numeric version, per final time-series key.
        Map<SeriesKey, Candidate> latest = new HashMap<>();
        for (Candidate candidate : earliest.values()) {
            Input row = candidate.input;
            SeriesKey key = new SeriesKey(row.cvmCode(), row.scope(), candidate.item, row.endDate());
            Candidate old = latest.get(key);
            if (old == null || filingCompare(candidate, old) > 0
                    || (filingCompare(candidate, old) == 0 && candidate.originalIndex() > old.originalIndex()))
                latest.put(key, candidate);
        }
        List<Candidate> selected = new ArrayList<>(latest.values());
        // Rows from an all-zero company/scope/date report are placeholders and must not affect LTM.
        Map<PeriodKey, Boolean> nonzeroPeriod = new HashMap<>();
        for (Candidate candidate : selected) {
            Input row = candidate.input;
            PeriodKey key = new PeriodKey(row.cvmCode(), row.scope(), row.endDate());
            nonzeroPeriod.merge(key, candidate.amount != 0.0, Boolean::logicalOr);
        }
        selected.removeIf(candidate -> !nonzeroPeriod.get(new PeriodKey(candidate.input.cvmCode(),
                candidate.input.scope(), candidate.input.endDate())));
        selected.sort(Comparator.comparing((Candidate c) -> safe(c.input.companyName()))
                .thenComparing(c -> safe(c.input.scope())).thenComparing(c -> c.item)
                .thenComparing(c -> c.input.endDate()));

        Map<SeriesKey, Double> ytdByDate = new HashMap<>();
        for (Candidate candidate : selected) {
            Input row = candidate.input;
            ytdByDate.put(new SeriesKey(row.cvmCode(), row.scope(), candidate.item, row.endDate()),
                    candidate.item.equals("da") ? Math.abs(candidate.amount) : candidate.amount);
        }
        List<Row> result = new ArrayList<>();
        for (Candidate candidate : selected) {
            Input inputRow = candidate.input;
            double ytd = ytdByDate.get(new SeriesKey(inputRow.cvmCode(), inputRow.scope(), candidate.item, inputRow.endDate()));
            Double ltm = ltm(ytd, inputRow, candidate.item, ytdByDate);
            result.add(new Row(inputRow.cnpj(), safe(inputRow.cvmCode()), safe(inputRow.companyName()), inputRow.scope(),
                    inputRow.startDate(), inputRow.endDate(), CvmFinancialUtils.quarterLabel(inputRow.endDate().getYear(),
                    inputRow.endDate().getMonthValue()), candidate.item, inputRow.accountCode(),
                    safe(inputRow.accountDescription()), ytd, ltm));
        }
        return result;
    }

    private static Double ltm(double ytd, Input row, String item, Map<SeriesKey, Double> values) {
        if (ChronoUnit.DAYS.between(row.startDate(), row.endDate()) >= 360) return ytd;
        Double previousSame = values.get(new SeriesKey(row.cvmCode(), row.scope(), item, row.endDate().minusYears(1)));
        Double previousFiscal = values.get(new SeriesKey(row.cvmCode(), row.scope(), item, row.startDate().minusDays(1)));
        return previousSame == null || previousFiscal == null ? null : ytd + previousFiscal - previousSame;
    }

    private static int filingCompare(Candidate a, Candidate b) {
        LocalDate ad = a.input.referDate(), bd = b.input.referDate();
        if (ad != null || bd != null) {
            if (ad == null) return -1;
            if (bd == null) return 1;
            int cmp = ad.compareTo(bd);
            if (cmp != 0) return cmp;
        }
        return Double.compare(version(a.input.version()), version(b.input.version()));
    }
    private static double version(String value) {
        try { return value == null ? 1.0 : Double.parseDouble(value.strip()); }
        catch (NumberFormatException ignored) { return 1.0; }
    }
    private static String safe(String value) { return value == null ? "" : value.strip(); }

    private record Candidate(int originalIndex, Input input, String item, double amount) {}
    private record YearToDateKey(String cvm, LocalDate refer, String version, String item, LocalDate end) {}
    private record SeriesKey(String cvm, String scope, String item, LocalDate end) {}
    private record PeriodKey(String cvm, String scope, LocalDate end) {}
}
