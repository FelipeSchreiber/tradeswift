package com.tradeswift.cvm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.Year;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** End-to-end DFP/ITR smart collector orchestration. */
public final class CvmBalanceCollector {
    private CvmBalanceCollector() {}
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern ARCHIVE = Pattern.compile("(dfp|itr)_cia_aberta_(\\d{4})\\.zip", Pattern.CASE_INSENSITIVE);
    public record RunResult(List<CvmBalanceCollectorPlan.PlanRow> plan, int downloaded) {}

    public static List<Integer> listYears(String doc, URI baseUri, int currentYear, HttpClient client)
            throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(baseUri).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 200) {
            Matcher matcher = ARCHIVE.matcher(response.body());
            java.util.TreeSet<Integer> years = new java.util.TreeSet<>();
            while (matcher.find()) if (matcher.group(1).equalsIgnoreCase(doc)) years.add(Integer.parseInt(matcher.group(2)));
            if (!years.isEmpty()) return List.copyOf(years);
        }
        int first = doc.equalsIgnoreCase("DFP") ? 2010 : 2011;
        List<Integer> fallback = new ArrayList<>(); for (int year = first; year <= currentYear; year++) fallback.add(year);
        return List.copyOf(fallback);
    }

    public static RunResult run(List<String> docs, URI baseUri, Path destinationRoot, Integer startYear,
            Integer endYear, List<String> statements, List<String> scopes, int currentYear,
            int refreshYears, boolean fullMode, boolean dryRun, HttpClient client)
            throws IOException, InterruptedException {
        Files.createDirectories(destinationRoot);
        Map<String,List<Integer>> years = new LinkedHashMap<>();
        Map<String,Map<Integer,CvmBalanceCollectorPlan.RemoteMetadata>> metadata = new LinkedHashMap<>();
        for (String raw : docs) {
            String doc = raw.toUpperCase(java.util.Locale.ROOT);
            URI directory = URI.create(baseUri.toString().replaceAll("/$", "") + "/" + doc + "/DADOS/");
            years.put(doc, listYears(doc, directory, currentYear, client));
            Map<Integer,CvmBalanceCollectorPlan.RemoteMetadata> byYear = new LinkedHashMap<>();
            for (int year : years.get(doc)) byYear.put(year, head(doc, year, baseUri, client));
            metadata.put(doc, byYear);
        }
        Path manifestPath = destinationRoot.resolve("_manifest.json");
        JsonNode manifest = readManifest(manifestPath);
        Map<String,Map<Integer,Long>> manifestBytes = manifestBytes(manifest);
        List<CvmBalanceCollectorPlan.PlanRow> rows = CvmBalanceCollectorPlan.plan(docs, years,
                destinationRoot, startYear, endYear, statements, scopes, metadata, manifestBytes,
                currentYear, refreshYears, fullMode);
        if (dryRun) return new RunResult(rows, 0);
        int downloaded = 0;
        for (var row : rows) {
            JsonNode existingDoc = manifest.path(row.doc());
            ObjectNode docManifest;
            if (existingDoc.isObject()) docManifest = (ObjectNode) existingDoc;
            else { docManifest = JSON.createObjectNode(); manifest = ensureObject(manifest, row.doc(), docManifest); }
            if (row.decision().equals("adopt")) {
                Path out = destinationRoot.resolve(row.doc());
                List<String> members;
                try (var files = Files.list(out)) { members = files.map(p -> p.getFileName().toString())
                        .filter(n -> n.endsWith("_" + row.year() + ".csv")).sorted().toList(); }
                ObjectNode entry = JSON.createObjectNode();
                putMetadata(entry, row.metadata()); entry.put("downloaded_at", Files.getLastModifiedTime(out.resolve(CvmBalanceCollectorPlan.indexName(row.doc(), row.year()))).toInstant().toString());
                entry.set("members", JSON.valueToTree(members)); entry.put("diff", "adotado do disco");
                docManifest.set(Integer.toString(row.year()), entry); writeManifest(manifestPath, manifest); continue;
            }
            if (!row.download()) continue;
            URI uri = URI.create(baseUri.toString().replaceAll("/$", "") + "/" + row.doc() + "/DADOS/"
                    + row.doc().toLowerCase(java.util.Locale.ROOT) + "_cia_aberta_" + row.year() + ".zip");
            Path output = destinationRoot.resolve(row.doc());
            var entry = CvmBalanceCollectorArchive.downloadYear(uri, row.doc(), row.year(), statements, scopes, output, client);
            if (entry == null) continue;
            ObjectNode saved = JSON.createObjectNode(); saved.put("zip_bytes", entry.zipBytes());
            putMetadata(saved, row.metadata()); saved.put("downloaded_at", entry.downloadedAt());
            saved.set("members", JSON.valueToTree(entry.members())); saved.put("diff", entry.diff());
            docManifest.set(Integer.toString(row.year()), saved); writeManifest(manifestPath, manifest); downloaded++;
        }
        return new RunResult(rows, downloaded);
    }

    private static CvmBalanceCollectorPlan.RemoteMetadata head(String doc, int year, URI base, HttpClient client) {
        try {
            URI uri = URI.create(base.toString().replaceAll("/$", "") + "/" + doc + "/DADOS/"
                    + doc.toLowerCase(java.util.Locale.ROOT) + "_cia_aberta_" + year + ".zip");
            HttpResponse<Void> response = client.send(HttpRequest.newBuilder(uri).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() != 200) return null;
            Long size = response.headers().firstValueAsLong("Content-Length").isPresent()
                    ? response.headers().firstValueAsLong("Content-Length").getAsLong() : null;
            return new CvmBalanceCollectorPlan.RemoteMetadata(size, response.headers().firstValue("ETag").orElse(null), response.headers().firstValue("Last-Modified").orElse(null));
        } catch (Exception ignored) { return null; }
    }
    private static JsonNode readManifest(Path path) throws IOException {
        if (!Files.exists(path)) return JSON.createObjectNode();
        try { JsonNode node = JSON.readTree(path.toFile()); return node != null && node.isObject() ? node : JSON.createObjectNode(); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ignored) { return JSON.createObjectNode(); }
    }
    private static Map<String,Map<Integer,Long>> manifestBytes(JsonNode manifest) {
        Map<String,Map<Integer,Long>> result = new LinkedHashMap<>();
        manifest.fields().forEachRemaining(doc -> { Map<Integer,Long> byYear = new LinkedHashMap<>();
            doc.getValue().fields().forEachRemaining(year -> { JsonNode bytes = year.getValue().get("zip_bytes"); if (bytes != null && bytes.canConvertToLong()) byYear.put(Integer.parseInt(year.getKey()), bytes.asLong()); }); result.put(doc.getKey(), byYear); });
        return result;
    }
    private static JsonNode ensureObject(JsonNode manifest, String name, ObjectNode value) { ((ObjectNode) manifest).set(name, value); return manifest; }
    private static void putMetadata(ObjectNode node, CvmBalanceCollectorPlan.RemoteMetadata meta) {
        if (meta == null) return; if (meta.zipBytes() != null) node.put("zip_bytes", meta.zipBytes());
        if (meta.etag() != null) node.put("etag", meta.etag()); if (meta.lastModified() != null) node.put("last_modified", meta.lastModified());
    }
    private static void writeManifest(Path path, JsonNode value) throws IOException {
        Path temp = path.resolveSibling("_manifest.json.tmp"); JSON.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), value);
        try { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (java.nio.file.AtomicMoveNotSupportedException ignored) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING); }
    }
}
