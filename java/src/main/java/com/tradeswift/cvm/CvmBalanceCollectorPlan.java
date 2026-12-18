package com.tradeswift.cvm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Decision engine for the smart/full CVM DFP/ITR archive collector. */
public final class CvmBalanceCollectorPlan {
    private CvmBalanceCollectorPlan() {}
    private static final List<String> DEFAULT_STATEMENTS = List.of("BPA", "BPP", "DRE", "DVA");
    private static final List<String> DEFAULT_SCOPES = List.of("con", "ind");
    private static final List<String> DOWNLOAD_DECISIONS = List.of("new", "missing", "refresh", "changed", "full");

    public record RemoteMetadata(Long zipBytes, String etag, String lastModified) {}
    public record PlanRow(String doc, int year, String decision, boolean download, String reason,
                          Long zipBytes, RemoteMetadata metadata) {}

    public static String zipUrl(String doc, int year) {
        String normalized = doc.toUpperCase(java.util.Locale.ROOT);
        if (!normalized.equals("DFP") && !normalized.equals("ITR")) throw new IllegalArgumentException("doc must be DFP or ITR");
        return "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/" + normalized + "/DADOS/"
                + normalized.toLowerCase(java.util.Locale.ROOT) + "_cia_aberta_" + year + ".zip";
    }

    public static String indexName(String doc, int year) {
        return doc.toLowerCase(java.util.Locale.ROOT) + "_cia_aberta_" + year + ".csv";
    }

    public static List<String> expectedMembers(String doc, int year, List<String> statements, List<String> scopes) {
        List<String> result = new ArrayList<>(); result.add(indexName(doc, year));
        if (statements != null) for (String statement : statements) for (String scope : scopes)
            result.add(doc.toLowerCase(java.util.Locale.ROOT) + "_cia_aberta_" + statement.toUpperCase(java.util.Locale.ROOT)
                    + "_" + scope.toLowerCase(java.util.Locale.ROOT) + "_" + year + ".csv");
        return result;
    }

    public static boolean wantedMember(String name, String doc, int year, List<String> statements, List<String> scopes) {
        String base = Path.of(name).getFileName().toString();
        if (base.equals(indexName(doc, year))) return true;
        if (statements == null) return base.endsWith(".csv");
        for (String statement : statements) for (String scope : scopes)
            if (base.contains("_" + statement.toUpperCase(java.util.Locale.ROOT) + "_" + scope.toLowerCase(java.util.Locale.ROOT) + "_"))
                return true;
        return false;
    }

    public static List<PlanRow> plan(List<String> docs, Map<String, List<Integer>> availableYears,
            Path destinationRoot, Integer startYear, Integer endYear, List<String> statements,
            List<String> scopes, Map<String, Map<Integer, RemoteMetadata>> remote,
            Map<String, Map<Integer, Long>> manifestBytes, int currentYear, int refreshYears, boolean fullMode)
            throws IOException {
        List<String> effectiveStatements = statements == null ? null : statements;
        List<String> effectiveScopes = scopes == null ? DEFAULT_SCOPES : scopes;
        List<PlanRow> result = new ArrayList<>();
        int refreshFrom = currentYear - refreshYears + 1;
        for (String docInput : docs) {
            String doc = docInput.toUpperCase(java.util.Locale.ROOT);
            for (int year : availableYears.getOrDefault(docInput, availableYears.getOrDefault(doc, List.of()))) {
                boolean inWindow = (startYear == null || year >= startYear) && (endYear == null || year <= endYear);
                Path outDir = destinationRoot.resolve(doc);
                Path indexPath = outDir.resolve(indexName(doc, year));
                boolean hasLocal = Files.exists(indexPath);
                if (!inWindow && !hasLocal) continue;
                List<String> missing = expectedMembers(doc, year, effectiveStatements, effectiveScopes).stream()
                        .filter(name -> !Files.exists(outDir.resolve(name))).toList();
                RemoteMetadata meta = remote.getOrDefault(doc, Map.of()).get(year);
                Long bytes = meta == null ? null : meta.zipBytes();
                Map<Integer, Long> manifestByYear = manifestBytes.getOrDefault(doc, Map.of());
                boolean hasManifestEntry = manifestByYear.containsKey(year);
                Long manifest = manifestByYear.get(year);
                String decision, reason;
                if (fullMode && inWindow) { decision = "full"; reason = "modo full"; }
                else if (!hasLocal) { decision = "new"; reason = "ainda nao baixado"; }
                else if (!missing.isEmpty()) { decision = "missing"; reason = "faltam " + missing.size() + " arquivo(s)"; }
                else if (year >= refreshFrom) { decision = "refresh"; reason = "ano recente (ultimos " + refreshYears + ")"; }
                else if (meta == null) { decision = "skip"; reason = "HEAD falhou; mantendo local"; }
                else if (hasManifestEntry) {
                    if (!manifest.equals(bytes)) { decision = "changed"; reason = "zip mudou na CVM (" + manifest + " -> " + bytes + " bytes)"; }
                    else { decision = "skip"; reason = "em dia"; }
                } else {
                    Instant local = Files.getLastModifiedTime(indexPath).toInstant();
                    Instant remoteDate = parseHttpDate(meta.lastModified());
                    if (remoteDate != null && !local.isBefore(remoteDate)) { decision = "adopt"; reason = "local mais novo que o zip; registrando no manifesto"; }
                    else { decision = "changed"; reason = "local mais antigo que o zip da CVM"; }
                }
                result.add(new PlanRow(doc, year, decision, DOWNLOAD_DECISIONS.contains(decision), reason, bytes, meta));
            }
        }
        return List.copyOf(result);
    }

    private static Instant parseHttpDate(String value) {
        if (value == null || value.isBlank()) return null;
        try { return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant(); }
        catch (DateTimeParseException ignored) { return null; }
    }
}
