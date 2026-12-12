package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class MarketSurfaceTest {
    @Test
    void seededSurfaceMatchesOriginal() {
        var points = MarketSurface.generate(new MarketSurface.Parameters(5.4, .105, .05, 42, 15));
        assertEquals(162, points.size());
        assertEquals("1W", points.get(0).tenor());
        assertEquals(4.338187550861116, points.get(0).strike(), 1e-13);
        assertEquals(.09288333678120164, points.get(0).impliedVolatility(), 1e-13);
        assertEquals(.10692707393399001, points.get(4).impliedVolatility(), 1e-13);
        assertEquals(.13162058381641556, points.get(81).impliedVolatility(), 1e-13);
        assertEquals("20Y", points.get(161).tenor());
        assertEquals(.2921169193281862, points.get(161).impliedVolatility(), 1e-13);
        var noNoise = MarketSurface.generate(new MarketSurface.Parameters(6.1, .08, .03, 7, 0));
        assertEquals(.29320475842498983, noNoise.get(161).impliedVolatility(), 1e-13);
        assertThrows(IllegalArgumentException.class,
                () -> MarketSurface.generate(new MarketSurface.Parameters(5.4, .105, .05, 42, -1)));
    }
}
