package mimir.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import mimir.config.MimirConfig;
import mimir.dsl.PolicyLoader;
import mimir.model.CropStage;
import mimir.model.SoilProfile;
import mimir.model.TelemetryRecord;
import mimir.model.ZoneState;

/**
 * The webhook adapter for an external proposer (e.g. an n8n workflow). No network:
 * a stub transport stands in for HTTP.
 *
 * Partitions of the reply: valid number / number as string / missing field / NaN /
 * not JSON / transport failure / DSL asked for fallback (webhook not called).
 */
class WebhookProposerTest {

    private static final DslProposer DSL = new DslProposer(
            PolicyLoader.load("RULE mad50 WHEN dryness >= 50 % THEN water TO full\n"
                    + "RULE f WHEN NOT moisture BETWEEN 0 AND 0.6 THEN failsafe PRIORITY 1").policy());

    private static DecisionInput input(double theta) {
        ZoneState z = new ZoneState("north", SoilProfile.LOAM, 120);
        for (int h = 0; h < 24; h++) {
            z.observe(new TelemetryRecord("north", h, theta, 0, 0.2, CropStage.FLOWERING));
        }
        return DecisionInput.from(z, 4, MimirConfig.defaults());
    }

    private static final class StubTransport implements WebhookProposer.Transport {
        String reply;
        String lastRequest;
        boolean fail;

        @Override
        public String post(String json) throws IOException {
            lastRequest = json;
            if (fail) {
                throw new IOException("connection refused");
            }
            return reply;
        }
    }

    @Test
    void validReplyBecomesTheAnchor() {
        StubTransport t = new StubTransport();
        t.reply = "{\"irrigation_mm\": 12.5, \"rationale\": \"flowering, dry\"}";
        Proposal p = new WebhookProposer(t, DSL).propose(input(0.2));
        assertEquals("webhook", p.source());
        assertEquals(Arrays.asList(12.5), p.anchorsMm());
        assertTrue(p.alerts().isEmpty());
    }

    @Test
    void requestCarriesStateAndDslSuggestion() {
        StubTransport t = new StubTransport();
        t.reply = "{\"irrigation_mm\": 1}";
        new WebhookProposer(t, DSL).propose(input(0.15));
        assertTrue(t.lastRequest.contains("\"zone\":\"north\""), t.lastRequest);
        assertTrue(t.lastRequest.contains("\"day\":4"), t.lastRequest);
        assertTrue(t.lastRequest.contains("\"dryness\":"), t.lastRequest);
        assertTrue(t.lastRequest.contains("\"stage\":\"flowering\""), t.lastRequest);
        assertTrue(t.lastRequest.contains("\"dsl_fired\":[\"mad50\"]"), t.lastRequest);
    }

    @Test
    void numberSentAsStringIsAccepted() {
        StubTransport t = new StubTransport();
        t.reply = "{\"irrigation_mm\":\"7\"}";
        assertEquals(Arrays.asList(7.0), new WebhookProposer(t, DSL).propose(input(0.2)).anchorsMm());
    }

    @Test
    void replyNestedAsEscapedStringIsAccepted() {
        StubTransport t = new StubTransport();
        t.reply = "{\"output\":\"{\\\"irrigation_mm\\\": 6.5, \\\"rationale\\\": \\\"dry\\\"}\"}";
        assertEquals(Arrays.asList(6.5), new WebhookProposer(t, DSL).propose(input(0.2)).anchorsMm());
    }

    @Test
    void negativeReplyIsPassedOnForTheGateToClamp() {
        StubTransport t = new StubTransport();
        t.reply = "{\"irrigation_mm\": -3}";
        assertEquals(Arrays.asList(-3.0), new WebhookProposer(t, DSL).propose(input(0.2)).anchorsMm());
    }

    @Test
    void malformedRepliesFallBackToTheDsl() {
        for (String bad : new String[] {"{\"rationale\":\"no number\"}", "{\"irrigation_mm\":\"NaN\"}", "not json", ""}) {
            StubTransport t = new StubTransport();
            t.reply = bad;
            Proposal p = new WebhookProposer(t, DSL).propose(input(0.15));
            assertEquals("dsl", p.source(), bad);
            assertTrue(p.alerts().get(0).startsWith("webhook"), bad);
        }
    }

    @Test
    void transportFailureFallsBackToTheDsl() {
        StubTransport t = new StubTransport();
        t.fail = true;
        Proposal p = new WebhookProposer(t, DSL).propose(input(0.15));
        assertEquals("dsl", p.source());
        assertEquals(Arrays.asList(180 - 90.0), p.anchorsMm());
    }

    @Test
    void dslFailsafeSkipsTheWebhook() {
        StubTransport t = new StubTransport();
        t.reply = "{\"irrigation_mm\": 50}";
        Proposal p = new WebhookProposer(t, DSL).propose(input(0.95));
        assertTrue(p.fallback());
        assertEquals(null, t.lastRequest);
    }
}
