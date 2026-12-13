package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EwmaVolatilityTest {
    @Test
    void matchesPandasEwmVarianceIncludingMissingReturns() {
        double[] actual = EwmaVolatility.calculate(
                new double[] {100, 102, 101, 104, Double.NaN, 103, 107}, 3);
        assertTrue(Double.isNaN(actual[0]));
        assertTrue(Double.isNaN(actual[1]));
        assertEquals(0.020969197671552114, actual[2], 1e-14);
        assertEquals(0.02264796938194503, actual[3], 1e-14);
        assertEquals(actual[3], actual[4], 1e-15);
        assertEquals(actual[4], actual[5], 1e-15);
        assertEquals(0.019565457695906507, actual[6], 1e-14);
    }

    @Test
    void rejectsInvalidSpanAndNullInput() {
        assertThrows(IllegalArgumentException.class, () -> EwmaVolatility.calculate(new double[0], 0));
        assertThrows(IllegalArgumentException.class, () -> EwmaVolatility.calculate(null, 30));
    }
}
