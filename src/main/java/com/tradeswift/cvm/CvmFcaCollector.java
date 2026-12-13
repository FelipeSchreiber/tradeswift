package com.tradeswift.cvm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Year;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Annual FCA company and ticker registry archive downloader. */
public final class CvmFcaCollector {
    private CvmFcaCollector() {}
    private static final String BASE_URL = "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/FCA/DADOS/";
    private static final List<String> MEMBER_TYPES = List.of("valor_mobiliario", "geral");

    public static URI archiveUri(int year) {
        return URI.create(BASE_URL + "fca_cia_aberta_" + year + ".zip");
    }
    public static List<String> wantedMembers(int year) {
        return MEMBER_TYPES.stream().map(type -> "fca_cia_aberta_" + type + "_" + year + ".csv").toList();
    }
    public static int download(int years, Path destinationDir, HttpClient client) throws IOException, InterruptedException {
        return download(years, Year.now().getValue(), destinationDir, client);
    }
    public static int download(int years, int currentYear, Path destinationDir, HttpClient client)
            throws IOException, InterruptedException {
        if (years < 0) throw new IllegalArgumentException("years must not be negative");
        int downloaded = 0;
        for (int year = currentYear - years + 1; year <= currentYear; year++)
            if (!downloadYear(year, destinationDir, client).isEmpty()) downloaded++;
        return downloaded;
    }

    /** Returns the basenames successfully written; HTTP errors return an empty list. */
    public static List<String> downloadYear(int year, Path destinationDir, HttpClient client)
            throws IOException, InterruptedException {
        return downloadYear(archiveUri(year), year, destinationDir, client);
    }

    public static List<String> downloadYear(URI uri, int year, Path destinationDir, HttpClient client)
            throws IOException, InterruptedException {
        Files.createDirectories(destinationDir);
        Path zip = destinationDir.resolve("fca_cia_aberta_" + year + ".zip.tmp");
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
            HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(zip,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE));
            if (response.statusCode() != 200) return List.of();
            return extractWanted(zip, year, destinationDir);
        } finally { Files.deleteIfExists(zip); }
    }

    /** Local archive entry point used by offline workflows and tests. */
    public static List<String> extractWanted(Path zip, int year, Path destinationDir) throws IOException {
        Files.createDirectories(destinationDir);
        Set<String> wanted = new HashSet<>(wantedMembers(year));
        List<String> written = new ArrayList<>();
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = Path.of(entry.getName().replace('\\', '/')).getFileName().toString();
                if (entry.isDirectory() || !wanted.contains(name)) continue;
                Path target = destinationDir.resolve(name);
                Path temporary = target.resolveSibling(name + ".tmp");
                try (var input = archive.getInputStream(entry)) { Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING); }
                try { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                catch (java.nio.file.AtomicMoveNotSupportedException ignored) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
                written.add(name);
            }
        }
        return List.copyOf(written);
    }
}
