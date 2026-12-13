package com.tradeswift.etl;

import java.nio.file.Path;

public final class DailyReturnsCli {
    private DailyReturnsCli() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("--asset")) {
            var rows = DailyReturnsFiles.runAsset(Path.of(args[1]), args[2]);
            System.out.println("daily returns: " + rows.size() + " rows written for " + args[2]);
            return;
        }
        if (args.length != 2) throw new IllegalArgumentException("Usage: daily-returns <price.csv> <returns.csv> | daily-returns --asset <directory> <asset>");
        var rows = DailyReturnsFiles.run(Path.of(args[0]), Path.of(args[1]));
        System.out.println("daily returns: " + rows.size() + " rows written to " + args[1]);
    }
}
