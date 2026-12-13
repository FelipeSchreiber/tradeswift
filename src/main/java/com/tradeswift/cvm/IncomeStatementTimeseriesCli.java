package com.tradeswift.cvm;

/** Standalone CLI for producing DRE/DVA time-series CSVs. */
public final class IncomeStatementTimeseriesCli {
    private IncomeStatementTimeseriesCli() {}
    public static void main(String[] args) throws Exception { CvmStatementProcessorCli.income(args); }
}
