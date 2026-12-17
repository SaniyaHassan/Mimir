package mimir.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Local web server for the showcase page. It listens on the loopback address only,
 * takes policy text as the request body and settings as query parameters, and refuses
 * requests that come from another website.
 */
public final class ShowcaseServer {

    /** Largest request body accepted, in bytes. */
    static final int MAX_BODY = 64 * 1024;

    private final ShowcaseApi api;
    private final Path pageDir;
    private final byte[] key;
    private final HttpServer http;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    /**
     * Loopback only, no key: for use on one's own computer.
     *
     * @param api the JSON producer, non-null
     * @param pageDir folder that holds index.html, non-null
     * @param port port to listen on, 0 for any free port
     * @throws IOException if the port cannot be opened
     */
    public ShowcaseServer(ShowcaseApi api, Path pageDir, int port) throws IOException {
        this(api, pageDir, port, "127.0.0.1", null);
    }

    /**
     * @param api the JSON producer, non-null
     * @param pageDir folder that holds index.html, non-null
     * @param port port to listen on, 0 for any free port
     * @param bindAddress address to listen on, non-null; anything but loopback needs a key
     * @param apiKey secret that every /api request must send as X-Mimir-Key, or null for none
     * @throws IOException if the port cannot be opened
     * @throws IllegalArgumentException if bindAddress is not loopback and no key is given
     */
    public ShowcaseServer(ShowcaseApi api, Path pageDir, int port, String bindAddress, String apiKey) throws IOException {
        if (api == null || pageDir == null || bindAddress == null || port < 0 || port > 65535) {
            throw new IllegalArgumentException("invalid server arguments");
        }
        InetAddress address = InetAddress.getByName(bindAddress);
        boolean hasKey = apiKey != null && !apiKey.isEmpty();
        if (!address.isLoopbackAddress() && !hasKey) {
            throw new IllegalArgumentException("listening beyond this computer needs MIMIR_API_KEY");
        }
        this.api = api;
        this.pageDir = pageDir;
        this.key = hasKey ? apiKey.getBytes(StandardCharsets.UTF_8) : null;
        this.http = HttpServer.create(new InetSocketAddress(address, port), 0);
        this.http.setExecutor(pool);
        this.http.createContext("/", this::route);
    }

    /** Starts accepting requests. */
    public void start() {
        http.start();
    }

    /** Stops the server and its worker threads. */
    public void stop() {
        http.stop(0);
        pool.shutdownNow();
    }

    /**
     * @return the port actually bound
     */
    public int port() {
        return http.getAddress().getPort();
    }

    private void route(HttpExchange ex) throws IOException {
        try {
            if (!originAllowed(ex)) {
                send(ex, 403, "application/json", error("requests from other sites are refused"));
                return;
            }
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if (path.startsWith("/api/") && !keyAllowed(ex)) {
                send(ex, 401, "application/json", error("missing or wrong key"));
                return;
            }
            switch (path) {
                case "/":
                    if (!"GET".equals(method)) {
                        send(ex, 405, "application/json", error("use GET"));
                        return;
                    }
                    send(ex, 200, "text/html; charset=utf-8",
                            new String(Files.readAllBytes(pageDir.resolve("index.html")), StandardCharsets.UTF_8));
                    return;
                case "/api/policies":
                    if (!"GET".equals(method)) {
                        send(ex, 405, "application/json", error("use GET"));
                        return;
                    }
                    send(ex, 200, "application/json", api.policies());
                    return;
                case "/api/check":
                case "/api/simulate":
                case "/api/compare":
                    if (!"POST".equals(method)) {
                        send(ex, 405, "application/json", error("use POST"));
                        return;
                    }
                    post(ex, path);
                    return;
                default:
                    send(ex, 404, "application/json", error("not found"));
            }
        } catch (IllegalArgumentException e) {
            send(ex, 400, "application/json", error(e.getMessage()));
        } catch (IOException | InterruptedException | ExecutionException | RuntimeException e) {
            send(ex, 500, "application/json", error("the server could not finish the request"));
        }
    }

    private void post(HttpExchange ex, String path) throws IOException, InterruptedException, ExecutionException {
        String body = readBody(ex.getRequestBody());
        if (body == null) {
            send(ex, 413, "application/json", error("the policy is larger than " + MAX_BODY + " bytes"));
            return;
        }
        Map<String, String> params = query(ex.getRequestURI().getRawQuery());
        String json;
        switch (path) {
            case "/api/check":
                json = api.check(body);
                break;
            case "/api/simulate":
                json = api.simulate(body, params);
                break;
            default:
                json = api.compare(body, params);
        }
        send(ex, 200, "application/json", json);
    }

    /** Compares in constant time so the secret cannot be guessed from response timing. */
    private boolean keyAllowed(HttpExchange ex) {
        if (key == null) {
            return true;
        }
        String sent = ex.getRequestHeaders().getFirst("X-Mimir-Key");
        return sent != null && MessageDigest.isEqual(key, sent.getBytes(StandardCharsets.UTF_8));
    }

    /** A page on another site can still reach 127.0.0.1, so a foreign Origin is refused. */
    private boolean originAllowed(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (origin == null) {
            return true;
        }
        int p = port();
        if (key != null) {
            return false;
        }
        return origin.equals("http://127.0.0.1:" + p) || origin.equals("http://localhost:" + p);
    }

    private static String readBody(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) {
            if (buf.size() + n > MAX_BODY) {
                return null;
            }
            buf.write(chunk, 0, n);
        }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Map<String, String> query(String raw) throws IOException {
        Map<String, String> out = new HashMap<>();
        if (raw == null) {
            return out;
        }
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                out.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            }
        }
        return out;
    }

    private static String error(String message) {
        return "{\"error\":" + Json.quote(message == null ? "bad request" : message) + "}";
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
