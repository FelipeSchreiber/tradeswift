package com.tradeswift.api;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.io.IOException;
import java.io.Reader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.jboss.logging.Logger;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class CvmFundsResource {
    private static final Logger LOG = Logger.getLogger(CvmFundsResource.class);
    private static final String FILE = "cdi_quant_feeder_funds.csv";
    private static final List<java.nio.file.Path> CANDIDATES = List.of(
            java.nio.file.Path.of("data/processors/funds", FILE),
            java.nio.file.Path.of("etl/get_or_generate_data/hedge_fund_industry", FILE),
            java.nio.file.Path.of("hedge_fund_industry", FILE));
    private static volatile Data cached;
    @Context UriInfo uri;

    private record Row(String date, double quota, String name) {}
    private record Data(java.nio.file.Path path, Map<String, List<Row>> funds) {}

    private static synchronized Data load() throws IOException {
        java.nio.file.Path path = CANDIDATES.stream().filter(Files::exists).findFirst().orElse(null);
        if (path == null) {
            LOG.warn("CVM funds CSV not found; returning no funds");
            return new Data(null, Map.of());
        }
        if (cached != null && path.equals(cached.path())) return cached;
        Map<String, List<Row>> funds = new TreeMap<>();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.ISO_8859_1);
                var csv = CSVFormat.DEFAULT.builder().setHeader().setAllowMissingColumnNames(true)
                        .setSkipHeaderRecord(true).build().parse(reader)) {
            for (CSVRecord record : csv) {
                String cnpj = record.get("CNPJ_FUNDO"), date = record.get("DT_COMPTC");
                String quotaText = record.get("VL_QUOTA");
                if (cnpj.isEmpty() || date.isEmpty() || quotaText.isEmpty()) continue;
                double quota = Double.parseDouble(quotaText);
                if (!(quota > 0)) continue;
                funds.computeIfAbsent(cnpj, ignored -> new ArrayList<>())
                        .add(new Row(date, quota, record.get("nome_fundo_42000")));
            }
        }
        cached = new Data(path, funds);
        return cached;
    }

    private static String cleanName(String name) {
        StringBuilder cleaned = new StringBuilder();
        name.codePoints().filter(c -> c != 0xfffd && !Character.isISOControl(c)
                && Character.getType(c) != Character.FORMAT
                && Character.getType(c) != Character.PRIVATE_USE
                && Character.getType(c) != Character.SURROGATE
                && Character.getType(c) != Character.UNASSIGNED).forEach(cleaned::appendCodePoint);
        return cleaned.toString().replaceAll("\\s+", " ").trim();
    }

    @GET
    @Path("/evaluation/cvm-funds")
    public Response funds() throws IOException {
        List<Map<String, Object>> errors = new ArrayList<>();
        String text = QueryParameters.last(uri, "limit");
        BigInteger limit = QueryParameters.integer("limit", text, 200, errors);
        if (limit != null && (limit.compareTo(BigInteger.ONE) < 0 || limit.compareTo(BigInteger.valueOf(1000)) > 0)) {
            boolean low = limit.compareTo(BigInteger.ONE) < 0;
            EvaluationResource.error(errors, low ? "greater_than_equal" : "less_than_equal", List.of("query", "limit"),
                    "Input should be " + (low ? "greater than or equal to 1" : "less than or equal to 1000"),
                    text, Map.of(low ? "ge" : "le", low ? 1 : 1000));
        }
        if (!errors.isEmpty()) return Response.status(422).entity(Map.of("detail", errors)).build();
        String q = QueryParameters.last(uri, "q");
        String needle = q == null ? "" : q.strip().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> result = new ArrayList<>();
        load().funds().forEach((cnpj, rows) -> {
            String name = rows.stream().map(Row::name).filter(s -> !s.isEmpty()).findFirst().orElse("");
            name = cleanName(name);
            if (!name.toLowerCase(Locale.ROOT).contains(needle) && !cnpj.toLowerCase(Locale.ROOT).contains(needle)) return;
            String start = rows.stream().map(Row::date).min(String::compareTo).orElseThrow();
            String end = rows.stream().map(Row::date).max(String::compareTo).orElseThrow();
            result.add(Map.of("cnpj", cnpj, "name", name, "pontos", rows.size(), "start", start, "end", end));
        });
        result.sort(Comparator.comparingInt((Map<String, Object> f) -> (int) f.get("pontos")).reversed());
        return Response.ok(Map.of("funds", result.stream().limit(limit.longValueExact()).toList())).build();
    }

    @GET
    @Path("/evaluation/cvm-fund")
    public Response fund() throws IOException {
        String cnpj = QueryParameters.last(uri, "cnpj");
        if (cnpj == null) {
            List<Map<String, Object>> errors = new ArrayList<>();
            EvaluationResource.error(errors, "missing", List.of("query", "cnpj"), "Field required", null, null);
            return Response.status(422).entity(Map.of("detail", errors)).build();
        }
        List<Row> rows = load().funds().get(cnpj);
        if (rows == null || rows.isEmpty()) return Response.status(404).entity(Map.of("detail", "fundo CVM não encontrado")).build();
        Map<LocalDate, Row> ordered = new TreeMap<>();
        for (Row row : rows) ordered.put(LocalDate.parse(row.date()), row);
        List<Map<String, Object>> returns = new ArrayList<>();
        Row previous = null;
        for (var entry : ordered.entrySet()) {
            Row current = entry.getValue();
            if (previous != null) {
                double value = current.quota() / previous.quota() - 1;
                if (Double.isFinite(value)) {
                    if (value <= -1) return Response.status(422).entity(Map.of("detail",
                            "fundo CVM fora do contrato: Value error, retorno simples deve ser maior que -1 (-100%)")).build();
                    returns.add(Map.of("date", entry.getKey().toString(), "return", value));
                }
            }
            previous = current;
        }
        if (returns.size() < 2) return Response.status(404).entity(Map.of("detail", "fundo CVM não encontrado")).build();
        String name = cleanName(ordered.values().iterator().next().name());
        if (name.isEmpty()) name = cnpj;
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("id", "cvm:" + cnpj);
        response.put("name", name);
        response.put("model", "Fundo CVM");
        response.put("description", "Retornos diários da cota reportada à CVM (CNPJ " + cnpj + ").");
        response.put("params", Map.of());
        response.put("returns", returns);
        return Response.ok(response).build();
    }
}
