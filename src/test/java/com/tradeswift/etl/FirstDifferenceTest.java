package com.tradeswift.etl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class FirstDifferenceTest {
    private static FirstDifference.Row row(String date, Double... values) {
        var data = new LinkedHashMap<String, Double>();
        data.put("a", values[0]);
        data.put("b", values[1]);
        return new FirstDifference.Row(date, data);
    }

    @Test void computesPerColumnDifferenceAndPreservesDateAndMissingValues() {
        var rows = List.of(row("d0", 4.0, 1.0), row("d1", 7.0, null), row("d2", null, 8.0));
        var actual = FirstDifference.calculate(rows, List.of("a", "b"));
        assertEquals(List.of("d0", "d1", "d2"), actual.stream().map(FirstDifference.Row::date).toList());
        assertNull(actual.get(0).values().get("a"));
        assertEquals(3.0, actual.get(1).values().get("a"));
        assertNull(actual.get(1).values().get("b"));
        assertNull(actual.get(2).values().get("a"));
        assertNull(actual.get(2).values().get("b"));
    }
}
