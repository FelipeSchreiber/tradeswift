package com.tradeswift.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class DailyReturnsTest {
    @Test void matchesClosePctChangeForwardFillAndDropsOnlyNanReturns() {
        var prices = List.of(
                new DailyReturns.PricePoint("d0", 100.0),
                new DailyReturns.PricePoint("d1", 110.0),
                new DailyReturns.PricePoint("d2", null),
                new DailyReturns.PricePoint("d3", 121.0),
                new DailyReturns.PricePoint("d4", 110.0));
        var actual = DailyReturns.calculate(prices);
        assertEquals(4, actual.size());
        assertEquals(List.of("d1", "d2", "d3", "d4"), actual.stream().map(DailyReturns.ReturnPoint::date).toList());
        assertEquals(.1, actual.get(0).value(), 1e-12);
        assertEquals(0, actual.get(1).value(), 1e-12);
        assertEquals(.1, actual.get(2).value(), 1e-12);
        assertEquals(110.0 / 121.0 - 1, actual.get(3).value(), 1e-12);
    }
}
