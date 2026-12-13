package com.tradeswift.etl;

import java.nio.file.Path;
import java.time.LocalDate;

public final class MockOhlcvCli {
    private MockOhlcvCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length != 2 && args.length != 8)
            throw new IllegalArgumentException("Usage: mock-ohlcv <asset> <output-root> [n-days start-price seed annual-vol drift end-date]");
        int nDays = args.length == 8 ? Integer.parseInt(args[2]) : 500;
        double startPrice = args.length == 8 ? Double.parseDouble(args[3]) : 20.0;
        long seed = args.length == 8 ? Long.parseLong(args[4]) : 42L;
        double annualVol = args.length == 8 ? Double.parseDouble(args[5]) : 0.30;
        double drift = args.length == 8 ? Double.parseDouble(args[6]) : 0.05;
        LocalDate endDate = args.length == 8 ? LocalDate.parse(args[7]) : LocalDate.now();
        var path = MockOhlcvGenerator.saveMock(args[0], Path.of(args[1]), nDays,
                startPrice, seed, annualVol, drift, endDate);
        System.out.println("mock OHLCV: " + path.toAbsolutePath());
    }
}
