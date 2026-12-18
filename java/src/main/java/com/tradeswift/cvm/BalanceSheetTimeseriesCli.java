package com.tradeswift.cvm;

/** Standalone CLI for producing balance-sheet time-series CSVs. */
public final class BalanceSheetTimeseriesCli {
    private BalanceSheetTimeseriesCli() {}
    public static void main(String[] args) throws Exception { CvmStatementProcessorCli.balance(args); }
}
