package com.tradeswift.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class DailyOhlcTest {
    @Test void sortsTicksAndAggregatesOpenHighLowCloseByDate() {
        var bars = DailyOhlc.aggregate(List.of(
                new DailyOhlc.Tick("2024-01-02", "2024-01-02T15:00", 12.0, 14.0, 11.0, 13.0),
                new DailyOhlc.Tick("2024-01-01", "2024-01-01T10:00", 8.0, 10.0, 7.0, 9.0),
                new DailyOhlc.Tick("2024-01-01", "2024-01-01T09:00", 6.0, 11.0, 5.0, 8.0),
                new DailyOhlc.Tick("2024-01-01", "2024-01-01T11:00", 9.0, null, 6.0, null)));
        assertEquals(2, bars.size());
        assertEquals(new DailyOhlc.Bar("2024-01-01", 6.0, 11.0, 5.0, null), bars.get(0));
        assertEquals(new DailyOhlc.Bar("2024-01-02", 12.0, 14.0, 11.0, 13.0), bars.get(1));
    }
}
