package com.tradeswift.etl;

import java.nio.file.Path;

public final class DailyOhlcCli {
    private DailyOhlcCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Usage: daily-ohlc <intraday.csv> <daily.csv>");
        var bars = DailyOhlcFiles.run(Path.of(args[0]), Path.of(args[1]));
        System.out.println("daily OHLC: " + bars.size() + " rows written to " + args[1]);
    }
}
