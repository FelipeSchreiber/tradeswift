package com.tradeswift.api;

import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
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
import java.util.TreeSet;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/** CVM listed-company balance-sheet routes backed by processed statement CSVs. */
@Path("/api/valuation-credito")
@Produces(MediaType.APPLICATION_JSON)
public class ValuationCreditResource {
    @ConfigProperty(name = "tradeswift.valuation-credit.directory", defaultValue = "data_lake/cvm/balancos_cia_aberta/processed")
    String directory;

    private record Company(String cvm, String cnpj, String name, int periods, String first, String last, String scopes) {}
    private record Balance(String cnpj, String cvm, String name, String scope, String side,
                           String date, String quarter, String account, String description,
                           int level, boolean equity, Double value) {}

    @GET
    @Path("/companies")
    public Response companies(@QueryParam("q") @DefaultValue("") String query,
                              @QueryParam("limit") @DefaultValue("300") String limitText) throws IOException {
        var errors = new ArrayList<Map<String, Object>>();
        var limit = QueryParameters.integer("limit", limitText, 300, errors);
        if (limit != null && (limit.compareTo(BigInteger.ONE) < 0 || limit.compareTo(BigInteger.valueOf(2000)) > 0)) {
            boolean low = limit.signum() < 0 || limit.signum() == 0;
            EvaluationResource.error(errors, low ? "greater_than_equal" : "less_than_equal", List.of("query", "limit"),
                    "Input should be " + (low ? "greater than or equal to 1" : "less than or equal to 2000"), limitText,
                    Map.of(low ? "ge" : "le", low ? 1 : 2000));
        }
        if (!errors.isEmpty()) return Response.status(422).entity(Map.of("detail", errors)).build();
        List<Company> rows = readCompanies();
        String needle = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        List<Company> filtered = rows.stream().filter(row -> row.name().toLowerCase(Locale.ROOT).contains(needle)
                || row.cnpj().toLowerCase(Locale.ROOT).contains(needle) || row.cvm().contains(needle)).toList();
        int total = filtered.size();
        List<Company> selected = new ArrayList<>(filtered);
        selected.sort(Comparator.comparingInt(Company::periods).reversed());
        selected = new ArrayList<>(selected.subList(0, Math.min(limit.intValue(), selected.size())));
        selected.sort(Comparator.comparing(Company::name));
        List<Map<String, Object>> output = new ArrayList<>();
        for (Company row : selected) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("cd_cvm", row.cvm()); item.put("cnpj", row.cnpj()); item.put("name", row.name());
            item.put("scopes", List.of(row.scopes().split(","))); item.put("n_periodos", row.periods());
            item.put("primeiro", row.first()); item.put("ultimo", row.last()); output.add(item);
        }
        return Response.ok(Map.of("companies", output, "total", total)).build();
    }

    @GET
    @Path("/balance-sheet")
    public Response balanceSheet(@QueryParam("cd_cvm") String cvmCode,
                                 @QueryParam("scope") @DefaultValue("con") String requestedScope) throws IOException {
        if (cvmCode == null) {
            List<Map<String, Object>> errors = new ArrayList<>();
            EvaluationResource.error(errors, "missing", List.of("query", "cd_cvm"), "Field required", null, null);
            return Response.status(422).entity(Map.of("detail", errors)).build();
        }
        List<Balance> all = readBalances();
        if (all.isEmpty()) return Response.status(503).entity(Map.of("detail", "base de balanços não processada")).build();
        List<Balance> company = all.stream().filter(row -> row.cvm().equals(cvmCode)).toList();
        if (company.isEmpty()) return Response.status(404).entity(Map.of("detail", "empresa não encontrada")).build();
        TreeSet<String> scopeSet = new TreeSet<>(); company.forEach(row -> scopeSet.add(row.scope()));
        String scope = scopeSet.contains(requestedScope) ? requestedScope : scopeSet.first();
        List<Balance> comp = company.stream().filter(row -> row.scope().equals(scope)).toList();
        List<Balance> ativo = comp.stream().filter(row -> row.side().equals("ativo")).toList();
        List<Balance> passivo = comp.stream().filter(row -> row.side().equals("passivo")).toList();

        // Keep duplicate total-asset dates. The fallback deduplicates date/quarter pairs.
        var dates = ativo.stream().filter(row -> row.account().equals("1"))
                .map(Balance::date).sorted().toList();
        if (dates.isEmpty()) {
            dates = comp.stream().map(row -> Map.entry(row.date(), row.quarter())).distinct()
                    .map(Map.Entry::getKey).sorted().toList();
        }
        Map<String, String> quarterByDate = new TreeMap<>();
        for (Balance row : comp) quarterByDate.put(row.date(), row.quarter());
        var quarters = dates.stream().map(quarterByDate::get).toList();
        List<Double> assets = series(ativo.stream().filter(row -> row.account().equals("1")).toList(), dates);
        List<Double> liabilitiesRaw = series(passivo.stream().filter(row -> row.account().equals("2")).toList(), dates);
        List<Double> equity = series(passivo.stream().filter(Balance::equity).toList(), dates);
        List<Double> liabilities = new ArrayList<>(), thirdParty = new ArrayList<>();
        for (int i = 0; i < dates.size(); i++) {
            Double liability = liabilitiesRaw.get(i) == null ? assets.get(i) : liabilitiesRaw.get(i);
            liabilities.add(clean(liability));
            thirdParty.add(clean(liability == null || equity.get(i) == null ? null : liability - equity.get(i)));
        }
        Balance sample = comp.getFirst();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cd_cvm", cvmCode); result.put("cnpj", sample.cnpj()); result.put("denom_cia", sample.name());
        result.put("scope", scope); result.put("scopes", List.copyOf(scopeSet)); result.put("unidade", "R$");
        result.put("dates", dates); result.put("quarters", quarters); result.put("ativo_total", assets);
        result.put("passivo_total", liabilities); result.put("patrimonio_liquido", equity);
        result.put("passivo_terceiros", thirdParty); result.put("ativo_composicao", accountSeries(ativo, dates));
        result.put("passivo_composicao", accountSeries(passivo, dates));
        return Response.ok(result).build();
    }

    private List<Company> readCompanies() throws IOException {
        java.nio.file.Path file = java.nio.file.Path.of(directory, "bp_companies.csv");
        List<Company> result = new ArrayList<>();
        try (CSVParser csv = parser(file)) {
            if (csv == null) return result;
            for (var row : csv) result.add(new Company(row.get("cd_cvm"), row.get("cnpj"), row.get("denom_cia"),
                    Integer.parseInt(row.get("n_periodos")), row.get("primeiro"), row.get("ultimo"), row.get("scopes")));
        }
        return result;
    }

    private List<Balance> readBalances() throws IOException {
        java.nio.file.Path file = java.nio.file.Path.of(directory, "bp_timeseries.csv");
        List<Balance> result = new ArrayList<>();
        try (CSVParser csv = parser(file)) {
            if (csv == null) return result;
            for (var row : csv) {
                String raw = row.get("vl_reais");
                Double value = raw == null || raw.isBlank() || raw.equalsIgnoreCase("nan") ? null : Double.valueOf(raw);
                result.add(new Balance(row.get("cnpj"), row.get("cd_cvm"), row.get("denom_cia"), row.get("scope"),
                        row.get("side"), row.get("dt_fim_exerc"), row.get("quarter"), row.get("cd_conta"),
                        row.get("ds_conta"), Integer.parseInt(row.get("level")), Boolean.parseBoolean(row.get("is_pl")), value));
            }
        }
        return result;
    }

    private static CSVParser parser(java.nio.file.Path path) throws IOException {
        if (!Files.exists(path)) return null;
        return CSVParser.parse(path, StandardCharsets.UTF_8, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build());
    }

    private static List<Double> series(List<Balance> rows, List<String> dates) {
        Map<String, Double> values = new TreeMap<>();
        for (Balance row : rows) values.put(row.date(), row.value());
        return dates.stream().map(date -> clean(values.get(date))).toList();
    }

    private static List<Map<String, Object>> accountSeries(List<Balance> rows, List<String> dates) {
        TreeMap<String, List<Balance>> grouped = new TreeMap<>();
        for (Balance row : rows) if (row.level() == 2) grouped.computeIfAbsent(row.account(), ignored -> new ArrayList<>()).add(row);
        List<Map<String, Object>> result = new ArrayList<>();
        for (var entry : grouped.entrySet()) {
            List<Balance> values = entry.getValue(); values.sort(Comparator.comparing(Balance::date));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("cd_conta", entry.getKey()); item.put("ds_conta", values.getLast().description());
            item.put("values", series(values, dates)); result.add(item);
        }
        return result;
    }

    private static Double clean(Double value) {
        if (value == null || !Double.isFinite(value)) return null;
        // Python round(float, 2) uses the exact binary value, including at decimal ties.
        return new BigDecimal(value).setScale(2, RoundingMode.HALF_EVEN).doubleValue();
    }

}
