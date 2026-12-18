package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class BlackScholesTest {
    @Test
    void priceBroadcastsOneDimensionalInputsLikePython() {
        double[] spots = {5.4};
        double[] strikes = {5.1, 5.4, 5.8};
        double[] times = {0.25, 0.5, 1.0};
        double[] volatilities = {0.2};
        double[] actual = BlackScholes.price(spots, strikes, times, 0.105, 0.05, volatilities);
        double[] expected = new double[strikes.length];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = BlackScholes.price(spots[0], strikes[i], times[i], 0.105, 0.05,
                    volatilities[0]);
        }
        assertArrayEquals(expected, actual, 0.0);
        assertArrayEquals(new double[0], BlackScholes.price(new double[0], new double[] {5.4},
                new double[] {1}, 0.105, 0.05, new double[] {0.2}), 0.0);
    }

    @Test
    void priceBroadcastsAcrossMultipleDimensionsAndScalarInputs() {
        BlackScholes.Array actual = BlackScholes.price(
                new BlackScholes.Array(new int[] {2, 1}, new double[] {5.4, 5.5}),
                new BlackScholes.Array(new int[] {1, 3}, new double[] {5.1, 5.4, 5.8}),
                new BlackScholes.Array(new int[0], new double[] {0.5}), 0.105, 0.05,
                new BlackScholes.Array(new int[] {2, 1}, new double[] {0.2, 0.25}));
        assertArrayEquals(new int[] {2, 3}, actual.shape());
        double[] expected = new double[6];
        double[] spots = {5.4, 5.5}, strikes = {5.1, 5.4, 5.8}, vols = {0.2, 0.25};
        for (int i = 0; i < spots.length; i++) for (int j = 0; j < strikes.length; j++) {
            expected[i * strikes.length + j] = BlackScholes.price(
                    spots[i], strikes[j], 0.5, 0.105, 0.05, vols[i]);
        }
        assertArrayEquals(expected, actual.values(), 0.0);
    }

    @Test
    void priceRejectsIncompatibleBroadcastLengthsAndNullInputs() {
        assertThrows(IllegalArgumentException.class, () -> BlackScholes.price(
                new double[] {5.4, 5.5}, new double[] {5.4, 5.5, 5.6}, new double[] {1},
                0.105, 0.05, new double[] {0.2}));
        assertThrows(IllegalArgumentException.class, () -> BlackScholes.price(
                null, new double[] {5.4}, new double[] {1}, 0.105, 0.05, new double[] {0.2}));
    }

    @Test
    void deterministicGridAgainstOriginalPython() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/black-scholes-grid.json")) {
            JsonNode cases = new ObjectMapper().readTree(input);
            assertEquals(288, cases.size());
            StringBuilder errors = new StringBuilder();
            int finiteIv = 0, nanIv = 0;
            double maxIvError = 0, maxRelativeError = 0;
            for (int i = 0; i < cases.size(); i++) {
                JsonNode reference = cases.get(i), p = reference.get("input");
                double s = p.get("S").asDouble(), k = p.get("K").asDouble();
                double t = p.get("T").asDouble(), rd = p.get("rd").asDouble();
                double rf = p.get("rf").asDouble(), vol = p.get("sigma").asDouble();
                String option = p.get("option").asText();
                String[] names = {"forward", "price", "delta", "vega", "gamma", "theta", "rho"};
                double[] actual = {
                    BlackScholes.forward(s, rd, rf, t),
                    BlackScholes.price(s, k, t, rd, rf, vol, option),
                    BlackScholes.delta(s, k, t, rd, rf, vol, option),
                    BlackScholes.vega(s, k, t, rd, rf, vol),
                    BlackScholes.gamma(s, k, t, rd, rf, vol),
                    BlackScholes.theta(s, k, t, rd, rf, vol, option),
                    BlackScholes.rho(s, k, t, rd, rf, vol, option)
                };
                for (int j = 0; j < names.length; j++) {
                    double expected = reference.get(names[j]).asDouble();
                    double difference = Math.abs(expected - actual[j]);
                    if (Math.abs(expected) > 1e-300) {
                        maxRelativeError = Math.max(maxRelativeError, difference / Math.abs(expected));
                    }
                    if (!Double.isFinite(actual[j]) || difference > Math.max(1e-300, Math.abs(expected) * 1e-9)) {
                        errors.append("case ").append(i).append(' ').append(names[j])
                                .append(": expected ").append(expected).append(", actual ").append(actual[j]).append('\n');
                    }
                }
                double implied = BlackScholes.impliedVol(reference.get("price").asDouble(), s, k, t, rd, rf, option);
                JsonNode expectedIv = reference.get("implied_vol");
                if (expectedIv.isNull()) {
                    nanIv++;
                    if (!Double.isNaN(implied)) {
                        errors.append("case ").append(i).append(" IV: expected NaN, actual ").append(implied).append('\n');
                    }
                } else {
                    finiteIv++;
                    double difference = Math.abs(expectedIv.asDouble() - implied);
                    maxIvError = Math.max(maxIvError, difference);
                    if (!Double.isFinite(implied) || difference > 1e-10) {
                        errors.append("case ").append(i).append(" IV: expected ").append(expectedIv.asDouble())
                                .append(", actual ").append(implied).append('\n');
                    }
                }
            }
            System.out.printf("Python grid: %d cases, %d finite IV, %d NaN IV; max relative error %.3g, max IV error %.3g%n",
                    cases.size(), finiteIv, nanIv, maxRelativeError, maxIvError);
            assertTrue(errors.isEmpty(), errors.toString());
        }
    }

    @Test
    void capturedOriginalCases() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/black-scholes-reference.json")) {
            JsonNode cases = new ObjectMapper().readTree(input);
            assertEquals(4, cases.size());
            for (JsonNode reference : cases) {
                JsonNode p = reference.get("input");
                double s = p.get("S").asDouble(), k = p.get("K").asDouble();
                double t = p.get("T").asDouble(), rd = p.get("rd").asDouble();
                double rf = p.get("rf").asDouble(), vol = p.get("sigma").asDouble();
                String option = p.get("option").asText();
                close(reference, "forward", BlackScholes.forward(s, rd, rf, t));
                double price = BlackScholes.price(s, k, t, rd, rf, vol, option);
                close(reference, "price", price);
                close(reference, "delta", BlackScholes.delta(s, k, t, rd, rf, vol, option));
                close(reference, "vega", BlackScholes.vega(s, k, t, rd, rf, vol));
                close(reference, "gamma", BlackScholes.gamma(s, k, t, rd, rf, vol));
                close(reference, "theta", BlackScholes.theta(s, k, t, rd, rf, vol, option));
                close(reference, "rho", BlackScholes.rho(s, k, t, rd, rf, vol, option));
                double implied = BlackScholes.impliedVol(price, s, k, t, rd, rf, option);
                if (reference.get("implied_vol_is_nan").asBoolean()) {
                    assertTrue(Double.isNaN(implied));
                } else {
                    assertEquals(reference.get("implied_vol").asDouble(), implied, 1e-8);
                }
            }
        }
    }

    private static void close(JsonNode reference, String name, double actual) {
        double expected = reference.get(name).asDouble();
        assertEquals(expected, actual, Math.max(Math.abs(expected) * 1e-11, 1e-300), name);
    }

    @Test
    void negativeVolatilityIsClampedOnlyForPriceGammaThetaAndRho() {
        double s = 5.4, k = 5.4, t = 0.5, rd = .105, rf = .05;
        assertEquals(0.14286019125167002, BlackScholes.price(s, k, t, rd, rf, -.2), 1e-14);
        assertEquals(0.38567768440599154, BlackScholes.delta(s, k, t, rd, rf, -.2), 1e-14);
        assertEquals(1.4343769590976942, BlackScholes.vega(s, k, t, rd, rf, -.2), 1e-14);
        assertEquals(0, BlackScholes.gamma(s, k, t, rd, rf, -.2));
        assertEquals(-0.27466672379098955, BlackScholes.theta(s, k, t, rd, rf, -.2), 1e-14);
        assertEquals(2.5619066668506636, BlackScholes.rho(s, k, t, rd, rf, -.2), 1e-14);
        assertEquals(0.9753099120283326, BlackScholes.delta(s, k, t, rd, rf, 0), 1e-14);
        assertEquals(0, BlackScholes.vega(s, k, t, rd, rf, 0));
        assertTrue(Double.isNaN(BlackScholes.delta(s, k, t, 0, 0, 0)));
        assertTrue(Double.isNaN(BlackScholes.vega(s, k, t, 0, 0, 0)));
    }

    @Test
    void zeroAndNegativeTimeFollowOriginalFloorRatherThanExpirationPayoff() {
        assertEquals(4.30857662880868e-7, BlackScholes.price(5.4, 5.4, 0, .105, .05, .2), 1e-15);
        assertEquals(0.5, BlackScholes.delta(5.4, 5.4, 0, .105, .05, .2), 1e-15);
        assertEquals(369391.00037169695, BlackScholes.gamma(5.4, 5.4, 0, .105, .05, .2), 1e-9);
        assertEquals(-215428.97991672848, BlackScholes.theta(5.4, 5.4, 0, .105, .05, .2), 1e-9);
        assertEquals(0, BlackScholes.price(5.4, 5.4, -.2, .105, .05, .2));
    }

    @Test
    void nonCallOptionsUsePutAndOmittedOptionDefaultsToCall() {
        double s = 5.4, k = 5.4, t = .5, rd = .105, rf = .05, vol = .2;
        assertEquals(BlackScholes.price(s, k, t, rd, rf, vol, "put"),
                BlackScholes.price(s, k, t, rd, rf, vol, "CALL"));
        assertEquals(BlackScholes.delta(s, k, t, rd, rf, vol, "put"),
                BlackScholes.delta(s, k, t, rd, rf, vol, null));
        assertEquals(BlackScholes.theta(s, k, t, rd, rf, vol, "put"),
                BlackScholes.theta(s, k, t, rd, rf, vol, ""));
        assertEquals(BlackScholes.rho(s, k, t, rd, rf, vol, "put"),
                BlackScholes.rho(s, k, t, rd, rf, vol, "unknown"));
        assertEquals(BlackScholes.price(s, k, t, rd, rf, vol, "call"),
                BlackScholes.price(s, k, t, rd, rf, vol));
    }

    @Test
    void impliedVolatilityHonorsIntrinsicAndBracketingBoundaries() {
        double s = 5.4, k = 5.4, t = 1, rd = 0, rf = 0;
        double intrinsic = BlackScholes.price(s, k, t, rd, rf, 1e-6);
        assertTrue(Double.isNaN(BlackScholes.impliedVol(intrinsic + 1e-12, s, k, t, rd, rf)));
        assertTrue(Double.isNaN(BlackScholes.impliedVol(BlackScholes.price(s, k, t, rd, rf, .00005), s, k, t, rd, rf)));
        assertTrue(Double.isNaN(BlackScholes.impliedVol(BlackScholes.price(s, k, t, rd, rf, 5.1), s, k, t, rd, rf)));
        assertEquals(1e-4, BlackScholes.impliedVol(BlackScholes.price(s, k, t, rd, rf, 1e-4), s, k, t, rd, rf));
        assertEquals(5, BlackScholes.impliedVol(BlackScholes.price(s, k, t, rd, rf, 5), s, k, t, rd, rf));
        assertTrue(Double.isNaN(BlackScholes.impliedVol(Double.NaN, s, k, t, rd, rf)));
        double put = BlackScholes.price(s, k, t, rd, rf, .3, "put");
        assertEquals(.3, BlackScholes.impliedVol(put, s, k, t, rd, rf, "not-call"), 1e-8);
    }
}
