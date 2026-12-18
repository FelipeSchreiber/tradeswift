package com.tradeswift.api;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class HedgeFundsResource {
    private static final Logger LOG = Logger.getLogger(HedgeFundsResource.class);

    @ConfigProperty(name = "tradeswift.hedge-funds.directory", defaultValue = "data/processors/funds")
    String directory;

    private record Point(LocalDate date, double value) {}
    private record Fund(String cnpj, String date, String name, double aum, boolean complete) {}
    private record CsvData(Set<String> columns, List<CSVRecord> rows) {}

    @GET
    @Path("/hedge-funds/aum-time-series")
    public Map<String, Object> aumTimeSeries() throws IOException {
        return aumTimeSeries(java.nio.file.Path.of(directory, "index_master_aum_weighted_pct.csv"));
    }

    @GET
    @Path("/hedge-funds/fund-table")
    public Map<String,Object> fundTable() throws IOException {
        return fundTable(java.nio.file.Path.of(directory));
    }

    static Map<String,Object> fundTable(java.nio.file.Path directory) throws IOException {
        CsvData csv=readCsv(directory.resolve("cdi_quant_feeder_funds.csv"));
        if(csv.rows().isEmpty())return Map.of("title","Fund Table","data",List.of());
        if(!csv.columns().containsAll(Set.of("CNPJ_FUNDO","DT_COMPTC","VL_PATRIM_LIQ")))
            throw new IllegalArgumentException("missing hedge-fund table CSV columns");
        Map<String,Fund> latest=new LinkedHashMap<>();double total=0;
        for(CSVRecord row:csv.rows()) {
            String cnpj=row.get("CNPJ_FUNDO"),date=row.get("DT_COMPTC");
            LocalDate.parse(date);
            double amount=Double.parseDouble(row.get("VL_PATRIM_LIQ"));
            if(!Double.isFinite(amount))throw new IllegalArgumentException("non-finite fund AUM");
            boolean complete=row.isConsistent();
            for(String value:row)if(value.isEmpty()||value.equalsIgnoreCase("nan")||value.equalsIgnoreCase("n/a"))complete=false;
            String name=csv.columns().contains("nome_fundo_42000")?row.get("nome_fundo_42000"):"";
            Fund previous=latest.get(cnpj);
            if(previous==null||date.compareTo(previous.date())>0)latest.put(cnpj,new Fund(cnpj,date,name,amount,complete));
        }
        List<Fund> active=new ArrayList<>();
        for(Fund fund:latest.values())if(fund.complete()&&fund.aum()>0){active.add(fund);total+=fund.aum();}
        active.sort(Comparator.comparingDouble(Fund::aum).reversed());
        List<Map<String,Object>> rows=new ArrayList<>();
        for(Fund fund:active)rows.add(Map.of("cnpj",fund.cnpj(),"name",fund.name(),
                "aum_mm",Math.rint(fund.aum()/1e4)/100,"pct_total",Math.rint(fund.aum()/total*10000)/100));
        return Map.of("title","Active Quant Funds","data",rows);
    }

    @GET
    @Path("/hedge-funds/top-quant-funds")
    public Map<String, Object> topQuantFunds() throws IOException {
        return performance(java.nio.file.Path.of(directory), "top_funds_quant.csv", "Top Quant Funds");
    }

    @GET
    @Path("/hedge-funds/selected-quant-funds")
    public Map<String, Object> selectedQuantFunds() throws IOException {
        return performance(java.nio.file.Path.of(directory), "selected_funds_quant.csv", "Selected Quant Funds");
    }

    @GET
    @Path("/hedge-funds/all-quant-funds")
    public Map<String, Object> allQuantFunds() throws IOException {
        return performance(java.nio.file.Path.of(directory), "all_funds_quant.csv", "All Quant Funds");
    }

    @GET
    @Path("/hedge-funds/industry-funds")
    public Map<String, Object> industryFunds() throws IOException {
        return performance(java.nio.file.Path.of(directory), "top_funds_industry.csv", "Industry Funds");
    }

    static Map<String, Object> performance(java.nio.file.Path directory, String file, String title) throws IOException {
        CsvData funds = readCsv(directory.resolve(file));
        java.nio.file.Path cdiPath = directory.resolve("cdi_data.csv");
        CsvData cdi = readCsv(cdiPath);
        if (funds.rows().isEmpty()) return Map.of("title", title, "series", Map.of());
        if (!Files.exists(cdiPath)) throw new NoSuchFileException(cdiPath.toString());
        if (!funds.columns().containsAll(Set.of("DT_COMPTC", "fund_name", "same_base_VL_QUOTA"))
                || !cdi.columns().containsAll(Set.of("data_90200", "indice_di_90200")))
            throw new IllegalArgumentException("missing fund performance CSV columns");
        Map<String, List<Point>> groups = new LinkedHashMap<>();
        for (var row : funds.rows())
            groups.computeIfAbsent(row.get("fund_name"), ignored -> new ArrayList<>())
                    .add(point(row, "DT_COMPTC", "same_base_VL_QUOTA"));
        List<Point> cdiPoints = new ArrayList<>();
        for (var row : cdi.rows()) cdiPoints.add(point(row, "data_90200", "indice_di_90200"));
        groups.put("CDI", cdiPoints);
        Map<String, Object> result = new LinkedHashMap<>();
        groups.forEach((name, points) -> {
            points.sort(Comparator.comparing(Point::date));
            result.put(name, Map.of("dates", points.stream().map(p -> p.date().toString()).toList(),
                    "values", points.stream().map(Point::value).toList()));
        });
        return Map.of("title", title + " Performance", "series", result);
    }

    private static Point point(CSVRecord row, String dateColumn, String valueColumn) {
        double value = Double.parseDouble(row.get(valueColumn));
        if (!Double.isFinite(value)) throw new IllegalArgumentException("non-finite fund performance");
        return new Point(LocalDate.parse(row.get(dateColumn)), value);
    }

    private static CsvData readCsv(java.nio.file.Path path) throws IOException {
        if (!Files.exists(path)) return new CsvData(Set.of(), List.of());
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8);
                var csv = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
                        .setAllowMissingColumnNames(true).build().parse(reader)) {
            return new CsvData(Set.copyOf(csv.getHeaderMap().keySet()), csv.getRecords());
        }
    }

    static Map<String, Object> aumTimeSeries(java.nio.file.Path path) throws IOException {
        if (!Files.exists(path)) {
            LOG.warnf("Hedge-fund AUM data not found: %s", path);
            return Map.of("title", "Quant Sector AUM", "series", Map.of());
        }
        List<Point> points = new ArrayList<>();
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8);
                var csv = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
                        .setAllowMissingColumnNames(true).build().parse(reader)) {
            if (!csv.getHeaderMap().containsKey("DT_COMPTC") || !csv.getHeaderMap().containsKey("VL_PATRIM_LIQ")) {
                LOG.warnf("Hedge-fund AUM data lacks required columns: %s", path);
                return Map.of("title", "Quant Sector AUM", "series", Map.of());
            }
            for (var row : csv) {
                double value = Double.parseDouble(row.get("VL_PATRIM_LIQ")) / 1e9;
                if (!Double.isFinite(value)) throw new IllegalArgumentException("non-finite AUM");
                points.add(new Point(LocalDate.parse(row.get("DT_COMPTC")), value));
            }
        }
        if (points.isEmpty()) return Map.of("title", "Quant Sector AUM", "series", Map.of());
        points.sort(Comparator.comparing(Point::date));
        return Map.of("title", "Quant Sector AUM Over Time", "series", Map.of("AUM", Map.of(
                "dates", points.stream().map(p -> p.date().toString()).toList(),
                "values", points.stream().map(Point::value).toList())));
    }
}
