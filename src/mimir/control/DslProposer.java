package mimir.control;

import java.util.ArrayList;
import java.util.List;

import mimir.dsl.Directive;
import mimir.dsl.Evaluator;
import mimir.dsl.Firing;
import mimir.dsl.Policy;

/**
 * Proposer driven by a policy written in the Mimir DSL.
 *
 * Conflict resolution when several rules fire:
 *  1. alerts from every fired rule are kept;
 *  2. if any fired rule says "failsafe", the proposal is a fallback with no
 *     anchors (a safety signal outranks every other suggestion);
 *  3. otherwise only rules in the most important tier (lowest PRIORITY number
 *     among rules that irrigate or skip) contribute anchors; skip counts as 0 mm;
 *  4. the engine's selector then chooses between those anchors.
 *
 * Thread-safe: the policy is immutable and evaluation keeps no state.
 */
public final class DslProposer implements Proposer {

    private final Policy policy;

    /** @param policy the rules to evaluate, non-null */
    public DslProposer(Policy policy) {
        if (policy == null) {
            throw new IllegalArgumentException("null policy");
        }
        this.policy = policy;
    }

    @Override
    public Proposal propose(DecisionInput input) {
        List<Firing> fired = Evaluator.evaluate(policy, input.context());
        List<String> names = new ArrayList<>();
        List<String> alerts = new ArrayList<>();
        boolean fallback = false;
        int bestTier = Integer.MAX_VALUE;
        for (Firing f : fired) {
            names.add(f.ruleName());
            for (Directive d : f.directives()) {
                switch (d.kind()) {
                    case ALERT: alerts.add(d.message()); break;
                    case FALLBACK: fallback = true; break;
                    default: bestTier = Math.min(bestTier, f.priority());
                }
            }
        }
        List<Double> anchors = new ArrayList<>();
        if (!fallback) {
            for (Firing f : fired) {
                if (f.priority() != bestTier) {
                    continue;
                }
                for (Directive d : f.directives()) {
                    if (d.kind() == Directive.Kind.IRRIGATE || d.kind() == Directive.Kind.SKIP) {
                        anchors.add(d.amountMm());
                    }
                }
            }
        }
        return new Proposal("dsl", anchors, names, alerts, fallback);
    }
}
