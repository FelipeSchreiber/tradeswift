package com.tradeswift.funds;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Classification gap handling from data/processors/funds/backfill_tp_fundo.py. */
public final class TpFundoBackfill {
    private TpFundoBackfill() {}
    public static final int DEFAULT_GAP_DAYS = 90;
    public static final String UNKNOWN = "DESCONHECIDO";

    public record Observation(String cnpj, LocalDate date, String originalType) {}
    public record Result(String cnpj, LocalDate date, String originalType, String correctedType, String source) {}

    /** Fills only short classification gaps using the closest known value; ties choose the previous value. */
    public static List<Result> backfill(List<Observation> observations, int gapThresholdDays) {
        if (observations == null || gapThresholdDays < 0)
            throw new IllegalArgumentException("observations and a non-negative threshold are required");
        List<Observation> sorted = new ArrayList<>(observations);
        sorted.sort(Comparator.comparing(Observation::cnpj).thenComparing(Observation::date));
        List<Result> result = new ArrayList<>(sorted.size());
        int groupStart = 0;
        while (groupStart < sorted.size()) {
            int groupEnd = groupStart + 1;
            while (groupEnd < sorted.size() && sorted.get(groupEnd).cnpj().equals(sorted.get(groupStart).cnpj())) groupEnd++;
            int[] previous = new int[groupEnd - groupStart], next = new int[groupEnd - groupStart];
            int nearest = -1;
            for (int i = groupStart; i < groupEnd; i++) {
                if (sorted.get(i).originalType() != null) nearest = i;
                previous[i - groupStart] = nearest;
            }
            nearest = -1;
            for (int i = groupEnd - 1; i >= groupStart; i--) {
                if (sorted.get(i).originalType() != null) nearest = i;
                next[i - groupStart] = nearest;
            }
            for (int i = groupStart; i < groupEnd; i++) {
                Observation row = sorted.get(i);
                if (row.originalType() != null) {
                    result.add(new Result(row.cnpj(), row.date(), row.originalType(), row.originalType(), "original"));
                    continue;
                }
                int before = previous[i - groupStart], after = next[i - groupStart];
                long beforeGap = before < 0 ? Long.MAX_VALUE : row.date().toEpochDay() - sorted.get(before).date().toEpochDay();
                long afterGap = after < 0 ? Long.MAX_VALUE : sorted.get(after).date().toEpochDay() - row.date().toEpochDay();
                boolean useBefore = before >= 0 && beforeGap <= afterGap && beforeGap <= gapThresholdDays;
                boolean useAfter = !useBefore && after >= 0 && afterGap <= gapThresholdDays;
                if (useBefore) result.add(new Result(row.cnpj(), row.date(), null, sorted.get(before).originalType(), "preenchido_proximo"));
                else if (useAfter) result.add(new Result(row.cnpj(), row.date(), null, sorted.get(after).originalType(), "preenchido_proximo"));
                else result.add(new Result(row.cnpj(), row.date(), null, UNKNOWN, "desconhecido"));
            }
            groupStart = groupEnd;
        }
        return result;
    }

    private static final Pattern NON_DIGIT = Pattern.compile("[^0-9]");
    public static String normalizeCnpj(String cnpj) {
        String digits = NON_DIGIT.matcher(cnpj == null ? "nan" : cnpj).replaceAll("");
        return "0".repeat(Math.max(0, 14 - digits.length())) + digits;
    }

    /** Applies the structural CVM register fallback, excluding the ambiguous post-reform FI label. */
    public static List<Result> applyStructuralRegister(List<Result> rows, Map<String, String> registerTypes) {
        List<Result> result = new ArrayList<>(rows.size());
        for (Result row : rows) {
            String type = row.source().equals("desconhecido")
                    ? registerTypes.get(normalizeCnpj(row.cnpj())) : null;
            if (type != null && !type.equals("FI"))
                result.add(new Result(row.cnpj(), row.date(), row.originalType(), type, "cadastro_estrutural"));
            else result.add(row);
        }
        return result;
    }
}
