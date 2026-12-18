package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import com.sun.net.httpserver.HttpServer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.net.http.HttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmBalanceCollectorArchiveTest {
    @TempDir Path temp;

    @Test void extractsOnlyRequestedMembersAtomicallyAndReportsIndexDiff() throws Exception {
        Path output = Files.createDirectories(temp.resolve("DFP"));
        Files.writeString(output.resolve("dfp_cia_aberta_2024.csv"),
                "CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA\n111;2023-12-31;1;Old Company\n", StandardCharsets.ISO_8859_1);
        Files.writeString(output.resolve("dfp_cia_aberta_BPP_ind_2024.csv"), "untouched");
        Path zip = temp.resolve("dfp.zip");
        Files.write(zip, archive());
        var entry = CvmBalanceCollectorArchive.extractWanted(zip, "DFP", 2024,
                java.util.List.of("BPA"), java.util.List.of("con"), output, 123L, "etag", "modified");
        assertNotNull(entry);
        assertEquals(java.util.List.of("dfp_cia_aberta_2024.csv", "dfp_cia_aberta_BPA_con_2024.csv"), entry.members());
        assertEquals("+1 documento(s) novo(s)/reapresentado(s), +1 empresa(s) nova(s): New Company", entry.diff());
        assertEquals("assets", Files.readString(output.resolve("dfp_cia_aberta_BPA_con_2024.csv")));
        assertEquals("untouched", Files.readString(output.resolve("dfp_cia_aberta_BPP_ind_2024.csv")));
        assertEquals(123L, entry.zipBytes());
        assertEquals("etag", entry.etag());
    }

    @Test void returnsNullWhenArchiveHasNoWantedMembers() throws Exception {
        Path zip = temp.resolve("empty-wanted.zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(zip))) {
            output.putNextEntry(new ZipEntry("dfp_cia_aberta_BPP_con_2024.csv")); output.write("x".getBytes(StandardCharsets.UTF_8)); output.closeEntry();
        }
        assertNull(CvmBalanceCollectorArchive.extractWanted(zip, "DFP", 2024,
                java.util.List.of("BPA"), java.util.List.of("con"), temp.resolve("out"), null, null, null));
    }

    @Test void downloadsAndRemovesTemporaryZip() throws Exception {
        byte[] bytes = archive();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/dfp.zip", exchange -> {
            exchange.getResponseHeaders().add("ETag", "\"abc\"");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            Path output = temp.resolve("download");
            var result = CvmBalanceCollectorArchive.downloadYear(
                    java.net.URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/dfp.zip"),
                    "DFP", 2024, java.util.List.of("BPA"), java.util.List.of("con"), output, HttpClient.newHttpClient());
            assertNotNull(result);
            assertEquals("\"abc\"", result.etag());
            assertEquals(bytes.length, result.zipBytes());
            assertEquals(false, Files.exists(output.resolve("dfp_cia_aberta_2024.zip.tmp")));
        } finally { server.stop(0); }
    }

    private static byte[] archive() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            add(out, "nested/dfp_cia_aberta_2024.csv", "CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA\n111;2023-12-31;1;Old Company\n222;2023-12-31;1;New Company\n");
            add(out, "dfp_cia_aberta_BPA_con_2024.csv", "assets");
            add(out, "dfp_cia_aberta_BPP_ind_2024.csv", "untouched");
        }
        return bytes.toByteArray();
    }
    private static void add(ZipOutputStream out, String name, String value) throws Exception {
        out.putNextEntry(new ZipEntry(name)); out.write(value.getBytes(StandardCharsets.ISO_8859_1)); out.closeEntry();
    }
}
