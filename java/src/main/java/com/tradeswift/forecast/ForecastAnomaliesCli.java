package com.tradeswift.forecast;

import java.nio.file.Path;

public final class ForecastAnomaliesCli {
    private ForecastAnomaliesCli() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Usage: forecast-anomalies <forecast-directory> <price-directory>");
        var rows = ForecastAnomalies.run(Path.of(args[0]), Path.of(args[1]));
        System.out.println("forecast anomalies: " + rows.size() + " dates with all three assets");
    }
}
