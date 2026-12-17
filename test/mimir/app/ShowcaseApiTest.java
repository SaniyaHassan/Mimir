package mimir.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Tests for the JSON the showcase page receives.
 *
 * Partitions:
 *   quote: plain / quote and backslash / control character / unicode
 *   number: finite / NaN / infinite
 *   check: valid policy / broken rule / empty source
 *   simulate: defaults / bad settings / webhook asked for without a URL
 *   compare: built-in policies only / with the user's own policy
 */
class ShowcaseApiTest {

    private final ShowcaseApi api = new ShowcaseApi(Paths.get("policies"));

    @Test
    void quoteEscapesQuotesBackslashesAndControls() {
        assertEquals("\"plain\"", Json.quote("plain"));
        assertEquals("\"say \\\"hi\\\" \\\\ now\"", Json.quote("say \"hi\" \\ now"));
        assertEquals("\"a\\nb\\u0001\"", Json.quote("a\nb\u0001"));
        assertEquals("\"Mímir\"", Json.quote("Mímir"));
    }

    @Test
    void quoteKeepsRuleTitlesWithSpacesIntact() {
        assertEquals("\"Half dry, fill it up\"", Json.quote("Half dry, fill it up"));
    }

    @Test
    void numberUsesNullForNonFiniteValues() {
        assertEquals("1.500", Json.number(1.5));
        assertEquals("null", Json.number(Double.NaN));
        assertEquals("null", Json.number(Double.POSITIVE_INFINITY));
    }

    @Test
    void checkListsRulesOfAValidPolicy() {
        String json = api.check("RULE \"Half dry, fill it up\" WHEN dryness >= 50 % THEN water TO full");
        assertTrue(json.contains("\"rulesLoaded\":1"), json);
        assertTrue(json.contains("\"name\":\"Half dry, fill it up\""), json);
        assertTrue(json.contains("\"diagnostics\":[]"), json);
    }

    @Test
    void checkReportsLineAndColumnOfABrokenRuleAndKeepsTheGoodOne() {
        String json = api.check("RULE good WHEN dryness >= 50 % THEN water TO full\nRULE bad WHEN THEN hold\n");
        assertTrue(json.contains("\"rulesLoaded\":1"), json);
        assertTrue(json.contains("\"line\":2"), json);
        assertFalse(json.contains("\"diagnostics\":[]"), json);
    }

    @Test
    void checkOfEmptySourceLoadsNoRules() {
        assertTrue(api.check("").contains("\"rulesLoaded\":0"));
    }

    @Test
    void simulateReturnsZonesEventsAndBands() throws Exception {
        Map<String, String> p = new HashMap<>();
        p.put("days", "5");
        p.put("zones", "2");
        String json = api.simulate("RULE r WHEN dryness >= 50 % THEN water TO full", p);
        assertTrue(json.contains("\"id\":\"zone-1\""), json);
        assertTrue(json.contains("\"id\":\"zone-2\""), json);
        assertTrue(json.contains("\"fullMm\":180.000"), json);
        assertTrue(json.contains("\"wiltingMm\":90.000"), json);
        assertTrue(json.contains("\"day\":4"), json);
        assertFalse(json.contains("\"day\":5,"), json);
    }

    @Test
    void simulateIsDeterministicForTheSameSeed() throws Exception {
        Map<String, String> p = new HashMap<>();
        p.put("days", "10");
        p.put("seed", "7");
        String src = "RULE r WHEN dryness >= 50 % THEN water TO full";
        assertEquals(api.simulate(src, p), api.simulate(src, p));
    }

    @Test
    void simulateRejectsBadSettings() {
        String src = "RULE r WHEN dryness >= 50 % THEN water TO full";
        assertThrows(IllegalArgumentException.class, () -> api.simulate(src, Collections.singletonMap("days", "0")));
        assertThrows(IllegalArgumentException.class, () -> api.simulate(src, Collections.singletonMap("days", "abc")));
        assertThrows(IllegalArgumentException.class, () -> api.simulate(src, Collections.singletonMap("zones", "99")));
        assertThrows(IllegalArgumentException.class, () -> api.simulate(src, Collections.singletonMap("fault", "2")));
    }

    @Test
    void simulateRefusesWebhookWhenNoUrlIsConfigured() {
        String src = "RULE r WHEN dryness >= 50 % THEN water TO full";
        if (System.getenv("MIMIR_WEBHOOK_URL") == null) {
            assertThrows(IllegalArgumentException.class,
                    () -> api.simulate(src, Collections.singletonMap("webhook", "1")));
        }
    }

    @Test
    void policiesListsTheBundledFilesWithTheirSource() {
        String json = api.policies();
        assertTrue(json.contains("\"name\":\"default\""), json);
        assertTrue(json.contains("\"name\":\"half-dry\""), json);
        assertTrue(json.contains("Half dry, fill it up"), json);
    }

    @Test
    void compareRanksTheBuiltInPolicies() throws Exception {
        Map<String, String> p = new HashMap<>();
        p.put("days", "10");
        p.put("zones", "2");
        String json = api.compare(null, p);
        assertTrue(json.contains("\"name\":\"default\""), json);
        assertTrue(json.contains("\"name\":\"half-dry\""), json);
        assertTrue(json.contains("\"name\":\"daily-top-up\""), json);
        assertFalse(json.contains("\"name\":\"broken\""), json);
        assertFalse(json.contains("your policy"), json);
    }

    @Test
    void compareAddsTheUsersOwnPolicy() throws Exception {
        Map<String, String> p = new HashMap<>();
        p.put("days", "10");
        p.put("zones", "2");
        String json = api.compare("RULE r WHEN dryness >= 70 % THEN water TO full", p);
        assertTrue(json.contains("\"name\":\"your policy\""), json);
    }
}
