package com.tradeswift.cvm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Download and extraction helpers for the CVM fund-class registry archives. */
public final class CvmFundRegistryCollector {
    private CvmFundRegistryCollector() {}
    public static final URI HISTORY_URL = URI.create("https://dados.cvm.gov.br/dados/FI/CAD/DADOS/cad_fi_hist.zip");
    public static final URI CONSOLIDATED_URL = URI.create("https://dados.cvm.gov.br/dados/FI/CAD/DADOS/registro_fundo_classe.zip");
    public static final String HISTORY_MEMBER = "cad_fi_hist_classe.csv";

    public static boolean downloadHistoryClasses(Path destinationDir, HttpClient client) throws IOException, InterruptedException {
        return downloadMember(HISTORY_URL, destinationDir.resolve(HISTORY_MEMBER), HISTORY_MEMBER, client);
    }
    public static boolean downloadConsolidatedRegistry(Path destinationDir, HttpClient client) throws IOException, InterruptedException {
        return downloadAll(CONSOLIDATED_URL, destinationDir, client);
    }

    public static boolean downloadMember(URI uri, Path destination, String exactMember, HttpClient client)
            throws IOException, InterruptedException {
        Path zip = download(uri, destination.resolveSibling(destination.getFileName() + ".zip.tmp"), client);
        if (zip == null) return false;
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            ZipEntry entry = archive.getEntry(exactMember);
            if (entry == null) return false;
            Path target = safeTarget(destination.toAbsolutePath().getParent(), destination.getFileName().toString());
            Files.createDirectories(target.getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".part");
            try (var input = archive.getInputStream(entry)) { Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING); }
            move(temporary, target);
            return true;
        } finally { Files.deleteIfExists(zip); }
    }

    public static boolean downloadAll(URI uri, Path destinationDir, HttpClient client)
            throws IOException, InterruptedException {
        Path zip = download(uri, destinationDir.resolve("registro_fundo_classe.zip.tmp"), client);
        if (zip == null) return false;
        Path root = destinationDir.toAbsolutePath().normalize();
        try (ZipFile archive = new ZipFile(zip.toFile())) {
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                Path target = safeTarget(root, entry.getName());
                if (entry.isDirectory()) { Files.createDirectories(target); continue; }
                Files.createDirectories(target.getParent());
                Path temporary = target.resolveSibling(target.getFileName() + ".part");
                try (var input = archive.getInputStream(entry)) { Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING); }
                move(temporary, target);
            }
            return true;
        } finally { Files.deleteIfExists(zip); }
    }

    private static Path download(URI uri, Path zip, HttpClient client) throws IOException, InterruptedException {
        Files.createDirectories(zip.toAbsolutePath().getParent());
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
            HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(zip,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE));
            if (response.statusCode() == 200) return zip;
            Files.deleteIfExists(zip);
            return null;
        } catch (IOException | InterruptedException failure) {
            Files.deleteIfExists(zip);
            throw failure;
        }
    }
    private static Path safeTarget(Path root, String name) throws IOException {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path target = normalizedRoot.resolve(name).normalize();
        if (!target.startsWith(normalizedRoot)) throw new IOException("archive member escapes output directory: " + name);
        return target;
    }
    private static void move(Path source, Path target) throws IOException {
        try { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException ignored) { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING); }
    }
}
