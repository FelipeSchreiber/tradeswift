package com.tradeswift.funds;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Date and selection helpers from data/processors/funds/_utils.py. */
public final class FundDateUtils {
    private FundDateUtils() {}
    public static final String ASQ_CNPJ = "45.121.833/0001-49";

    public static List<FundIndexUtils.FundNavRow> filterCurrentMonth(
            List<FundIndexUtils.FundNavRow> rows, LocalDate startDate) {
        LocalDate endExclusive = startDate.plusMonths(1);
        return rows.stream().filter(row -> !row.date().isBefore(startDate) && row.date().isBefore(endExclusive)).toList();
    }

    public static List<FundIndexUtils.FundNavRow> filterFromDate(
            List<FundIndexUtils.FundNavRow> rows, LocalDate startDate) {
        return rows.stream().filter(row -> !row.date().isBefore(startDate)).toList();
    }

    public static List<String> addAsq(List<String> cnpjs) {
        List<String> result = new ArrayList<>(cnpjs);
        if (!result.contains(ASQ_CNPJ)) result.add(ASQ_CNPJ);
        return result;
    }

    /** Returns the final input-order date strictly before targetDate, or null when none exists. */
    public static LocalDate findPredecessorDate(List<LocalDate> dates, LocalDate targetDate) {
        LocalDate predecessor = null;
        for (LocalDate date : dates) if (date.isBefore(targetDate)) predecessor = date;
        return predecessor;
    }
}
