package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FundRolesTest {
    @Test void identifiesConcentratedFeedersMastersAndDiversifiedFunds() {
        var positions = new LinkedHashMap<String, Map<String, Double>>();
        positions.put("A", new LinkedHashMap<>(Map.of("B", 90.0, "X", 10.0)));
        positions.put("B", new LinkedHashMap<>(Map.of("C", 95.0, "X", 5.0)));
        positions.put("D", new LinkedHashMap<>(Map.of("X", 60.0, "Y", 40.0)));
        positions.put("E", new LinkedHashMap<>(Map.of("X", -1.0)));
        var rows = FundRoles.buildRoleTable(Set.of("A", "B", "C", "D", "E", "F"), positions);
        var byCnpj = rows.stream().collect(java.util.stream.Collectors.toMap(FundRoles.Role::cnpj, row -> row));
        assertEquals("Feeder", byCnpj.get("A").label());
        assertEquals("Feeder+Master", byCnpj.get("B").label());
        assertEquals("Master", byCnpj.get("C").label());
        assertEquals("Principal (diversificado)", byCnpj.get("D").label());
        assertEquals("Principal (sem posicao em cotas)", byCnpj.get("E").label());
        assertEquals("Principal (sem posicao em cotas)", byCnpj.get("F").label());
        assertEquals(90.0, byCnpj.get("A").topPercentage());
        assertEquals(List.of("A", "B", "C", "D", "E", "F"), rows.stream().map(FundRoles.Role::cnpj).toList());
    }
}
