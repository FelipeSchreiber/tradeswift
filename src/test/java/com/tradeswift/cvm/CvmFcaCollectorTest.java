package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmFcaCollectorTest {
    @TempDir Path temp;

    @Test void downloadsOnlyTheTwoYearSpecificFcaFiles() throws Exception {
        var names = CvmFcaCollector.wantedMembers(2024);
        byte[] archive = zip(names.get(0), names.get(1), "fca_cia_aberta_geral_2023.csv");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/fca.zip", exchange -> {
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
            exchange.close();
        });
        server.start();
        try {
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/fca.zip");
            var written = CvmFcaCollector.downloadYear(uri, 2024, temp, HttpClient.newHttpClient());
            assertEquals(names, written);
            assertEquals("wanted one", Files.readString(temp.resolve(names.get(0))));
            assertEquals("wanted two", Files.readString(temp.resolve(names.get(1))));
            assertFalse(Files.exists(temp.resolve("fca_cia_aberta_geral_2023.csv")));
            assertEquals("https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/FCA/DADOS/fca_cia_aberta_2024.zip",
                    CvmFcaCollector.archiveUri(2024).toString());
        } finally { server.stop(0); }
    }

    private static byte[] zip(String a, String b, String other) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            add(out, "nested/" + a, "wanted one"); add(out, b, "wanted two"); add(out, other, "other");
        }
        return bytes.toByteArray();
    }
    private static void add(ZipOutputStream out, String name, String body) throws Exception {
        out.putNextEntry(new ZipEntry(name)); out.write(body.getBytes(StandardCharsets.UTF_8)); out.closeEntry();
    }
}
