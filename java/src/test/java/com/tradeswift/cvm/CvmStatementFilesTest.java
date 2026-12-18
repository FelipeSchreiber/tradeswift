package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmStatementFilesTest {
    @TempDir Path temp;

    @Test void readsLatin1SemicolonCvmCsvAndWritesProcessedFiles() throws Exception {
        Path dfp = Files.createDirectories(temp.resolve("DFP"));
        String header = "CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA;CD_CVM;ESCALA_MOEDA;ORDEM_EXERC;DT_FIM_EXERC;CD_CONTA;DS_CONTA;VL_CONTA;ST_CONTA_FIXA\n";
        String row = "123;2024-04-01;1;Companhia Árvore;42;MIL;ÚLTIMO;2024-03-31;1.01;Ativo circulante;2;S\n";
        Files.write(dfp.resolve("dfp_cia_aberta_BPA_con_2024.csv"), (header + row).getBytes(StandardCharsets.ISO_8859_1));
        var series = CvmStatementFiles.loadBalanceSheets(temp);
        assertEquals(1, series.size());
        assertEquals("Companhia Árvore", series.getFirst().companyName());
        assertEquals(2_000.0, series.getFirst().value());
        Path output = temp.resolve("processed");
        CvmStatementFiles.writeBalanceSheets(output, series);
        assertTrue(Files.readString(output.resolve("bp_timeseries.csv")).contains("Companhia Árvore"));
        assertTrue(Files.exists(output.resolve("bp_companies.csv")));
    }

    @Test void cliEntrypointsWriteBothProcessorOutputs() throws Exception {
        Path dfp = Files.createDirectories(temp.resolve("DFP"));
        String balanceHeader = "CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA;CD_CVM;ESCALA_MOEDA;ORDEM_EXERC;DT_FIM_EXERC;CD_CONTA;DS_CONTA;VL_CONTA;ST_CONTA_FIXA\n";
        String balanceRow = "123;2024-04-01;1;Company;42;UNIDADE;ÚLTIMO;2024-03-31;1.01;Ativo circulante;2;S\n";
        String incomeHeader = "CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA;CD_CVM;ESCALA_MOEDA;ORDEM_EXERC;DT_INI_EXERC;DT_FIM_EXERC;CD_CONTA;DS_CONTA;VL_CONTA\n";
        String incomeRow = "123;2024-04-01;1;Company;42;UNIDADE;ÚLTIMO;2024-01-01;2024-03-31;3.01;Receita de venda;2\n";
        Files.write(dfp.resolve("dfp_cia_aberta_BPA_con_2024.csv"), (balanceHeader + balanceRow).getBytes(StandardCharsets.ISO_8859_1));
        Files.write(dfp.resolve("dfp_cia_aberta_DRE_con_2024.csv"), (incomeHeader + incomeRow).getBytes(StandardCharsets.ISO_8859_1));
        Path output = temp.resolve("processed");
        CvmStatementProcessorCli.balance(new String[]{temp.toString(), output.toString()});
        CvmStatementProcessorCli.income(new String[]{temp.toString(), output.toString()});
        assertTrue(Files.exists(output.resolve("bp_timeseries.csv")));
        assertTrue(Files.exists(output.resolve("dre_timeseries.csv")));
    }
}
