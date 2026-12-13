package com.tradeswift.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StrategyObjectTest {
    @Test void builderSerializationTableAndValidationMatchPythonContract() {
        var strategy = StrategyObject.makeStrategy("s", "S", "M", "", Map.of("k", 1),
                List.of(LocalDate.parse("2025-01-02"), LocalDate.parse("2025-01-03"), LocalDate.parse("2025-01-06")),
                List.of(.01, -.02));
        assertEquals(2, strategy.returns().size()); // Python zip truncates to the shorter vector.
        assertEquals(Map.of("date", "2025-01-02", "return", .01), strategy.toMap().get("returns") instanceof List<?> rows
                ? rows.get(0) : Map.of());
        assertEquals(List.of(Map.of("date", "2025-01-02", "return", .01),
                        Map.of("date", "2025-01-03", "return", -.02)), strategy.toTable());
        assertFalse(((Map<?, ?>) ((List<?>) strategy.toMap().get("returns")).get(0)).containsKey("ret"));
        assertEquals("number", StrategyObject.jsonSchema().at("/$defs/ReturnPoint/properties/return/type").asText());
        assertTrue(StrategyObject.jsonSchema().path("additionalProperties").isBoolean()
                && !StrategyObject.jsonSchema().path("additionalProperties").asBoolean());
        assertThrows(IllegalArgumentException.class, () -> StrategyObject.makeStrategy("s", "S", "M", "", Map.of(),
                List.of(LocalDate.parse("2025-01-02"), LocalDate.parse("2025-01-03")), List.of(0.0, -1.0)));
        assertThrows(IllegalArgumentException.class, () -> StrategyObject.makeStrategy("s", "S", "M", "", Map.of(),
                List.of(LocalDate.parse("2025-01-02"), LocalDate.parse("2025-01-02")), List.of(0.0, .01)));
    }
}
