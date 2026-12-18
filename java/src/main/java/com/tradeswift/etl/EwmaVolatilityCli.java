package com.tradeswift.etl;

import java.nio.file.Path;

public final class EwmaVolatilityCli {
    private EwmaVolatilityCli() {}
    public static void main(String[] args) throws Exception {
        if ((args.length == 4 || args.length == 5) && args[0].equals("--asset")) {
            int span = args.length == 5 ? Integer.parseInt(args[4]) : 30;
            var rows = EwmaVolatilityFiles.runAssetDirectories(Path.of(args[1]), Path.of(args[2]), args[3], span);
            System.out.println("EWMA volatility: " + rows.size() + " rows written for " + args[3]);
            return;
        }
        if (args.length != 2 && args.length != 3)
            throw new IllegalArgumentException("Usage: ewma-volatility <price.csv> <output.csv> [span] | ewma-volatility --asset <price-dir> <signal-dir> <asset> [span]");
        int span = args.length == 3 ? Integer.parseInt(args[2]) : 30;
        var rows = EwmaVolatilityFiles.run(Path.of(args[0]), Path.of(args[1]), span);
        System.out.println("EWMA volatility: " + rows.size() + " rows written to " + args[1]);
    }
}
