package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmBalanceCollectorPlanTest {
    @TempDir Path temp;

    @Test void appliesSmartDownloadDecisionsAndFullWindowOverride() throws Exception {
        var years = List.of(2019,2020,2021,2022,2023,2024,2025,2026);
        var docDir = Files.createDirectories(temp.resolve("DFP"));
        for (int year : List.of(2019,2020,2021,2022,2023,2024,2025)) {
            Files.writeString(docDir.resolve("dfp_cia_aberta_" + year + ".csv"), "index");
            if (year != 2024) Files.writeString(docDir.resolve("dfp_cia_aberta_BPA_con_" + year + ".csv"), "data");
        }
        Files.setLastModifiedTime(docDir.resolve("dfp_cia_aberta_2022.csv"), FileTime.from(Instant.parse("2024-01-02T00:00:00Z")));
        Files.setLastModifiedTime(docDir.resolve("dfp_cia_aberta_2023.csv"), FileTime.from(Instant.parse("2023-01-01T00:00:00Z")));
        Map<Integer,CvmBalanceCollectorPlan.RemoteMetadata> meta = new java.util.HashMap<>();
        meta.put(2019, new CvmBalanceCollectorPlan.RemoteMetadata(100L, null, "Wed, 01 Jan 2020 00:00:00 GMT"));
        meta.put(2020, new CvmBalanceCollectorPlan.RemoteMetadata(200L, null, "Wed, 01 Jan 2020 00:00:00 GMT"));
        meta.put(2021, null);
        meta.put(2022, new CvmBalanceCollectorPlan.RemoteMetadata(100L, null, "Mon, 01 Jan 2024 00:00:00 GMT"));
        meta.put(2023, new CvmBalanceCollectorPlan.RemoteMetadata(100L, null, "Mon, 01 Jan 2024 00:00:00 GMT"));
        meta.put(2024, new CvmBalanceCollectorPlan.RemoteMetadata(100L, null, "Mon, 01 Jan 2024 00:00:00 GMT"));
        meta.put(2025, new CvmBalanceCollectorPlan.RemoteMetadata(100L, null, "Wed, 01 Jan 2025 00:00:00 GMT"));
        Map<String,Map<Integer,Long>> manifest = Map.of("DFP", Map.of(2019,100L,2020,100L));
        var planned = CvmBalanceCollectorPlan.plan(List.of("DFP"), Map.of("DFP", years), temp,
                2019, 2026, List.of("BPA"), List.of("con"), Map.of("DFP",meta), manifest, 2026, 2, false);
        assertEquals(List.of("skip","changed","skip","adopt","changed","missing","refresh","new"),
                planned.stream().map(CvmBalanceCollectorPlan.PlanRow::decision).toList());
        assertFalse(planned.get(0).download());
        assertTrue(planned.get(7).download());
        var full = CvmBalanceCollectorPlan.plan(List.of("DFP"), Map.of("DFP", List.of(2024)), temp,
                2024, 2024, List.of("BPA"), List.of("con"), Map.of(), Map.of(), 2026, 2, true);
        assertEquals("full", full.getFirst().decision());
    }

    @Test void buildsCvmZipAndMemberNames() {
        assertEquals("https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/ITR/DADOS/itr_cia_aberta_2024.zip",
                CvmBalanceCollectorPlan.zipUrl("itr",2024));
        assertEquals(List.of("dfp_cia_aberta_2024.csv", "dfp_cia_aberta_BPA_con_2024.csv"),
                CvmBalanceCollectorPlan.expectedMembers("DFP",2024,List.of("BPA"),List.of("con")));
        assertTrue(CvmBalanceCollectorPlan.wantedMember("nested/dfp_cia_aberta_BPA_con_2024.csv","DFP",2024,List.of("BPA"),List.of("con")));
        assertFalse(CvmBalanceCollectorPlan.wantedMember("dfp_cia_aberta_BPP_ind_2024.csv","DFP",2024,List.of("BPA"),List.of("con")));
    }
}
