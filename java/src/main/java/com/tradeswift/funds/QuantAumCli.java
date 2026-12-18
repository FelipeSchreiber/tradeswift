package com.tradeswift.funds;

import java.nio.file.Path;

public final class QuantAumCli {
    private QuantAumCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length != 4)
            throw new IllegalArgumentException("Usage: quant-aum <funds.csv> <combined_data.csv> <output.csv> <output.json>");
        var rows = QuantAumFiles.run(Path.of(args[0]), Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
        System.out.println("quant AUM: " + rows.size() + " dates written to " + args[2] + " and " + args[3]);
    }
}
