package com.tradeswift.cvm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Date-window planner and archive extraction path for CVM open-fund daily data. */
public final class CvmOpenFundsCollector {
    private CvmOpenFundsCollector() {}
    private static final String BASE = "https://dados.cvm.gov.br/dados/FI/DOC/INF_DIARIO/DADOS/";
    public record Archive(URI uri, String filename, boolean monthly) {}

    public static List<Archive> plan(int firstYear, LocalDate today) {
        List<Archive> result = new ArrayList<>();
        for (int year = firstYear; year < 2021; year++) {
            String name = "inf_diario_fi_" + year + ".zip";
            result.add(new Archive(URI.create(BASE + "HIST/" + name), name, false));
        }
        LocalDate cutoff = twoBusinessDaysAgo(today);
        for (int year = 2021; year <= cutoff.getYear(); year++) {
            int lastMonth = year == cutoff.getYear() ? cutoff.getMonthValue() : 12;
            for (int month = 1; month <= lastMonth; month++) {
                String name = "inf_diario_fi_%04d%02d.zip".formatted(year, month);
                result.add(new Archive(URI.create(BASE + name), name, true));
            }
        }
        return List.copyOf(result);
    }

    public static List<Boolean> downloadData(int firstYear, LocalDate today, java.nio.file.Path extractDir,
                                             HttpClient client) throws IOException, InterruptedException {
        List<Boolean> result = new ArrayList<>();
        for (Archive archive : plan(firstYear, today))
            result.add(CvmFundRegistryCollector.downloadAll(archive.uri(), extractDir, client));
        return List.copyOf(result);
    }

    public static LocalDate twoBusinessDaysAgo(LocalDate today) {
        LocalDate cursor = today;
        int remaining = 2;
        while (remaining > 0) {
            cursor = cursor.minusDays(1);
            if (isBrazilBusinessDay(cursor)) remaining--;
        }
        return cursor;
    }

    /** National public holidays from holidays.Brazil() (no state subdivision). */
    public static boolean isBrazilBusinessDay(LocalDate date) {
        DayOfWeek day = date.getDayOfWeek();
        if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) return false;
        int year = date.getYear();
        Set<LocalDate> holidays = nationalPublicHolidays(year);
        return !holidays.contains(date);
    }

    private static Set<LocalDate> nationalPublicHolidays(int year) {
        Set<LocalDate> dates = new HashSet<>(Set.of(
                LocalDate.of(year, 1, 1), LocalDate.of(year, 9, 7), LocalDate.of(year, 11, 2),
                LocalDate.of(year, 11, 15)));
        if (year != 1931 && year != 1932) dates.add(LocalDate.of(year, 4, 21));
        if (year >= 1925) dates.add(LocalDate.of(year, 5, 1));
        if (year >= 1980) dates.add(LocalDate.of(year, 10, 12));
        if (year >= 2024) dates.add(LocalDate.of(year, 11, 20));
        if (year >= 1922) dates.add(LocalDate.of(year, 12, 25));
        dates.add(easterSunday(year).minusDays(2));
        return dates;
    }

    private static LocalDate easterSunday(int year) {
        int a=year%19,b=year/100,c=year%100,d=b/4,e=b%4,f=(b+8)/25,g=(b-f+1)/3;
        int h=(19*a+b-d-g+15)%30,i=c/4,k=c%4,l=(32+2*e+2*i-h-k)%7,m=(a+11*h+22*l)/451;
        int month=(h+l-7*m+114)/31, day=(h+l-7*m+114)%31+1;
        return LocalDate.of(year, month, day);
    }
}
