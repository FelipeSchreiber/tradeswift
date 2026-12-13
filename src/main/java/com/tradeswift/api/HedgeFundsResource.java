package com.tradeswift.api;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
public class HedgeFundsResource {
    private static final Logger LOG = Logger.getLogger(HedgeFundsResource.class);

    @ConfigProperty(name = "tradeswift.hedge-funds.directory", defaultValue = "data/processors/funds")
    String directory;

    private record Point(LocalDate date, double value) {}

    @GET
    @Path("/hedge-funds/aum-time-series")
    public Map<String, Object> aumTimeSeries() throws IOException {
        return aumTimeSeries(java.nio.file.Path.of(directory, "index_master_aum_weighted_pct.csv"));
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
