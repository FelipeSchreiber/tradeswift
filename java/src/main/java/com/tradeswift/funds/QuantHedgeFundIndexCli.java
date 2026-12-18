package com.tradeswift.funds;

import java.nio.file.Path;

public final class QuantHedgeFundIndexCli {
    private QuantHedgeFundIndexCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length != 4)
            throw new IllegalArgumentException("Usage: quant-hedge-fund-index <funds.csv> <combined_data.csv> <fund-returns.csv> <index.csv>");
        var result = QuantHedgeFundIndexFiles.run(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
        System.out.println("quant hedge-fund index: " + result.fundRows() + " fund rows and " + result.indexRows() + " index rows written");
    }
}
