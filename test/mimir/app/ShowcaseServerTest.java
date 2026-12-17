package mimir.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the HTTP layer of the showcase over a real loopback socket.
 *
 * Partitions:
 *   route: page / policies / check / simulate / compare / unknown path / wrong method
 *   request: normal / bad setting / foreign Origin / oversized body
 */
class ShowcaseServerTest {

    @TempDir
    Path pageDir;

    private ShowcaseServer server;
    private String base;

    @BeforeEach
    void start() throws IOException {
        Files.write(pageDir.resolve("index.html"), "<!DOCTYPE html><title>Mimir</title>".getBytes(StandardCharsets.UTF_8));
        server = new ShowcaseServer(new ShowcaseApi(Paths.get("policies")), pageDir, 0);
        server.start();
        base = "http://127.0.0.1:" + server.port();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void servesThePage() throws IOException {
        Reply r = call("GET", "/", null, null);
        assertEquals(200, r.status);
        assertTrue(r.body.contains("<title>Mimir</title>"));
    }

    @Test
    void listsPolicies() throws IOException {
        Reply r = call("GET", "/api/policies", null, null);
        assertEquals(200, r.status);
        assertTrue(r.body.contains("\"name\":\"default\""));
    }

    @Test
    void checksAPolicyPostedAsPlainText() throws IOException {
        Reply r = call("POST", "/api/check", "RULE r WHEN dryness >= 50 % THEN water TO full", null);
        assertEquals(200, r.status);
        assertTrue(r.body.contains("\"rulesLoaded\":1"));
    }

    @Test
    void simulatesWithQuerySettings() throws IOException {
        Reply r = call("POST", "/api/simulate?days=3&zones=2", "RULE r WHEN dryness >= 50 % THEN water TO full", null);
        assertEquals(200, r.status);
        assertTrue(r.body.contains("\"id\":\"zone-2\""));
    }

    @Test
    void comparesPolicies() throws IOException {
        Reply r = call("POST", "/api/compare?days=5&zones=1", "", null);
        assertEquals(200, r.status);
        assertTrue(r.body.contains("\"name\":\"daily-top-up\""));
    }

    @Test
    void badSettingIsA400WithAMessage() throws IOException {
        Reply r = call("POST", "/api/simulate?days=0", "RULE r WHEN dryness >= 50 % THEN hold", null);
        assertEquals(400, r.status);
        assertTrue(r.body.contains("\"error\""));
    }

    @Test
    void unknownPathIs404AndWrongMethodIs405() throws IOException {
        assertEquals(404, call("GET", "/nope", null, null).status);
        assertEquals(405, call("GET", "/api/check", null, null).status);
        assertEquals(405, call("POST", "/api/policies", "x", null).status);
    }

    @Test
    void refusesARequestFromAnotherSite() throws IOException {
        assertEquals(403, rawPostStatus("https://evil.example"));
    }

    @Test
    void acceptsTheOwnOrigin() throws IOException {
        assertEquals(200, rawPostStatus(base));
    }

    @Test
    void refusesAnOversizedBody() throws IOException {
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 70_000; i++) {
            big.append('x');
        }
        assertEquals(413, call("POST", "/api/check", big.toString(), null).status);
    }

    /** HttpURLConnection will not send an Origin header, so this speaks HTTP on a plain socket. */
    private int rawPostStatus(String origin) throws IOException {
        String body = "RULE r WHEN dryness >= 50 % THEN hold";
        try (java.net.Socket socket = new java.net.Socket("127.0.0.1", server.port())) {
            socket.setSoTimeout(10000);
            String request = "POST /api/check HTTP/1.1\r\nHost: 127.0.0.1\r\nOrigin: " + origin
                    + "\r\nContent-Type: text/plain\r\nConnection: close\r\nContent-Length: " + body.length()
                    + "\r\n\r\n" + body;
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            java.io.BufferedReader in = new java.io.BufferedReader(
                    new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            return Integer.parseInt(in.readLine().split(" ")[1]);
        }
    }

    private static final class Reply {
        final int status;
        final String body;

        Reply(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private Reply call(String method, String path, String body, String origin) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(5000);
        c.setReadTimeout(30000);
        if (origin != null) {
            c.setRequestProperty("Origin", origin);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            try (OutputStream out = c.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // the server may answer 413 before it has read the whole body
            }
        }
        int status = c.getResponseCode();
        InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        if (in != null) {
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) > 0) {
                buf.write(chunk, 0, n);
            }
            in.close();
        }
        return new Reply(status, new String(buf.toByteArray(), StandardCharsets.UTF_8));
    }
}
