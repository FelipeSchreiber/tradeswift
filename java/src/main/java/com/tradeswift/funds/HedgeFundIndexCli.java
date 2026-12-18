package com.tradeswift.funds;

import java.nio.file.Path;

public final class HedgeFundIndexCli {
    private HedgeFundIndexCli() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2)
            throw new IllegalArgumentException("Usage: hedge-fund-index <nav.csv> <index.csv>");
        var rows = HedgeFundIndexFiles.run(Path.of(args[0]), Path.of(args[1]));
        System.out.println("hedge-fund index: " + rows.size() + " rows written to " + args[1]);
    }
}
