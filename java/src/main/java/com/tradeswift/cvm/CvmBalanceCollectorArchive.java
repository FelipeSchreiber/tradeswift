package com.tradeswift.cvm;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

/** Selective, atomic DFP/ITR ZIP extraction and document-index change summary. */
public final class CvmBalanceCollectorArchive {
    private CvmBalanceCollectorArchive() {}
    private static final CSVFormat INDEX_CSV = CSVFormat.DEFAULT.builder().setDelimiter(';').setHeader()
            .setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build();
    public record DownloadEntry(long zipBytes, String etag, String lastModified, String downloadedAt,
                                List<String> members, String diff) {}
    public record IndexKey(String cnpj, String refer, String version) {}

    /** Downloads one ZIP, atomically extracts requested members, then removes the temporary archive. */
    public static DownloadEntry downloadYear(URI uri, String doc, int year, List<String> statements,
            List<String> scopes, Path outputDir, HttpClient client) throws IOException, InterruptedException {
        Files.createDirectories(outputDir);
        Path zip = outputDir.resolve(doc.toLowerCase(java.util.Locale.ROOT) + "_cia_aberta_" + year + ".zip.tmp");
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
            HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(zip,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                    java.nio.file.StandardOpenOption.WRITE));
            if (response.statusCode() != 200) return null;
            return extractWanted(zip, doc, year, statements, scopes, outputDir, Files.size(zip),
                    response.headers().firstValue("ETag").orElse(null),
                    response.headers().firstValue("Last-Modified").orElse(null));
        } finally { Files.deleteIfExists(zip); }
    }

    public static DownloadEntry extractWanted(Path zipPath, String doc, int year, List<String> statements,
            List<String> scopes, Path outputDir, Long actualZipBytes, String etag, String lastModified) throws IOException {
        Files.createDirectories(outputDir);
        String indexName = CvmBalanceCollectorPlan.indexName(doc, year);
        Map<IndexKey,String> oldIndex = Files.exists(outputDir.resolve(indexName)) ? readIndex(outputDir.resolve(indexName)) : Map.of();
        List<String> members = new ArrayList<>();
        Map<IndexKey,String> newIndex = Map.of();
        try (ZipFile archive = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !CvmBalanceCollectorPlan.wantedMember(entry.getName(), doc, year, statements, scopes)) continue;
                String name = Path.of(entry.getName().replace('\\', '/')).getFileName().toString();
                Path target = outputDir.resolve(name), temporary = outputDir.resolve(name + ".tmp");
                try (var input = archive.getInputStream(entry)) { Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING); }
                move(temporary, target);
                members.add(name);
                if (name.equals(indexName)) newIndex = readIndex(target);
            }
        } catch (IOException failure) {
            throw failure;
        }
        if (members.isEmpty()) return null;
        members.sort(String::compareTo);
        String diff = indexDiff(oldIndex, newIndex);
        return new DownloadEntry(actualZipBytes == null ? Files.size(zipPath) : actualZipBytes, etag, lastModified,
                LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString(), List.copyOf(members), diff);
    }

    public static Map<IndexKey,String> readIndex(Path path) throws IOException {
        Map<IndexKey,String> result = new HashMap<>();
        try (CSVParser parser = CSVParser.parse(path, StandardCharsets.ISO_8859_1, INDEX_CSV)) {
            for (var row : parser) result.put(new IndexKey(row.get("CNPJ_CIA"), row.get("DT_REFER"), row.get("VERSAO")),
                    row.get("DENOM_CIA"));
        }
        return result;
    }

    public static String indexDiff(Map<IndexKey,String> oldIndex, Map<IndexKey,String> newIndex) {
        Set<String> oldCompanies = new HashSet<>(); oldIndex.keySet().forEach(key -> oldCompanies.add(key.cnpj()));
        Set<IndexKey> newKeys = new HashSet<>(newIndex.keySet()); newKeys.removeAll(oldIndex.keySet());
        List<String> newCompanies = newIndex.entrySet().stream().filter(entry -> !oldCompanies.contains(entry.getKey().cnpj()))
                .map(Map.Entry::getValue).distinct().sorted().toList();
        if (oldIndex.isEmpty()) return newIndex.keySet().stream().map(IndexKey::cnpj).distinct().count()
                + " empresas, " + newIndex.size() + " documentos";
        if (newKeys.isEmpty()) return "sem documentos novos no indice";
        String result = "+" + newKeys.size() + " documento(s) novo(s)/reapresentado(s)";
        if (!newCompanies.isEmpty()) {
            String shown = String.join(", ", newCompanies.subList(0, Math.min(5, newCompanies.size())));
            if (newCompanies.size() > 5) shown += " ...";
            result += ", +" + newCompanies.size() + " empresa(s) nova(s): " + shown;
        }
        return result;
    }

    private static void move(Path source, Path target) throws IOException {
        try { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException ignored) { Files.move(source, target, StandardCopyOption.REPLACE_EXISTING); }
    }
}
