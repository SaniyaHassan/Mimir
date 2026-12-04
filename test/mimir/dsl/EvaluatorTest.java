package mimir.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Black-box tests for each of the ten default rules, one boundary pair per rule
 * (just inside / just outside the condition), plus evaluator-wide behaviour.
 */
class EvaluatorTest {

    private static Policy policy;

    @BeforeAll
    static void load() throws IOException {
        policy = PolicyLoader.loadFile(Paths.get("policies", "default.mimir")).policy();
    }

    /** A healthy mid-season zone where no default rule fires. */
    private static EvalContext.Builder calm() {
        return EvalContext.builder()
                .number("soil", 150).number("moisture", 0.25).number("full", 180).number("wilting", 90)
                .number("demand", 4).number("forecast", 0).number("dryness", 33.3)
                .number("room", 30).number("used", 4).number("elapsed", 12)
                .category("stage", "growing");
    }

    private static Firing fired(EvalContext ctx, String rule) {
        for (Firing f : Evaluator.evaluate(policy, ctx)) {
            if (f.ruleName().equals(rule)) {
                return f;
            }
        }
        return null;
    }

    @Test
    void calmZoneFiresNothing() {
        assertEquals(0, Evaluator.evaluate(policy, calm().build()).size());
    }

    @Test
    void halfDryFiresAtFiftyPercentAndFillsToFull() {
        assertNull(fired(calm().number("dryness", 49.9).build(), "Half dry, fill it up"));
        Firing f = fired(calm().number("dryness", 50).number("soil", 135).build(), "Half dry, fill it up");
        assertEquals(Directive.Kind.IRRIGATE, f.directives().get(0).kind());
        assertEquals(45.0, f.directives().get(0).amountMm(), 1e-9);
    }

    @Test
    void dailyTopUpFiresAfterTwentyFourHoursWithWaterUsed() {
        assertNull(fired(calm().number("elapsed", 23).build(), "Daily top-up"));
        Firing f = fired(calm().number("elapsed", 24).number("used", 7.5).build(), "Daily top-up");
        assertEquals(7.5, f.directives().get(0).amountMm(), 1e-9);
    }

    @Test
    void wiltingGuardFiresAtWiltingPointPlusFive() {
        assertNull(fired(calm().number("soil", 95.1).build(), "Wilting guard"));
        Firing f = fired(calm().number("soil", 95).build(), "Wilting guard");
        assertEquals(1, f.priority());
        assertEquals(85.0, f.directives().get(0).amountMm(), 1e-9);
    }

    @Test
    void rainOnTheWayHoldsFromTenMillimetres() {
        assertNull(fired(calm().number("forecast", 9.9).build(), "Rain on the way"));
        assertEquals(Directive.Kind.SKIP, fired(calm().number("forecast", 10).build(), "Rain on the way").directives().get(0).kind());
    }

    @Test
    void alreadyFullHoldsAtNinetyPercentOfFull() {
        assertNull(fired(calm().number("soil", 161.9).build(), "Already full"));
        assertEquals(Directive.Kind.SKIP, fired(calm().number("soil", 162).build(), "Already full").directives().get(0).kind());
    }

    @Test
    void floodWarningHoldsAndWarnsAboveTwentyFive() {
        assertNull(fired(calm().number("forecast", 25).build(), "Flood warning"));
        List<Directive> d = fired(calm().number("forecast", 25.1).build(), "Flood warning").directives();
        assertEquals(Directive.Kind.SKIP, d.get(0).kind());
        assertEquals(Directive.Kind.ALERT, d.get(1).kind());
        assertEquals("runoff risk", d.get(1).message());
    }

    @Test
    void hotDayInBloomNeedsHighDemandAndFlowering() {
        assertNull(fired(calm().number("demand", 6).category("stage", "flowering").build(), "Hot day in bloom"));
        assertNull(fired(calm().number("demand", 7).category("stage", "ripening").build(), "Hot day in bloom"));
        Firing f = fired(calm().number("demand", 7).category("stage", "flowering").build(), "Hot day in bloom");
        assertEquals(9.0, f.directives().get(0).amountMm(), 1e-9);
    }

    @Test
    void youngPlantsGetFiveMillimetresFromThirtyPercent() {
        assertNull(fired(calm().category("stage", "seedling").number("dryness", 29.9).build(), "Young plants"));
        Firing f = fired(calm().category("stage", "seedling").number("dryness", 30).build(), "Young plants");
        assertEquals(5.0, f.directives().get(0).amountMm(), 1e-9);
    }

    @Test
    void endOfSeasonGivesHalfOfDemand() {
        assertNull(fired(calm().category("stage", "ripening").number("dryness", 39.9).build(), "End of season"));
        Firing f = fired(calm().category("stage", "ripening").number("dryness", 40).number("demand", 5).build(), "End of season");
        assertEquals(2.5, f.directives().get(0).amountMm(), 1e-9);
    }

    @Test
    void sensorCheckFiresOutsideInclusiveRange() {
        assertNull(fired(calm().number("moisture", 0).build(), "Sensor check"));
        assertNull(fired(calm().number("moisture", 0.6).build(), "Sensor check"));
        Firing high = fired(calm().number("moisture", 0.61).build(), "Sensor check");
        Firing low = fired(calm().number("moisture", -0.01).build(), "Sensor check");
        assertEquals(Directive.Kind.FALLBACK, high.directives().get(0).kind());
        assertEquals(Directive.Kind.ALERT, low.directives().get(1).kind());
    }

    @Test
    void firingsComeBackInRuleOrder() {
        List<Firing> all = Evaluator.evaluate(policy,
                calm().number("dryness", 60).number("elapsed", 30).number("forecast", 30).build());
        assertEquals("Half dry, fill it up", all.get(0).ruleName());
        assertEquals("Daily top-up", all.get(1).ruleName());
        assertEquals("Rain on the way", all.get(2).ruleName());
        assertEquals("Flood warning", all.get(3).ruleName());
    }

    @Test
    void divisionByZeroYieldsNoFiringInsteadOfCrashing() {
        Policy p = PolicyLoader.load("RULE r WHEN demand / wilting > 1 THEN hold").policy();
        assertEquals(0, Evaluator.evaluate(p, calm().number("wilting", 0).build()).size());
    }

    @Test
    void missingVariableIsRejected() {
        EvalContext ctx = EvalContext.builder().number("soil", 1).build();
        assertThrows(IllegalArgumentException.class, () -> Evaluator.evaluate(policy, ctx));
    }

    @Test
    void contextDoesNotExposeItsMaps() {
        EvalContext ctx = calm().build();
        assertTrue(ctx.toString().contains("soil"));
        assertThrows(IllegalArgumentException.class, () -> ctx.number("nope"));
    }
}
