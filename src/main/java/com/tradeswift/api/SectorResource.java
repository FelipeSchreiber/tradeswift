package com.tradeswift.api;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.eclipse.microprofile.config.inject.ConfigProperty;

@Path("/api/setores")
@Produces(MediaType.APPLICATION_JSON)
public class SectorResource {
    @ConfigProperty(name = "tradeswift.funds.directory", defaultValue = "data_lake/funds")
    String directory;

    @GET
    @Path("/industria-fundos/aum-por-categoria")
    public Response aumByCategory() throws IOException {
        var categoryRows = read("aum_by_category.csv");
        var unknownRows = read("aum_unknown_pct.csv");
        if (categoryRows.isEmpty()) return Response.ok(Map.of("title", "AUM da Indústria de Fundos por Categoria", "series", Map.of())).build();
        TreeMap<String, List<Map<String, String>>> categories = new TreeMap<>();
        for (var row : categoryRows) categories.computeIfAbsent(row.get("CATEGORIA"), ignored -> new ArrayList<>()).add(row);
        Map<String, Object> series = new LinkedHashMap<>();
        for (var entry : categories.entrySet()) {
            entry.getValue().sort(java.util.Comparator.comparing(row -> row.get("year_month")));
            series.put(entry.getKey(), Map.of("dates", entry.getValue().stream().map(row -> row.get("year_month")).toList(),
                    "values", entry.getValue().stream().map(row -> rounded(row.get("aum_total"), 1e9, 3)).toList()));
        }
        Map<String, Object> total = new LinkedHashMap<>();
        if (!unknownRows.isEmpty()) {
            unknownRows.sort(java.util.Comparator.comparing(row -> row.get("year_month")));
            total.put("dates", unknownRows.stream().map(row -> row.get("year_month")).toList());
            total.put("values", unknownRows.stream().map(row -> rounded(row.get("aum_total"), 1e9, 3)).toList());
            total.put("unknown_pct", unknownRows.stream().map(row -> decimal(row.get("pct_desconhecido"))).toList());
            total.put("unknown_aum_bi", unknownRows.stream().map(row -> rounded(row.get("aum_desconhecido"), 1e9, 3)).toList());
        }
        return Response.ok(Map.of("title", "AUM da Indústria de Fundos por Categoria (R$ bi)", "series", series, "total", total)).build();
    }

    private List<Map<String, String>> read(String name) throws IOException {
        var file = java.nio.file.Path.of(directory, name);
        if (!Files.exists(file)) return List.of();
        try (CSVParser parser = CSVParser.parse(file, StandardCharsets.UTF_8,
                CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build())) {
            var rows = new ArrayList<Map<String, String>>();
            for (var record : parser) { var row = new LinkedHashMap<String, String>(); record.toMap().forEach(row::put); rows.add(row); }
            return rows;
        }
    }

    private static Double rounded(String raw, double scale, int places) {
        Double value = decimal(raw);
        return value == null ? null : BigDecimal.valueOf(value / scale).setScale(places, RoundingMode.HALF_UP).doubleValue();
    }
    private static Double decimal(String raw) {
        try { double value = Double.parseDouble(raw); return Double.isFinite(value) ? value : null; }
        catch (RuntimeException ignored) { return null; }
    }
}
