package mimir.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Tests for parsing, AST construction, error recovery and semantic checks.
 *
 * Partitions:
 *   source: empty / only comments / valid rules / syntax error / lexer error / semantic error
 *   error position: first rule / middle rule / last rule
 *   condition shape: compare / between / category / NOT / AND / OR / grouped / mixed precedence
 *   expression shape: quantity with and without unit / variable / arithmetic / negation
 *   rule name: plain word / quoted title / empty title
 *   priority: absent (default) / 1 / 10 / out of range / fractional
 *   action checks: water amount in mm / in another unit; warn text present / empty
 *   diagnostic position: points at the offending token, not the start of the line
 */
class PolicyLoaderTest {

    private static Rule only(String source) {
        LoadResult result = PolicyLoader.load(source);
        assertFalse(result.hasErrors(), "unexpected diagnostics: " + result.diagnostics());
        assertEquals(1, result.policy().size());
        return result.policy().rules().get(0);
    }

    private static String cond(String condition) {
        return only("RULE r WHEN " + condition + " THEN hold").condition().toString();
    }

    @Test
    void defaultPolicyLoadsTenRulesWithoutDiagnostics() throws IOException {
        LoadResult result = PolicyLoader.loadFile(Paths.get("policies", "default.mimir"));
        assertEquals(new ArrayList<Diagnostic>(), result.diagnostics());
        assertEquals(10, result.policy().size());
        assertEquals("Half dry, fill it up", result.policy().rules().get(0).name());
        assertEquals("Sensor check", result.policy().rules().get(9).name());
    }

    @Test
    void emptySourceGivesEmptyPolicy() {
        LoadResult result = PolicyLoader.load("");
        assertFalse(result.hasErrors());
        assertEquals(0, result.policy().size());
    }

    @Test
    void commentsAndBlankLinesAreIgnored() {
        LoadResult result = PolicyLoader.load("# header\n\n   # another\nRULE a WHEN demand > 1 mm THEN hold # trailing\n");
        assertFalse(result.hasErrors());
        assertEquals(1, result.policy().size());
    }

    @Test
    void priorityDefaultsToTenAndCanBeSet() {
        LoadResult result = PolicyLoader.load(
                "RULE a WHEN demand > 1 mm THEN hold\nRULE b WHEN demand > 1 mm THEN hold PRIORITY 1");
        assertEquals(Rule.DEFAULT_PRIORITY, result.policy().rule("a").priority());
        assertEquals(1, result.policy().rule("b").priority());
    }

    @Test
    void actionsAreKeptInOrder() {
        Rule rule = only("RULE r WHEN forecast > 25 mm THEN hold, warn \"runoff risk\"");
        assertEquals("[hold, warn \"runoff risk\"]", rule.actions().toString());
    }

    @Test
    void waterToAndWaterAmountBuildDifferentActions() {
        assertEquals("[water TO full]", only("RULE r WHEN demand > 1 mm THEN water TO full").actions().toString());
        assertEquals("[water (+ demand 2mm)]", only("RULE r WHEN demand > 1 mm THEN water demand + 2 mm").actions().toString());
    }

    @Test
    void percentQuantityKeepsItsValue() {
        assertEquals("(>= dryness 50%)", cond("dryness >= 50 %"));
    }

    @Test
    void multiplicationBindsTighterThanAddition() {
        assertEquals("(> (+ demand (* 2 3)) 1)", cond("demand + 2 * 3 > 1"));
    }

    @Test
    void parenthesesOverridePrecedence() {
        assertEquals("(> (* (+ demand 2) 3) 1)", cond("(demand + 2) * 3 > 1"));
    }

    @Test
    void unaryMinusIsSupported() {
        assertEquals("(> demand (- 1))", cond("demand > -1"));
    }

    @Test
    void betweenConsumesItsOwnAnd() {
        assertEquals("(and (between moisture 0 0.6) (> soil 3mm))",
                cond("moisture BETWEEN 0 AND 0.6 AND soil > 3 mm"));
    }

    @Test
    void notAppliesToWholeBetween() {
        assertEquals("(not (between moisture 0 0.6))", cond("NOT moisture BETWEEN 0 AND 0.6"));
    }

