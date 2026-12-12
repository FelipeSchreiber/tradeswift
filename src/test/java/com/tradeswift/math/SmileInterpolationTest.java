package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class SmileInterpolationTest {
    @Test
    void matchesGeneratedPythonCurves() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/interpolation-reference.json")) {
            assertNotNull(input);
            JsonNode cases = new ObjectMapper().readTree(input);
            assertEquals(25, cases.size());
            for (JsonNode sample : cases) {
                double[] x = numbers(sample.get("k")), y = numbers(sample.get("iv"));
                double[] queries = numbers(sample.get("query"));
                for (String method : new String[] {"linear", "spline", "poly"}) {
                    var curve = SmileInterpolation.fit(x, y, method);
                    JsonNode reference = sample.path("methods").path(method);
                    for (int i = 0; i < queries.length; i++) {
                        assertEquals(reference.path("values").get(i).asDouble(),
                                curve.volatility().applyAsDouble(queries[i]), 1e-10, method);
                    }
                    if (method.equals("poly")) {
                        for (String coefficient : new String[] {"c2", "c1", "c0"})
                            assertEquals(reference.path("params").path(coefficient).asDouble(),
                                    curve.parameters().get(coefficient), 1e-10, coefficient);
                    }
                }
            }
        }
    }

    private static double[] numbers(JsonNode array) {
        double[] values = new double[array.size()];
        for (int i = 0; i < values.length; i++) values[i] = array.get(i).asDouble();
        return values;
    }

    @Test
    void matchesPythonInteriorAndExtrapolatedValues() {
        double[] x = {-.22, -.11, 0, .11, .22}, y = {.13, .115, .11, .14, .19};
        double[] query = {-.30, -.22, -.16, -.005, 0, .08, .22, .30};
        double[][] expected = {
            {.13, .13, .12181818181818183, .11022727272727273, .11, .13181818181818183, .19, .19},
            {.1410926263818826, .13, .12161291188150693, .10953665007513147, .11,
                    .12879467639798217, .19, .22740367070945583},
            {.1615454545454544, .1315714285714285, .11727272727272722, .11279383116883115,
                    .11342857142857142, .1302077922077922, .1895714285714285, .24063636363636348}
        };
        String[] methods = {"linear", "spline", "poly"};
        for (int j = 0; j < methods.length; j++) {
            var curve = SmileInterpolation.fit(x, y, methods[j]);
            for (int i = 0; i < query.length; i++)
                assertEquals(expected[j][i], curve.volatility().applyAsDouble(query[i]), 1e-13, methods[j]);
            if (j < 2) assertNull(curve.parameters());
            else {
                assertEquals(.9740259740259728, curve.parameters().get("c2"), 1e-13);
                assertEquals(.13181818181818186, curve.parameters().get("c1"), 1e-13);
                assertEquals(.11342857142857142, curve.parameters().get("c0"), 1e-13);
            }
        }
    }

    @Test
    void rejectsInvalidPointsAndMethods() {
        assertThrows(IllegalArgumentException.class, () -> SmileInterpolation.fit(new double[] {0, 0},
                new double[] {.1, .2}, "linear"));
        assertThrows(IllegalArgumentException.class, () -> SmileInterpolation.fit(new double[] {0, 1},
                new double[] {.1, .2}, "poly"));
        assertThrows(IllegalArgumentException.class, () -> SmileInterpolation.fit(new double[] {0, 1},
                new double[] {.1, .2}, "svi"));
    }
}
