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
    private static final URI CVM_DOC_BASE = URI.create("https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC");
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
        if (refreshYears < 0) throw new IllegalArgumentException("refreshYears must not be negative");
        Files.createDirectories(destinationRoot);
        Map<String,List<Integer>> years = new LinkedHashMap<>();
        Map<String,Map<Integer,CvmBalanceCollectorPlan.RemoteMetadata>> metadata = new LinkedHashMap<>();
        for (String raw : docs) {
            String doc = raw.toUpperCase(java.util.Locale.ROOT);
            if (!doc.equals("DFP") && !doc.equals("ITR")) throw new IllegalArgumentException("doc must be DFP or ITR");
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
                putMetadata(entry, row.metadata()); entry.put("downloaded_at", java.time.LocalDateTime.ofInstant(
                        Files.getLastModifiedTime(out.resolve(CvmBalanceCollectorPlan.indexName(row.doc(), row.year()))).toInstant(),
                        java.time.ZoneId.systemDefault()).truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString());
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
            if (entry.etag() != null) saved.put("etag", entry.etag());
            if (entry.lastModified() != null) saved.put("last_modified", entry.lastModified());
            saved.put("downloaded_at", entry.downloadedAt());
            saved.set("members", JSON.valueToTree(entry.members())); saved.put("diff", entry.diff());
            docManifest.set(Integer.toString(row.year()), saved); writeManifest(manifestPath, manifest); downloaded++;
        }
        return new RunResult(rows, downloaded);
    }

    /** Command-line equivalent of the Python collector's main entry point. */
    public static void main(String[] args) throws Exception {
        String doc = "dfp", scope = "both", mode = "smart", statementsArg = "BPA,BPP,DRE,DVA";
        Integer start = null, end = null; int refresh = 2; boolean all = false, force = false, planOnly = false;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--doc" -> doc = argument(args, ++i, "--doc");
                case "--start-year" -> start = Integer.valueOf(argument(args, ++i, "--start-year"));
                case "--end-year" -> end = Integer.valueOf(argument(args, ++i, "--end-year"));
                case "--statements" -> statementsArg = argument(args, ++i, "--statements");
                case "--all-statements" -> all = true;
                case "--scope" -> scope = argument(args, ++i, "--scope");
                case "--mode" -> mode = argument(args, ++i, "--mode");
                case "--force" -> force = true;
                case "--refresh-years" -> refresh = Integer.parseInt(argument(args, ++i, "--refresh-years"));
                case "--plan" -> planOnly = true;
                default -> throw new IllegalArgumentException("Unknown argument: " + args[i]);
            }
        }
        if (!List.of("dfp", "itr", "both").contains(doc.toLowerCase(java.util.Locale.ROOT))) throw new IllegalArgumentException("--doc must be dfp, itr, or both");
        if (!List.of("con", "ind", "both").contains(scope)) throw new IllegalArgumentException("--scope must be con, ind, or both");
        if (!List.of("smart", "full").contains(mode)) throw new IllegalArgumentException("--mode must be smart or full");
        List<String> docs = doc.equalsIgnoreCase("both") ? List.of("DFP", "ITR") : List.of(doc.toUpperCase(java.util.Locale.ROOT));
        List<String> scopes = scope.equals("both") ? List.of("con", "ind") : List.of(scope);
        List<String> statements = all ? null : java.util.Arrays.stream(statementsArg.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).toList();
        Path root = Path.of(System.getenv().getOrDefault("TRADESWIFT_DATA_LAKE", "data_lake"), "cvm", "balancos_cia_aberta");
        var result = run(docs, CVM_DOC_BASE, root, start, end, statements, scopes, Year.now().getValue(),
                refresh, force || mode.equals("full"), planOnly, HttpClient.newHttpClient());
        System.out.printf("%-4s %-5s %-8s %9s  motivo%n", "doc", "ano", "decisao", "zip");
        int todo = 0; long bytes = 0;
        for (var row : result.plan()) {
            String size = row.zipBytes() == null ? "?" : String.format(java.util.Locale.ROOT, "%.1fMB", row.zipBytes() / 1e6);
            System.out.printf("%-4s %-5d %-8s %9s  %s%n", row.doc(), row.year(), row.decision(), size, row.reason());
            if (row.download()) { todo++; bytes += row.zipBytes() == null ? 0 : row.zipBytes(); }
        }
        System.out.printf("-> %d pacote(s) a baixar (~%.0f MB), %d em dia%n", todo, bytes / 1e6, result.plan().size() - todo);
        if (!planOnly) System.out.println("DOWNLOADED_PACKAGES=" + result.downloaded());
    }

    private static String argument(String[] args, int index, String option) {
        if (index >= args.length) throw new IllegalArgumentException("Missing value for " + option);
        return args[index];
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
