package com.tradeswift.etl;

import java.nio.file.Path;

public final class SimulatedPriceCli {
    private SimulatedPriceCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Usage: simulated-prices <output-price-directory>");
        var paths = SimulatedPriceFiles.generateDefaultSet(Path.of(args[0]));
        for (var path : paths) System.out.println("synthetic prices written to " + path);
    }
}
