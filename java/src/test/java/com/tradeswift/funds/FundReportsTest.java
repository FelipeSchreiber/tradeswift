package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FundReportsTest {
    @Test
    void producesBothPythonMonthlyReportsFromHistoricalFiles(@TempDir Path lake) throws Exception {
        var fixtures = Path.of("tests/fixtures/fund_reports");
        try (var paths = Files.walk(fixtures.resolve("cvm"))) {
            for (Path input : paths.filter(Files::isRegularFile).toList()) {
                var file = lake.resolve(fixtures.relativize(input));
                Files.createDirectories(file.getParent());
                Files.copy(input, file);
            }
        }
        FundReports.main(new String[]{"types", lake.toString()});
        assertFalse(Files.exists(lake.resolve("funds/aum_by_category.csv")));
        assertEquals(-1L, Files.mismatch(fixtures.resolve("funds/fund_type_time_series.csv"),
                lake.resolve("funds/fund_type_time_series.csv")));
        FundRoleFiles.classify(lake.resolve("cvm/asset_nav_aum/tp_fundo_corrigido.csv"),
                lake.resolve("cvm/cda_cotas_fundos"), lake.resolve("funds/role_corrigido.csv"));
        FundReports.main(new String[]{"all", lake.toString()});
        try (var expected = Files.list(fixtures.resolve("funds"))) {
            for (var file : expected.toList())
                assertEquals(-1L, Files.mismatch(file, lake.resolve(fixtures.relativize(file))), file.toString());
        }
    }
}
