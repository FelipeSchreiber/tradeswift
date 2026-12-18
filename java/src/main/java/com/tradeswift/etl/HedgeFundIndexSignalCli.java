package com.tradeswift.etl;

import java.nio.file.Path;

public final class HedgeFundIndexSignalCli {
    private HedgeFundIndexSignalCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length != 4 && args.length != 5)
            throw new IllegalArgumentException("Usage: hedge-fund-index-signal <cdi.csv> <index.csv> <raw.csv> <smoothed.csv> [window]");
        int window = args.length == 5 ? Integer.parseInt(args[4]) : 63;
        int rows = HedgeFundIndexSignalFiles.run(Path.of(args[0]), Path.of(args[1]),
                Path.of(args[2]), Path.of(args[3]), window);
        System.out.println("hedge-fund index signal: " + rows + " merged rows written");
    }
}
