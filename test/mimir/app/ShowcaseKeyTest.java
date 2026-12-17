package mimir.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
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
 * Tests the shared-secret check that protects the API when it is reachable from the internet.
 *
 * Partitions:
 *   key: not configured / configured and right / configured and wrong / configured and missing
 *   path: API route / page
 *   bind address: loopback with no key / any address with no key / any address with a key
 */
class ShowcaseKeyTest {

    @TempDir
    Path pageDir;

    private ShowcaseServer server;

    @BeforeEach
    void start() throws IOException {
        Files.write(pageDir.resolve("index.html"), "<!DOCTYPE html><title>Mimir</title>".getBytes(StandardCharsets.UTF_8));
        server = new ShowcaseServer(new ShowcaseApi(Paths.get("policies")), pageDir, 0, "127.0.0.1", "s3cret-key");
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void apiRefusesARequestWithoutTheKey() throws IOException {
        assertEquals(401, status("/api/policies", null));
    }

    @Test
    void apiRefusesAWrongKey() throws IOException {
        assertEquals(401, status("/api/policies", "nope"));
        assertEquals(401, status("/api/policies", "s3cret-ke"));
        assertEquals(401, status("/api/policies", "S3CRET-KEY"));
    }

    @Test
    void apiAcceptsTheRightKey() throws IOException {
        assertEquals(200, status("/api/policies", "s3cret-key"));
    }

    @Test
    void thePageStaysOpenSoTheHealthCheckWorks() throws IOException {
        assertEquals(200, status("/", null));
    }

    @Test
    void aServerWithoutAKeyStillWorksOnLoopback() throws IOException {
        ShowcaseServer open = new ShowcaseServer(new ShowcaseApi(Paths.get("policies")), pageDir, 0);
        open.start();
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + open.port() + "/api/policies").openConnection();
            assertEquals(200, c.getResponseCode());
        } finally {
            open.stop();
        }
    }

    @Test
    void refusesToListenOnAnyAddressWithoutAKey() {
        ShowcaseApi api = new ShowcaseApi(Paths.get("policies"));
        assertThrows(IllegalArgumentException.class, () -> new ShowcaseServer(api, pageDir, 0, "0.0.0.0", null));
        assertThrows(IllegalArgumentException.class, () -> new ShowcaseServer(api, pageDir, 0, "0.0.0.0", ""));
    }

    @Test
    void anyAddressIsAllowedWhenAKeyIsSet() throws IOException {
        ShowcaseServer open = new ShowcaseServer(new ShowcaseApi(Paths.get("policies")), pageDir, 0, "0.0.0.0", "k");
        open.start();
        open.stop();
    }

    private int status(String path, String key) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + server.port() + path).openConnection();
        if (key != null) {
            c.setRequestProperty("X-Mimir-Key", key);
        }
        return c.getResponseCode();
    }
}
