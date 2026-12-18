package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmFundRegistryCollectorTest {
    @TempDir Path temp;

    @Test void downloadsExactHistoricalMemberAndExtractsConsolidatedArchive() throws Exception {
        byte[] archive = zip(false);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/registry.zip", exchange -> {
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
            exchange.close();
        });
        server.start();
        try {
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/registry.zip");
            Path historyDir = temp.resolve("history");
            assertTrue(CvmFundRegistryCollector.downloadMember(uri, historyDir.resolve("cad_fi_hist_classe.csv"),
                    "cad_fi_hist_classe.csv", HttpClient.newHttpClient()));
            assertEquals("class history", Files.readString(historyDir.resolve("cad_fi_hist_classe.csv")));
            Path registryDir = temp.resolve("registry");
            assertTrue(CvmFundRegistryCollector.downloadAll(uri, registryDir, HttpClient.newHttpClient()));
            assertEquals("registry content", Files.readString(registryDir.resolve("nested/registro.csv")));
            assertTrue(Files.exists(registryDir.resolve("other.csv")));
        } finally { server.stop(0); }
    }

    @Test void rejectsZipSlipEntries() throws Exception {
        byte[] archive = zip(true);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/malicious.zip", exchange -> {
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
            exchange.close();
        });
        server.start();
        try {
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/malicious.zip");
            assertThrows(java.io.IOException.class, () -> CvmFundRegistryCollector.downloadAll(
                    uri, temp.resolve("out"), HttpClient.newHttpClient()));
            assertTrue(Files.notExists(temp.resolve("escape.csv")));
        } finally { server.stop(0); }
    }

    private static byte[] zip(boolean traversal) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            add(out, "cad_fi_hist_classe.csv", "class history");
            add(out, "nested/registro.csv", "registry content");
            add(out, "other.csv", "other");
            if (traversal) add(out, "../escape.csv", "escape");
        }
        return bytes.toByteArray();
    }
    private static void add(ZipOutputStream out, String name, String value) throws Exception {
        out.putNextEntry(new ZipEntry(name)); out.write(value.getBytes(StandardCharsets.UTF_8)); out.closeEntry();
    }
}
