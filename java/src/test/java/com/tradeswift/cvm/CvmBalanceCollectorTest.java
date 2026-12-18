package com.tradeswift.cvm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CvmBalanceCollectorTest {
    @TempDir Path temp;

    @Test void discoversPlansDownloadsAndPersistsManifest() throws Exception {
        byte[] zip = archive();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/DFP/DADOS/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/")) {
                byte[] listing = "<a href=\"dfp_cia_aberta_2023.zip\">zip</a>".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, listing.length); exchange.getResponseBody().write(listing);
            } else if (exchange.getRequestMethod().equals("HEAD")) {
                exchange.getResponseHeaders().add("Content-Length", Integer.toString(zip.length));
                exchange.getResponseHeaders().add("ETag", "\"v1\""); exchange.getResponseHeaders().add("Last-Modified", "Wed, 21 Oct 2015 07:28:00 GMT");
                exchange.sendResponseHeaders(200, -1);
            } else { exchange.getResponseHeaders().add("ETag", "\"v1\""); exchange.getResponseHeaders().add("Last-Modified", "Wed, 21 Oct 2015 07:28:00 GMT"); exchange.sendResponseHeaders(200, zip.length); exchange.getResponseBody().write(zip); }
            exchange.close();
        });
        server.start();
        try {
            URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            var run = CvmBalanceCollector.run(List.of("DFP"), base, temp, 2023, 2023,
                    List.of("BPA"), List.of("con"), 2025, 2, false, false, java.net.http.HttpClient.newHttpClient());
            assertEquals(1, run.downloaded());
            assertEquals("new", run.plan().getFirst().decision());
            assertTrue(Files.exists(temp.resolve("DFP/dfp_cia_aberta_2023.csv")));
            String manifest = Files.readString(temp.resolve("_manifest.json"));
            assertTrue(manifest.contains("\"zip_bytes\""));
            assertTrue(manifest.contains("\"etag\""));
        } finally { server.stop(0); }
    }

    private static byte[] archive() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            add(out, "dfp_cia_aberta_2023.csv", "CNPJ_CIA;DT_REFER;VERSAO;DENOM_CIA\n111;2023-12-31;1;Example\n");
            add(out, "dfp_cia_aberta_BPA_con_2023.csv", "asset");
        }
        return bytes.toByteArray();
    }
    private static void add(ZipOutputStream out, String name, String value) throws Exception {
        out.putNextEntry(new ZipEntry(name)); out.write(value.getBytes(StandardCharsets.ISO_8859_1)); out.closeEntry();
    }
}
