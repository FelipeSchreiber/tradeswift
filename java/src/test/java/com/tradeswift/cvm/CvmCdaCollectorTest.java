package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmCdaCollectorTest {
    @TempDir Path temp;

    @Test void plansAnnualAndMonthlyArchivesAndDownloadsOnlyFirstMatchingBlock() throws Exception {
        var plan = CvmCdaCollector.plan(temp, YearMonth.of(2023, 2));
        assertEquals(20, plan.size());
        assertEquals("cda_fi_BLC_2_2005.csv", plan.getFirst().destination().getFileName().toString());
        assertTrue(plan.getLast().uri().toString().endsWith("cda_fi_202302.zip"));

        byte[] archive = zip(List.of("ignore.csv", "2024/cda_BLC_2_first.csv", "BLC_2_second.csv"),
                List.of("ignored", "first block", "second block"));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/archive.zip", exchange -> {
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
            exchange.close();
        });
        server.start();
        try {
            Path output = temp.resolve("cda_fi_BLC_2_test.csv");
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/archive.zip");
            assertTrue(CvmCdaCollector.downloadAndExtract(uri, output, HttpClient.newHttpClient()));
            assertEquals("first block", Files.readString(output));
            assertTrue(CvmCdaCollector.downloadAndExtract(URI.create("http://127.0.0.1:1/unused"), output,
                    HttpClient.newHttpClient()));
            assertFalse(Files.exists(output.resolveSibling(output.getFileName() + ".zip.tmp")));
        } finally { server.stop(0); }
    }

    @Test void returnsFalseForSuccessfulZipWithoutRequestedBlock() throws Exception {
        Path archivePath = temp.resolve("without-block.zip");
        Files.write(archivePath, zip(List.of("other.csv"), List.of("data")));
        assertFalse(CvmCdaCollector.extractMember(archivePath, "BLC_2", temp.resolve("out.csv")));
        assertFalse(Files.exists(temp.resolve("out.csv")));
    }

    private static byte[] zip(List<String> names, List<String> contents) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < names.size(); i++) {
                zip.putNextEntry(new ZipEntry(names.get(i)));
                zip.write(contents.get(i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
