package com.tradeswift.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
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

    @Test
    void customGridAndSparsePivotMatchBothPythonTenorOrders() {
        var market = new MarketSurface.Parameters(5.4, .105, .05, 7, 15);
        var tenors = List.of(new MarketSurface.Tenor("1Y",1), new MarketSurface.Tenor("custom",.6),
                new MarketSurface.Tenor("1W",1./52), new MarketSurface.Tenor("3Y",3));
        var grid = new ArrayList<>(MarketSurface.generate(market, 3, tenors));
        assertEquals(12, grid.size());
        assertEquals(.1984827586544173, grid.get(11).impliedVolatility(), 1e-13);
        grid.set(8, new MarketSurface.Point("1W",1./52,0,.22,0,Double.NaN));
        grid.remove(6);
        grid.remove(4);
        grid.add(new MarketSurface.Point("1Y",1,0,-0.0,0,.2));
        var table = MarketSurface.surfacePivot(grid);
        assertEquals(List.of("custom","1W","1Y","3Y"), table.tenors());
        assertEquals(List.of(-.22,0.,.22), table.logMoneyness());
        assertEquals(Double.NaN, table.volatility().get(0).get(1));
        assertEquals(Double.NaN, table.volatility().get(1).get(0));
        assertEquals(Double.NaN, table.volatility().get(1).get(2));
        assertEquals(.11186394958530256, table.volatility().get(1).get(1), 1e-13);
        assertEquals(.17022405915313138, table.volatility().get(2).get(1), 1e-13);
        assertEquals(List.of("custom","3Y","1W","1Y"),
                MarketSurface.surfacePivot(grid, MarketSurface.optionsTenors()).tenors());
        assertEquals(0, MarketSurface.generate(market, 0).size());
        var single = MarketSurface.generateOptionsSurface(market, 1);
        assertEquals(8, single.size());
        assertEquals(-.22, single.getFirst().logMoneyness());
        assertThrows(IllegalArgumentException.class, () -> MarketSurface.generate(market, -1));
    }
}
