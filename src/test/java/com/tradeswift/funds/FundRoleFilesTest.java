package com.tradeswift.funds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FundRoleFilesTest {
    @Test
    void handlesBothCdaSchemasAndPreservesOutputOnSchemaError(@TempDir Path temp) throws Exception {
        var fixtures = Path.of("tests/fixtures/cda_roles");
        var funds = fixtures.resolve("funds.csv");
        var output = temp.resolve("funds/role_corrigido.csv");
        FundRoleFiles.main(new String[]{funds.toString(), fixtures.toString(), output.toString()});
        assertEquals(-1L, Files.mismatch(fixtures.resolve("expected.csv"), output));
        Files.writeString(temp.resolve("cda_fi_BLC_2_bad.csv"), "CNPJ_FUNDO;TP_APLIC\n");
        assertThrows(IOException.class, () -> FundRoleFiles.classify(funds, temp, output));
        assertEquals(-1L, Files.mismatch(fixtures.resolve("expected.csv"), output));
    }
}
