package com.tradeswift.forecast;

import java.nio.file.Path;

public final class ForecastConsensusCli {
    private ForecastConsensusCli() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 4 && args.length != 5) throw new IllegalArgumentException("Usage: forecast-consensus <di.csv> <ibov.csv> <usdbrl.csv> <output.csv> [history.csv]");
        var rows = ForecastConsensus.run(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]), Path.of(args[3]),
                args.length == 5 ? Path.of(args[4]) : null);
        System.out.println("forecast consensus: " + rows.stream().filter(row -> row.signal() != null).count() + " complete dates written");
    }
}