    @Test
    void andBindsTighterThanOr() {
        assertEquals("(or (> demand 1mm) (and (> demand 2mm) (> demand 3mm)))",
                cond("demand > 1 mm OR demand > 2 mm AND demand > 3 mm"));
    }

    @Test
    void groupedConditionOverridesPrecedence() {
        assertEquals("(and (or (> demand 1mm) (> demand 2mm)) (> demand 3mm))",
                cond("(demand > 1 mm OR demand > 2 mm) AND demand > 3 mm"));
    }

    @Test
    void categoryTestIsSupported() {
        assertEquals("(and (> demand 6mm) (= stage flowering))", cond("demand > 6 mm AND stage = flowering"));
    }

    @Test
    void brokenRuleInTheMiddleIsSkippedAndOthersLoad() {
        LoadResult result = PolicyLoader.load(
                "RULE first WHEN demand > 1 mm THEN hold\n"
                + "RULE broken WHEN soil >> 3 mm THEN hold\n"
                + "RULE last WHEN demand > 2 mm THEN hold\n");
        assertTrue(result.hasErrors());
        assertEquals(2, result.policy().size());
        assertEquals("first", result.policy().rules().get(0).name());
        assertEquals("last", result.policy().rules().get(1).name());
        Diagnostic first = result.diagnostics().get(0);
        assertEquals(Diagnostic.Kind.SYNTAX, first.kind());
        assertEquals(2, first.line());
    }

    @Test
    void brokenFirstAndLastRulesAreSkipped() {
        LoadResult result = PolicyLoader.load(
                "RULE a WHEN THEN hold\nRULE ok WHEN demand > 1 mm THEN hold\nRULE z WHEN demand > THEN hold\n");
        assertEquals(1, result.policy().size());
        assertEquals("ok", result.policy().rules().get(0).name());
    }

    @Test
    void lexerErrorReportsLineAndColumn() {
        LoadResult result = PolicyLoader.load("RULE ok WHEN demand > 1 mm THEN hold\nRULE a WHEN demand > 6 mm @ THEN hold\n");
        assertTrue(result.hasErrors());
        Diagnostic d = result.diagnostics().get(0);
        assertEquals(Diagnostic.Kind.SYNTAX, d.kind());
        assertEquals(2, d.line());
        assertEquals(26, d.column());
        assertEquals(1, result.policy().size());
    }

    @Test
    void brokenPolicyFileKeepsOnlyValidRules() throws IOException {
        LoadResult result = PolicyLoader.loadFile(Paths.get("policies", "broken.mimir"));
        List<String> names = new ArrayList<>();
        for (Rule r : result.policy().rules()) {
            names.add(r.name());
        }
        assertEquals("[Half dry, Rain on the way]", names.toString());
        assertTrue(result.diagnostics().size() >= 4, result.diagnostics().toString());
    }

    @Test
    void unknownVariableIsSemanticError() {
        LoadResult result = PolicyLoader.load("RULE a WHEN humidity > 80 % THEN hold");
        assertEquals(0, result.policy().size());
        assertEquals(Diagnostic.Kind.SEMANTIC, result.diagnostics().get(0).kind());
        assertTrue(result.diagnostics().get(0).message().contains("humidity"));
    }

    @Test
    void unitMismatchIsSemanticError() {
        LoadResult result = PolicyLoader.load("RULE a WHEN dryness >= 50 mm THEN hold");
        assertEquals(0, result.policy().size());
        assertTrue(result.diagnostics().get(0).message().contains("unit"));
    }

    @Test
    void unitlessQuantityIsAcceptedAgainstAnyVariable() {
        only("RULE a WHEN soil >= 0.9 * full THEN hold");
    }

    @Test
    void invalidCategoryValueIsSemanticError() {
        LoadResult result = PolicyLoader.load("RULE a WHEN stage = summer THEN hold");
        assertEquals(0, result.policy().size());
        assertTrue(result.diagnostics().get(0).message().contains("summer"));
    }

    @Test
    void categoryVariableCannotBeComparedNumerically() {
        LoadResult result = PolicyLoader.load("RULE a WHEN stage > 3 THEN hold");
        assertEquals(0, result.policy().size());
    }

