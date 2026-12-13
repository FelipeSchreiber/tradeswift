package com.tradeswift.cvm;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.LocalDate;

public final class CvmDailyInformeCli {
    private CvmDailyInformeCli() {}
    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 3)
            throw new IllegalArgumentException("Usage: cvm-daily-informe <extract-dir> [--full | --truncate-after YYYY-MM-DD]");
        boolean full = false;
        LocalDate cutoff = null;
        if (args.length == 2 && args[1].equals("--full")) full = true;
        else if (args.length == 3 && args[1].equals("--truncate-after")) cutoff = LocalDate.parse(args[2]);
        else if (args.length != 1) throw new IllegalArgumentException("Usage: cvm-daily-informe <extract-dir> [--full | --truncate-after YYYY-MM-DD]");
        var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS).build();
        var result = CvmDailyInformeCollector.run(Path.of(args[0]), full, cutoff, client);
        System.out.println("CVM daily informe: downloaded=" + result.downloads() + ", appended="
                + result.appendedRows() + ", kept=" + result.keptRows() + ", dropped=" + result.droppedRows());
    }
}
