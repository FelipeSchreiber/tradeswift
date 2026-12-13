package com.tradeswift.etl;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

public final class SignalDataGathererCli {
    private SignalDataGathererCli() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 5) throw new IllegalArgumentException("Usage: signal-data-gather <input-dir> <output-dir> <signal-substring> <assets-csv> <keywords-csv>");
        List<String> assets = Arrays.stream(args[3].split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
        List<String> keywords = Arrays.stream(args[4].split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
        var outputs = new LinkedHashMap<String, Path>();
        for (String asset : assets) outputs.put(asset, Path.of(args[1], asset + "_x_data.csv"));
        var result = SignalDataGatherer.gather(Path.of(args[0]), args[2], outputs, assets, keywords);
        for (var row : result) System.out.println(row.asset() + ": " + row.dates() + " dates, " + row.signalColumns() + " columns -> " + row.output());
    }
}