    @Test
    void numericVariableCannotBeUsedAsCategory() {
        LoadResult result = PolicyLoader.load("RULE a WHEN demand = flowering THEN hold");
        assertEquals(0, result.policy().size());
    }

    @Test
    void waterToNeedsAWaterLevelVariable() {
        assertEquals(0, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN water TO dryness").policy().size());
        assertEquals(1, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN water TO wilting").policy().size());
    }

    @Test
    void quotedRuleTitleLoadsWithoutItsQuotes() {
        Rule rule = only("RULE \"Rain on the way\" WHEN forecast >= 10 mm THEN hold");
        assertEquals("Rain on the way", rule.name());
    }

    @Test
    void emptyQuotedRuleTitleIsRejectedWithoutThrowing() {
        LoadResult result = PolicyLoader.load("RULE \"  \" WHEN demand > 1 mm THEN hold");
        assertEquals(0, result.policy().size());
        assertEquals(Diagnostic.Kind.SEMANTIC, result.diagnostics().get(0).kind());
    }

    @Test
    void duplicateRuleNameIsSemanticError() {
        LoadResult result = PolicyLoader.load("RULE a WHEN demand > 1 mm THEN hold\nRULE a WHEN demand > 2 mm THEN hold");
        assertEquals(1, result.policy().size());
        assertEquals(Diagnostic.Kind.SEMANTIC, result.diagnostics().get(0).kind());
        assertEquals(2, result.diagnostics().get(0).line());
    }

    @Test
    void priorityOutsideOneToTenIsRejected() {
        assertEquals(0, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN hold PRIORITY 0").policy().size());
        assertEquals(0, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN hold PRIORITY 11").policy().size());
        assertEquals(0, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN hold PRIORITY 2.5").policy().size());
        assertEquals(1, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN hold PRIORITY 10").policy().size());
    }

    @Test
    void emptyWarnMessageIsRejected() {
        assertEquals(0, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN warn \"\"").policy().size());
    }

    @Test
    void waterAmountInTheWrongUnitIsSemanticError() {
        LoadResult result = PolicyLoader.load("RULE a WHEN demand > 1 mm THEN water 5 %");
        assertEquals(0, result.policy().size());
        Diagnostic d = result.diagnostics().get(0);
        assertEquals(Diagnostic.Kind.SEMANTIC, d.kind());
        assertTrue(d.message().contains("water needs a depth in mm"));
        assertEquals(1, PolicyLoader.load("RULE a WHEN demand > 1 mm THEN water 5 mm").policy().size());
    }

    @Test
    void waterAmountErrorPointsAtTheAmount() {
        Diagnostic d = PolicyLoader.load("RULE a WHEN demand > 1 mm THEN water 5 %").diagnostics().get(0);
        assertEquals(1, d.line());
        assertEquals(37, d.column());
    }

    @Test
    void emptyWarnMessageErrorPointsAtTheMessage() {
        LoadResult result = PolicyLoader.load(
                "RULE ok WHEN demand > 1 mm THEN hold\nRULE b WHEN demand > 1 mm THEN hold, warn \"\"");
        assertEquals(1, result.policy().size());
        Diagnostic d = result.diagnostics().get(0);
        assertEquals(Diagnostic.Kind.SEMANTIC, d.kind());
        assertEquals(2, d.line());
        assertEquals(42, d.column());
    }

    @Test
    void diagnosticsAreOrderedByLine() {
        LoadResult result = PolicyLoader.load(
                "RULE a WHEN humidity > 1 THEN hold\nRULE b WHEN demand >> 1 THEN hold\nRULE c WHEN demand > 1 mm THEN hold");
        assertEquals(1, result.diagnostics().get(0).line());
        assertEquals(2, result.diagnostics().get(1).line());
    }

    @Test
    void returnedRuleListCannotBeModified() {
        LoadResult result = PolicyLoader.load("RULE a WHEN demand > 1 mm THEN hold");
        try {
            result.policy().rules().clear();
        } catch (UnsupportedOperationException expected) {
            // expected: the policy hides its representation
        }
        assertEquals(1, result.policy().size());
    }
}
