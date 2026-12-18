package com.tradeswift.funds;

import static com.tradeswift.funds.FundBenchmarkUtils.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** ASQ and benchmark statistics from the two fund comparison reports. */
public final class FundComparison {
    private FundComparison() {}

    private static List<FundReturn> series(JsonNode rows) {
        if (!rows.isArray() || rows.isEmpty()) throw new IllegalArgumentException("expected nonempty series");
        List<FundReturn> result = new ArrayList<>();
        var dates = new HashSet<LocalDate>();
        for (var row : rows) {
            LocalDate date = LocalDate.parse(row.required("date").asText());
            if (!dates.add(date)) throw new IllegalArgumentException("duplicate series date");
            var value = row.required("change");
            if (!value.isNull() && !value.isNumber()) throw new IllegalArgumentException("invalid series value");
            result.add(new FundReturn(date, value.isNull() ? null : value.doubleValue()));
        }
        return result;
    }

    private static double mean(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    private static double annualVol(List<Double> values) {
        if (values.size() < 2) return Double.NaN;
        double average = mean(values), sum = 0;
        for (double x : values) sum += (x - average) * (x - average);
        return Math.sqrt(sum / (values.size() - 1)) * Math.sqrt(252);
    }

    private static double correlation(List<FundReturn> base, List<FundReturn> index) {
        var lookup = new HashMap<LocalDate,Double>();
        for (var row : index) if (row.percentageChange() != null) lookup.put(row.date(), row.percentageChange());
        List<Double> a = new ArrayList<>(), b = new ArrayList<>();
        for (var row : base) {
            if (row.percentageChange() == null || !lookup.containsKey(row.date())) continue;
            a.add(row.percentageChange());
            b.add(lookup.get(row.date()));
        }
        double x = mean(a), y = mean(b), xx = 0, yy = 0, xy = 0;
        for (int i = 0; i < a.size(); ++i) {
            double u = a.get(i) - x, v = b.get(i) - y;
            xx += u * u;
            yy += v * v;
            xy += u * v;
        }
        return xy / Math.sqrt(xx * yy);
    }

    private static void metric(ObjectNode result, String key, double value) {
        if (Double.isFinite(value)) result.put(key, value);
        else result.putNull(key);
    }

    public static ObjectNode compare(ObjectNode data) {
        var funds = data.required("series");
        if (!funds.isArray() || funds.size() < 2) throw new IllegalArgumentException("expected fund and benchmark");
        var base = series(funds.get(0).required("rows"));
        List<ComparisonReturn> ibov = new ArrayList<>();
        if (data.has("ibov") && !data.get("ibov").isEmpty())
            for (var row : series(data.get("ibov"))) ibov.add(new ComparisonReturn(row.date(), row.percentageChange()));
        List<CdiRate> cdi = new ArrayList<>();
        for (var row : series(data.required("cdi"))) cdi.add(new CdiRate(row.date(), row.percentageChange()));
        var output = data.deepCopy();
        var metrics = output.putArray("metrics");
        for (var item : funds) {
            var rows = item.required("rows");
            var returns = series(rows);
            List<Double> values = new ArrayList<>(), negative = new ArrayList<>(), excess = new ArrayList<>();
            double wealth = 1;
            for (var row : returns) {
                if (row.percentageChange() == null) continue;
                double value = row.percentageChange();
                wealth *= 1 + value;
                values.add(value);
                if (value < 0) negative.add(value);
            }
            for (var row : calculateExcessReturn(returns, cdi)) if (row.value() != null) excess.add(row.value());
            var result = metrics.addObject();
            double performance = item.path("compound").asBoolean()
                    ? (returns.getLast().percentageChange() == null ? Double.NaN : wealth - 1)
                    : rows.get(rows.size() - 1).required("level").doubleValue();
            metric(result, "performance", performance);
            metric(result, "volatility", annualVol(values));
            metric(result, "sortino", 252 * mean(excess) / annualVol(negative));
            if (metrics.size() > 1) {
                metric(result, "correlation", correlation(base, returns));
                metric(result, "ir", calculateInformationRatio(base, returns, false, false, List.of()));
                metric(result, "up", calculateInformationRatio(base, returns, true, false, List.of()));
                metric(result, "down", calculateInformationRatio(base, returns, false, true, List.of()));
                if (!ibov.isEmpty()) metric(result, "ibov_down", calculateInformationRatio(base, returns, false, false, ibov));
            }
        }
        return output;
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Usage: FundComparison <series.json>");
        var mapper = new ObjectMapper();
        var input = mapper.readValue(Path.of(args[0]).toFile(), ObjectNode.class);
        System.out.println(mapper.writeValueAsString(compare(input)));
    }
}
