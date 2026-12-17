package mimir.control;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import mimir.dsl.VariableCatalog;

/**
 * Proposer that asks an external service, such as an n8n workflow wrapping an
 * LLM, for the day's irrigation depth. This plays the paper's LLM "Farmer" role.
 *
 * Contract (see docs/WEBHOOK.md):
 *   request  POST application/json
 *            {"zone":"A","day":12,"state":{...every policy variable...},
 *             "dsl_fired":["Half dry, fill it up"],"dsl_anchors_mm":[45.0],"dsl_alerts":[]}
 *   response {"irrigation_mm": 12.5, "rationale": "..."}   (number or numeric string)
 *
 * Safety: the reply is only an anchor. The engine still verifies, selects and
 * gates it. On any failure (network, timeout, malformed or non-finite reply) the
 * DSL proposal is used with a "webhook ..." alert. If the DSL asks for the
 * fallback, the webhook is not called.
 */
public final class WebhookProposer implements Proposer {

    /** Sends one JSON request and returns the raw reply body. */
    public interface Transport {
        /**
         * @param json request body
         * @return reply body
         * @throws IOException on any transport failure
         */
        String post(String json) throws IOException;
    }

    /**
     * Finds irrigation_mm at top level, or inside a JSON string that the LLM
     * node returned (escaped quotes, e.g. {"output":"{\"irrigation_mm\": 6.5}"}).
     */
    private static final Pattern AMOUNT = Pattern.compile(
            "\\\\?\"irrigation_mm\\\\?\"\\s*:\\s*(?:\\\\?\")?\\s*(-?[0-9]+(?:\\.[0-9]+)?(?:[eE][-+]?[0-9]+)?)");

    private final Transport transport;
    private final DslProposer dsl;

    /**
     * @param transport how to reach the service, non-null and thread-safe
     * @param dsl local policy used for the request context and as the fallback, non-null
     */
    public WebhookProposer(Transport transport, DslProposer dsl) {
        if (transport == null || dsl == null) {
            throw new IllegalArgumentException("null argument");
        }
        this.transport = transport;
        this.dsl = dsl;
    }

    /**
     * Reads MIMIR_WEBHOOK_URL, MIMIR_WEBHOOK_TOKEN (optional bearer token) and
     * MIMIR_WEBHOOK_TIMEOUT_MS (optional, default 15000).
     *
     * @param dsl local policy
     * @return a webhook proposer if MIMIR_WEBHOOK_URL is set, otherwise dsl itself
     * @throws IllegalArgumentException if the URL or timeout is malformed
     */
    public static Proposer fromEnvironment(DslProposer dsl) {
        String url = System.getenv("MIMIR_WEBHOOK_URL");
        if (url == null || url.trim().isEmpty()) {
            return dsl;
        }
        String timeout = System.getenv("MIMIR_WEBHOOK_TIMEOUT_MS");
        int timeoutMs;
        try {
            timeoutMs = timeout == null || timeout.trim().isEmpty() ? 15000 : Integer.parseInt(timeout.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("MIMIR_WEBHOOK_TIMEOUT_MS must be a whole number of milliseconds", e);
        }
        return new WebhookProposer(new HttpTransport(url.trim(), System.getenv("MIMIR_WEBHOOK_TOKEN"), timeoutMs), dsl);
    }

    @Override
    public Proposal propose(DecisionInput input) {
        Proposal local = dsl.propose(input);
        if (local.fallback()) {
            return local;
        }
        String reply;
        try {
            reply = transport.post(request(input, local));
        } catch (IOException | RuntimeException e) {
            return local.withAlertFirst("webhook unavailable (" + e.getClass().getSimpleName() + "), used DSL");
        }
        Double amount = parseAmount(reply);
        if (amount == null) {
            return local.withAlertFirst("webhook reply had no finite irrigation_mm, used DSL");
        }
        return new Proposal("webhook", Collections.singletonList(amount), local.firedRules(), local.alerts(), false);
    }

    static Double parseAmount(String reply) {
        if (reply == null) {
            return null;
        }
        Matcher m = AMOUNT.matcher(reply);
        if (!m.find()) {
            return null;
        }
        double v = Double.parseDouble(m.group(1));
        return Double.isNaN(v) || Double.isInfinite(v) ? null : v;
    }

    /**
     * @param in decision input, non-null
     * @param local the DSL proposal for the same input, non-null
     * @return the JSON body sent to the webhook
     */
    public static String request(DecisionInput in, Proposal local) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"zone\":").append(quote(in.zoneId())).append(',');
        sb.append("\"day\":").append(in.day()).append(',');
        sb.append("\"state\":{");
        boolean first = true;
        for (Map.Entry<String, VariableCatalog.Info> e : VariableCatalog.all().entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append(quote(e.getKey())).append(':');
            if (e.getValue().kind() == VariableCatalog.Kind.CATEGORY) {
                sb.append(quote(in.context().category(e.getKey())));
            } else {
                sb.append(number(in.context().number(e.getKey())));
            }
        }
        sb.append("},");
        sb.append("\"dsl_fired\":").append(strings(local.firedRules())).append(',');
        sb.append("\"dsl_anchors_mm\":").append(numbers(local.anchorsMm())).append(',');
        sb.append("\"dsl_alerts\":").append(strings(local.alerts()));
        return sb.append('}').toString();
    }

    private static String number(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "null" : String.format(Locale.ROOT, "%.3f", v);
    }

    private static String numbers(List<Double> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            sb.append(i > 0 ? "," : "").append(number(values.get(i)));
        }
        return sb.append(']').toString();
    }

    private static String strings(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            sb.append(i > 0 ? "," : "").append(quote(values.get(i)));
        }
        return sb.append(']').toString();
    }

    private static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** HTTP POST transport using HttpURLConnection (Java 8), with timeouts. */
    public static final class HttpTransport implements Transport {
        private final URL url;
        private final String token;
        private final int timeoutMs;

        /**
         * @param url webhook URL, http or https
         * @param token optional bearer token sent as Authorization header, may be null; never logged
         * @param timeoutMs connect and read timeout, requires &gt; 0
         * @throws IllegalArgumentException if the URL is malformed or not http(s)
         */
        public HttpTransport(String url, String token, int timeoutMs) {
            try {
                this.url = new URL(url);
            } catch (IOException e) {
                throw new IllegalArgumentException("malformed webhook URL", e);
            }
            if (!this.url.getProtocol().startsWith("http") || timeoutMs <= 0) {
                throw new IllegalArgumentException("webhook URL must be http or https");
            }
            this.token = token;
            this.timeoutMs = timeoutMs;
        }

        @Override
        public String post(String json) throws IOException {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            try {
                c.setRequestMethod("POST");
                c.setConnectTimeout(timeoutMs);
                c.setReadTimeout(timeoutMs);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                if (token != null && !token.isEmpty()) {
                    c.setRequestProperty("Authorization", "Bearer " + token);
                }
                try (OutputStream out = c.getOutputStream()) {
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
                int status = c.getResponseCode();
                if (status < 200 || status >= 300) {
                    throw new IOException("webhook returned HTTP " + status);
                }
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[4096];
                    int n;
                    while ((n = in.read(chunk)) > 0 && buf.size() < 65536) {
                        buf.write(chunk, 0, n);
                    }
                    return new String(buf.toByteArray(), StandardCharsets.UTF_8);
                }
            } finally {
                c.disconnect();
            }
        }
    }
}
