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
    @Test void jsonParserAppliesDefaultsAliasesAndRejectsExtraFields() {
        var parsed = StrategyObject.fromJson("""
                {"id":"s","name":"S","model":"M","params":{"k":"1.25"},
                 "returns":[{"date":1735776000,"ret":0.01},
                            {"date":"2025-01-03T00:00:00+23:00","return":-0.02}]}
                """);
        assertEquals("", parsed.description());
        assertEquals(Map.of("k", 1.25), parsed.params());
        assertEquals("2025-01-02", parsed.toMap().get("returns") instanceof List<?> rows
                ? ((Map<?, ?>) rows.get(0)).get("date") : null);
        assertThrows(IllegalArgumentException.class, () -> StrategyObject.fromJson("""
                {"id":"s","name":"S","model":"M","returns":[
                  {"date":"2025-01-02","return":0},{"date":"2025-01-03","return":0}],"extra":1}
                """));
        assertThrows(IllegalArgumentException.class, () -> StrategyObject.fromJson("""
                {"id":"s","name":"S","model":"M","returns":[
                  {"date":"2025-01-02T08:00:00Z","return":0},{"date":"2025-01-03","return":0}]}
                """));
    }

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
