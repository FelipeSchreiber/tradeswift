package com.tradeswift.funds;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FundRiskTest {
    private static void check(double[][] expected, double[][] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; ++i) assertArrayEquals(expected[i], actual[i], 1e-14);
    }

    @Test void matchesPandasRiskMeasuresAndCenteredDailyMatrices() throws Exception {
        var mapper = new ObjectMapper();
        var fixture = mapper.readTree(Path.of("tests/fixtures/fund-risk.json").toFile());
        var returns = mapper.treeToValue(fixture.get("returns"), double[][].class);
        for (String key : new String[]{"var", "vol", "covariance", "daily_to_anual_vol",
                                      "weekly_to_anual_vol", "montly_to_anual_vol"})
            check(mapper.treeToValue(fixture.get(key), double[][].class), FundRisk.ewmaRiskMeasure(returns, .87, key));
        var sequence = FundRisk.dailyEwmaCovariances(returns, .87);
        assertEquals(returns.length, sequence.length);
        for (int i = 0; i < sequence.length; ++i)
            check(mapper.treeToValue(fixture.get("daily").get(i), double[][].class), sequence[i]);
    }

    @Test void appliesFirstColumnFilterOnlyIfFirstRowIsIncomplete() {
        double missing = Double.NaN;
        check(new double[][]{{1, 4}, {2.5, 10}},
              FundRisk.ewmaRiskMeasure(new double[][]{{missing, missing}, {1, 2}, {missing, 3}, {2, 4}}, .5, "var"));
        assertThrows(IllegalArgumentException.class,
                () -> FundRisk.ewmaRiskMeasure(new double[][]{{1, missing}}, .94, "vol"));
    }
}
