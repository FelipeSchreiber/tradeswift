package com.tradeswift.math;

import java.nio.file.Path;

/** Runs a CSV backtest and writes the calculated return/equity rows. */
public final class BacktestCsvCli {
    private BacktestCsvCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 3) throw new IllegalArgumentException("Usage: <price.csv> <signal.csv> [output.csv]");
        var rows = BacktestCsvFiles.run(Path.of(args[0]), Path.of(args[1]));
        if (args.length == 3) BacktestCsvFiles.write(Path.of(args[2]), rows);
        System.out.printf("backtest: %d períodos, retorno final %s%n", rows.size(),
                rows.isEmpty() ? "n/a" : Double.toString(rows.getLast().cumulativeReturn() - 1));
    }
}
