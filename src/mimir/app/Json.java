package mimir.app;

import java.util.List;
import java.util.Locale;

/** Writes the few JSON values the showcase page needs. Output only; the server never parses JSON. */
final class Json {

    private Json() {
    }

    /**
     * @param s text, non-null
     * @return s as a JSON string literal, with quotes, backslashes and control characters escaped
     */
    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /**
     * @param v any double
     * @return v with three decimals, or null for NaN and infinity, which JSON cannot hold
     */
    static String number(double v) {
        return Double.isNaN(v) || Double.isInfinite(v) ? "null" : String.format(Locale.ROOT, "%.3f", v);
    }

    /**
     * @param values strings, non-null
     * @return a JSON array of string literals
     */
    static String strings(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            sb.append(i > 0 ? "," : "").append(quote(values.get(i)));
        }
        return sb.append(']').toString();
    }
}
