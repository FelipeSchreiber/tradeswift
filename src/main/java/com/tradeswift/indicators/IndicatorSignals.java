package com.tradeswift.indicators;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class IndicatorSignals {
    private IndicatorSignals() {}

    public static void main(String[] args) throws IOException {
        if (args.length != 3) throw new IllegalArgumentException("Usage: IndicatorSignals <asset> <prices.csv> <new-output-dir>");
        String asset = args[0];
        if (!asset.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("Invalid asset name");
        Path input = Path.of(args[1]);
        Path directory = Path.of(args[2]);
        if (!Files.isRegularFile(input)) throw new IllegalArgumentException("Missing price file");
        Files.createDirectories(directory.toAbsolutePath().getParent());
        Files.createDirectory(directory);
        MacdFileWorkflow.process(input, directory.resolve(asset + "_macd_signals.csv"));
        RsiFileWorkflow.process(input, directory.resolve(asset + "_rsi_signals.csv"));
        BollingerFileWorkflow.process(input, directory.resolve(asset + "_bb_signals.csv"));
        StochasticFileWorkflow.process(input, directory.resolve(asset + "_stoch_signals.csv"));
        CciFileWorkflow.process(input, directory.resolve(asset + "_cci_signals.csv"));
        MovingAverageFileWorkflow.process(input, directory.resolve(asset + "_ma_slow_signals.csv"));
        AdxFileWorkflow.process(input, directory.resolve(asset + "_adx_signals.csv"));
        PsarFileWorkflow.process(input, directory.resolve(asset + "_psar_signals.csv"));
        IchimokuFileWorkflow.process(input, directory.resolve(asset + "_ichimoku_signals.csv"));
        System.out.println("Wrote nine signal files to " + directory);
    }
}
