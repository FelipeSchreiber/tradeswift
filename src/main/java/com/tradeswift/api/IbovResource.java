package com.tradeswift.api;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Path("/api/ibov")
@Produces(MediaType.APPLICATION_JSON)
public class IbovResource {
    @ConfigProperty(name = "tradeswift.ibov.directory", defaultValue = "data_lake/b3/ibov")
    String ibovDirectory;
    @ConfigProperty(name = "tradeswift.valuation-credit.directory", defaultValue = "data_lake/cvm/balancos_cia_aberta/processed")
    String cvmDirectory;

    @GET
    @Path("/composition")
    public Response composition() throws IOException {
        var dir = java.nio.file.Path.of(ibovDirectory, "composition");
        if (!Files.isDirectory(dir)) return unavailable();
        List<java.nio.file.Path> files;
        try (var paths = Files.list(dir)) {
            files = paths.filter(path -> path.getFileName().toString().startsWith("ibov_decomposition_") && path.toString().endsWith(".csv")).sorted().toList();
        }
        if (files.isEmpty()) return unavailable();
        var file = files.getLast();
        String name = file.getFileName().toString();
        String date = name.matches(".*\\d{4}_\\d{2}_\\d{2}.*") ? name.replaceAll(".*(\\d{4})_(\\d{2})_(\\d{2}).*", "$1-$2-$3") : name.replaceFirst("\\.csv$", "");
        var rows = read(file);
        double total = rows.stream().mapToDouble(row -> parse(row.get("weight"))).sum();
        var mapRows = read(java.nio.file.Path.of(ibovDirectory, "processed", "ibov_ticker_map.csv"));
        Map<String, Map<String, String>> mappings = new TreeMap<>();
        for (var row : mapRows) mappings.put(row.get("ticker"), row);
        rows.sort(Comparator.comparingDouble((Map<String, String> row) -> parse(row.get("weight"))).reversed());
        List<Map<String, Object>> output = new ArrayList<>();
        for (var row : rows) {
            var mapped = mappings.getOrDefault(row.get("ticker"), Map.of());
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ticker", row.get("ticker").strip().toUpperCase());
            result.put("weight", total == 0 ? null : parse(row.get("weight")) / total);
            result.put("position", parseNullable(row.get("position")));
            result.put("cd_cvm", mapped.get("cd_cvm")); result.put("denom_cia", mapped.get("denom_cia"));
            result.put("setor", mapped.get("setor")); result.put("financeira", Boolean.parseBoolean(mapped.getOrDefault("financeira", "false")));
            result.put("match_method", mapped.getOrDefault("match_method", "")); output.add(result);
        }
        return Response.ok(Map.of("date", date, "rows", output)).build();
    }

    private Response unavailable() { return Response.status(503).entity(Map.of("detail", "composição do IBOV não encontrada")).build(); }
    private static List<Map<String, String>> read(java.nio.file.Path path) throws IOException {
        if (!Files.exists(path)) return List.of();
        try (CSVParser parser = CSVParser.parse(path, StandardCharsets.UTF_8, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            var result = new ArrayList<Map<String, String>>(); for (var row : parser) result.add(row.toMap()); return result;
        }
    }
    private static double parse(String value) { try { return Double.parseDouble(value); } catch (RuntimeException e) { return 0; } }
    private static Double parseNullable(String value) { try { double n = Double.parseDouble(value); return Double.isFinite(n) ? n : null; } catch (RuntimeException e) { return null; } }
}
