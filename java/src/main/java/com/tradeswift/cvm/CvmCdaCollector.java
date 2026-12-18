package com.tradeswift.cvm;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** CVM CDA archive planner and selective BLC_2 downloader. */
public final class CvmCdaCollector {
    private CvmCdaCollector() {}
    public static final String BLOCK = "BLC_2";
    public static final int FIRST_HIST_YEAR = 2005;
    public static final int LAST_HIST_YEAR = 2022;
    public static final int FIRST_MONTHLY_YEAR = 2023;
    private static final String HIST_URL = "https://dados.cvm.gov.br/dados/FI/DOC/CDA/DADOS/HIST/cda_fi_%d.zip";
    private static final String MONTHLY_URL = "https://dados.cvm.gov.br/dados/FI/DOC/CDA/DADOS/cda_fi_%04d%02d.zip";

    public record Archive(URI uri, Path destination) {}

    public static List<Archive> plan(Path destinationDir, YearMonth cutoff) {
        List<Archive> jobs = new ArrayList<>();
        for (int year = FIRST_HIST_YEAR; year <= LAST_HIST_YEAR; year++)
            jobs.add(new Archive(URI.create(HIST_URL.formatted(year)), destinationDir.resolve("cda_fi_BLC_2_" + year + ".csv")));
        for (YearMonth month = YearMonth.of(FIRST_MONTHLY_YEAR, 1); !month.isAfter(cutoff); month = month.plusMonths(1))
            jobs.add(new Archive(URI.create(MONTHLY_URL.formatted(month.getYear(), month.getMonthValue())),
                    destinationDir.resolve("cda_fi_BLC_2_" + month.getYear() + "%02d.csv".formatted(month.getMonthValue()))));
        return List.copyOf(jobs);
    }

    /** Extracts the first archive member whose name contains the requested block string. */
    public static boolean extractMember(Path zipPath, String memberSubstring, Path destination) throws IOException {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.getName().contains(memberSubstring)) continue;
                Path parent = destination.toAbsolutePath().getParent();
                if (parent != null) Files.createDirectories(parent);
                Path temporary = destination.resolveSibling(destination.getFileName() + ".part");
                try (InputStream input = zip.getInputStream(entry)) { Files.copy(input, temporary, java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
                try { Files.move(temporary, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
                catch (java.nio.file.AtomicMoveNotSupportedException ignored) { Files.move(temporary, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
                return true;
            }
        }
        return false;
    }

    /** Matches the Python collector's skip-existing and HTTP-failure behavior. */
    public static boolean downloadAndExtract(URI uri, Path destination, HttpClient client) throws IOException, InterruptedException {
        if (Files.exists(destination)) return true;
        Path parent = destination.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Path zip = destination.resolveSibling(destination.getFileName() + ".zip.tmp");
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
            HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(zip,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE));
            if (response.statusCode() != 200) return false;
            return extractMember(zip, BLOCK, destination);
        } finally {
            Files.deleteIfExists(zip);
        }
    }

    public static List<Boolean> downloadAll(Path destinationDir, YearMonth cutoff, HttpClient client)
            throws IOException, InterruptedException {
        Files.createDirectories(destinationDir);
        List<Boolean> results = new ArrayList<>();
        for (Archive archive : plan(destinationDir, cutoff))
            results.add(downloadAndExtract(archive.uri(), archive.destination(), client));
        return List.copyOf(results);
    }
}
