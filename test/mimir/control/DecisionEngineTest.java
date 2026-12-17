package mimir.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import mimir.config.MimirConfig;
import mimir.dsl.Policy;
import mimir.dsl.PolicyLoader;
import mimir.model.CropStage;
import mimir.model.SoilProfile;
import mimir.model.TelemetryRecord;
import mimir.model.ZoneState;

/**
 * Tests for the proposal, repair, selection and gate pipeline.
 *
 * Partitions:
 *   proposal tiers: no rule fires / one tier / two tiers (lower number wins) / fallback present
 *   anchor vs imax: anchor &lt;= imax / anchor &gt; imax / anchor negative / anchor NaN
 *   rollout outcome of anchor: clean / drainage / below wilting point
 *   imax: 0 (zone full) / positive
 */
class DecisionEngineTest {

    private static final MimirConfig CFG = MimirConfig.defaults();

    /** A zone observed for one day at a constant moisture with constant hourly ET and rain. */
    private static ZoneState zone(double theta, double etPerHour, double rainPerHour, CropStage stage) {
        // start from a physically possible level even when the readings are faulty
        double start = Math.min(theta, 0.3) * SoilProfile.LOAM.zRootMm();
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, start);
        for (int h = 0; h < 24; h++) {
            z.observe(new TelemetryRecord("A", h, theta, rainPerHour, etPerHour, stage));
        }
        return z;
    }

    private static Policy policy(String source) {
        return PolicyLoader.load(source).policy();
    }

    private static Proposer fixed(final double... anchors) {
        return new Proposer() {
            @Override
            public Proposal propose(DecisionInput input) {
                List<Double> list = new ArrayList<>();
                for (double a : anchors) {
                    list.add(a);
                }
                return new Proposal("test", list, Collections.<String>emptyList(), Collections.<String>emptyList(), false);
            }
        };
    }

    @Test
    void inputComputesDerivedVariables() {
        DecisionInput in = DecisionInput.from(zone(0.225, 0.2, 0, CropStage.FLOWERING), 1, CFG);
        assertEquals(135.0, in.storageMm(), 1e-9);
        assertEquals(45.0, in.imaxMm(), 1e-9);
        assertEquals(50.0, in.context().number("dryness"), 1e-9);
        assertEquals(4.8, in.context().number("demand"), 1e-9);
        assertEquals(0.0, in.context().number("forecast"), 1e-9);
        assertEquals("flowering", in.context().category("stage"));
        assertEquals(24, in.forecast().size());
    }

    @Test
    void persistenceForecastReducesImax() {
        DecisionInput in = DecisionInput.from(zone(0.225, 0.2, 0.5, CropStage.FLOWERING), 1, CFG);
        assertEquals(12.0, in.context().number("forecast"), 1e-9);
        assertTrue(in.imaxMm() < 45.0);
    }

    @Test
    void dslProposerUsesOnlyTheMostImportantTier() throws IOException {
        Policy p = PolicyLoader.loadFile(Paths.get("policies", "default.mimir")).policy();
        DecisionInput in = DecisionInput.from(zone(0.155, 0.2, 0, CropStage.RIPENING), 1, CFG);
        Proposal proposal = new DslProposer(p).propose(in);
        assertTrue(proposal.firedRules().containsAll(Arrays.asList("Half dry, fill it up", "Wilting guard", "End of season")));
        assertEquals(1, proposal.anchorsMm().size());
        assertEquals(180 - 93.0, proposal.anchorsMm().get(0), 1e-9);
        assertFalse(proposal.fallback());
    }

    @Test
    void dslProposerFailsafeWinsOverEverything() {
        Policy p = policy("RULE a WHEN soil > 0 mm THEN water 5 mm PRIORITY 1\n"
                + "RULE f WHEN NOT moisture BETWEEN 0 AND 0.6 THEN failsafe, warn \"sensor\" PRIORITY 5");
        DecisionInput in = DecisionInput.from(zone(0.9, 0.2, 0, CropStage.RIPENING), 1, CFG);
        Proposal proposal = new DslProposer(p).propose(in);
        assertTrue(proposal.fallback());
        assertTrue(proposal.anchorsMm().isEmpty());
        assertEquals(Arrays.asList("sensor"), proposal.alerts());
    }

    @Test
    void holdCountsAsAZeroAnchor() {
        Policy p = policy("RULE s WHEN soil > 0 mm THEN hold");
        Proposal proposal = new DslProposer(p).propose(DecisionInput.from(zone(0.2, 0.2, 0, CropStage.RIPENING), 1, CFG));
        assertEquals(Arrays.asList(0.0), proposal.anchorsMm());
    }

    @Test
    void decisionNeverExceedsImax() {
        for (double theta : new double[] {0.1, 0.15, 0.2, 0.25, 0.29, 0.3}) {
            DecisionInput in = DecisionInput.from(zone(theta, 0.25, 0, CropStage.FLOWERING), 1, CFG);
            Decision d = new DecisionEngine(fixed(500, -20, Double.NaN), CFG).decide(in);
            assertTrue(d.chosenMm() >= 0 && d.chosenMm() <= in.imaxMm() + 1e-9, "moisture " + theta + " chose " + d.chosenMm());
        }
    }

    @Test
    void fullZoneGetsNoWater() {
        DecisionInput in = DecisionInput.from(zone(0.3, 0.0, 0, CropStage.FLOWERING), 1, CFG);
        assertEquals(0.0, in.imaxMm(), 1e-9);
        assertEquals(0.0, new DecisionEngine(fixed(20), CFG).decide(in).chosenMm(), 1e-9);
    }

    @Test
    void reviseClampsAnAnchorAboveImaxInOneRound() {
        DecisionInput in = DecisionInput.from(zone(0.25, 0.1, 0, CropStage.FLOWERING), 1, CFG);
        DecisionEngine engine = new DecisionEngine(fixed(), CFG);
        List<Double> trace = new ArrayList<>();
        double revised = engine.revise(200, in, 3, trace);
        assertTrue(revised <= in.imaxMm());
        assertEquals(200.0, trace.get(0), 1e-9);
    }

    @Test
    void reviseStopsAfterTheRoundBudget() {
        DecisionInput in = DecisionInput.from(zone(0.12, 0.3, 0, CropStage.FLOWERING), 1, CFG);
        DecisionEngine engine = new DecisionEngine(fixed(), CFG);
        for (int rounds = 0; rounds <= 3; rounds++) {
            List<Double> trace = new ArrayList<>();
            engine.revise(0.5, in, rounds, trace);
            assertTrue(trace.size() <= rounds + 1, "rounds " + rounds + " trace " + trace);
        }
    }

    @Test
    void reviseAcceptsACleanAnchorImmediately() {
        DecisionInput in = DecisionInput.from(zone(0.25, 0.1, 0, CropStage.FLOWERING), 1, CFG);
        List<Double> trace = new ArrayList<>();
        assertEquals(2.0, new DecisionEngine(fixed(), CFG).revise(2, in, 3, trace), 1e-9);
        assertEquals(1, trace.size());
    }

    @Test
    void dryZoneWithoutAnchorsStillGetsWaterFromTheSearch() {
        DecisionInput in = DecisionInput.from(zone(0.16, 0.3, 0, CropStage.FLOWERING), 1, CFG);
        Decision d = new DecisionEngine(fixed(), CFG).decide(in);
        assertTrue(d.chosenMm() > 0);
        assertEquals(0, d.best().hoursBelowWp());
    }

    @Test
    void selectionPrefersFewerViolationsOverLowerCost() {
        DecisionInput in = DecisionInput.from(zone(0.152, 0.3, 0, CropStage.FLOWERING), 1, CFG);
        Decision d = new DecisionEngine(fixed(0), CFG).decide(in);
        assertEquals(0, d.best().violations());
        assertTrue(d.chosenMm() > 0);
    }

    @Test
    void decisionRecordsTheProposalAndCandidates() {
        DecisionInput in = DecisionInput.from(zone(0.2, 0.2, 0, CropStage.FLOWERING), 1, CFG);
        Decision d = new DecisionEngine(fixed(10), CFG).decide(in);
        assertEquals("test", d.proposal().source());
        assertTrue(d.candidateCount() >= 3);
        assertEquals(1, d.revisionTraces().size());
    }
}
