package mimir.control;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import mimir.config.MimirConfig;
import mimir.physics.Rollout;
import mimir.physics.RolloutResult;
import mimir.physics.WaterBalance;

/**
 * The deterministic authority of the controller (paper Sec. 3, App. G.2):
 * proposal, verification and revision, bounded candidate search, physical
 * rollout, lexicographic selection, then the actuation gate.
 *
 * Thread-safe: the engine holds only immutable configuration and a proposer
 * that is itself required to be thread-safe.
 */
public final class DecisionEngine {

    private final Proposer proposer;
    private final MimirConfig cfg;

    /**
     * @param proposer source of anchors, non-null and thread-safe
     * @param cfg configuration, non-null
     */
    public DecisionEngine(Proposer proposer, MimirConfig cfg) {
        if (proposer == null || cfg == null) {
            throw new IllegalArgumentException("null argument");
        }
        this.proposer = proposer;
        this.cfg = cfg;
    }

    /**
     * Postcondition: 0 &lt;= result.chosenMm() &lt;= in.imaxMm(), whatever the proposer returned
     *
     * @param in the frozen input, non-null
     * @return the decision
     */
    public Decision decide(DecisionInput in) {
        Proposal proposal = proposer.propose(in);
        List<List<Double>> traces = new ArrayList<>();
        List<Double> anchors = new ArrayList<>();
        for (double a : proposal.anchorsMm()) {
            List<Double> trace = new ArrayList<>();
            anchors.add(revise(a, in, cfg.reviseRounds(), trace));
            traces.add(trace);
        }
        TreeSet<Double> candidates = candidates(anchors, in.imaxMm());
        RolloutResult best = null;
        for (double c : candidates) {
            RolloutResult r = Rollout.simulate(in.storageMm(), c, in.forecast(), in.soil(), cfg);
            if (best == null || better(r, best)) {
                best = r;
            }
        }
        double chosen = WaterBalance.gate(best.irrigationMm(), in.imaxMm());
        assert chosen >= 0 && chosen <= in.imaxMm();
        return new Decision(chosen, proposal, traces, candidates.size(), best);
    }

    /**
     * Simulator-grounded repair of one anchor (paper Eqs. 31-33), written as
     * bounded recursion. Each round verifies the anchor with a rollout and
     * either accepts it or revises it:
     *   not finite or negative  -&gt; 0
     *   above imax              -&gt; imax
     *   causes drainage         -&gt; halve it
     *   leaves the crop wilting -&gt; move halfway to imax
     * Base cases: roundsLeft == 0, the anchor passes verification, or the
     * revision does not change it.
     * Termination: roundsLeft decreases by 1 on every recursive call and the
     * recursion stops at 0, so there are at most roundsLeft + 1 calls.
     *
     * @param anchor proposed depth, any value
     * @param in decision input, non-null
     * @param roundsLeft remaining revision rounds, requires &gt;= 0
     * @param trace receives every value the anchor takes, starting with anchor; non-null
     * @return the repaired anchor; the trace grows by at most roundsLeft + 1 entries
     */
    public double revise(double anchor, DecisionInput in, int roundsLeft, List<Double> trace) {
        if (roundsLeft < 0) {
            throw new IllegalArgumentException("roundsLeft must be >= 0");
        }
        trace.add(anchor);
        if (roundsLeft == 0) {
            return anchor;
        }
        double next;
        if (Double.isNaN(anchor) || Double.isInfinite(anchor) || anchor < 0) {
            next = 0;
        } else if (anchor > in.imaxMm()) {
            next = in.imaxMm();
        } else {
            RolloutResult r = Rollout.simulate(in.storageMm(), anchor, in.forecast(), in.soil(), cfg);
            if (r.drainageMm() > 1e-9) {
                next = anchor / 2;
            } else if (r.hoursBelowWp() > 0 && anchor < in.imaxMm()) {
                next = anchor + (in.imaxMm() - anchor) / 2;
            } else {
                return anchor;
            }
        }
        if (Math.abs(next - anchor) < 1e-9) {
            return anchor;
        }
        return revise(next, in, roundsLeft - 1, trace);
    }

    /**
     * Candidate set (paper App. G.2): always 0 and imax; around each anchor a grid
     * of +-span in steps of `step`; with no anchors, the whole interval [0, imax]
     * in steps of `step`. Every candidate is inside [0, imax], rounded to 0.01 mm.
     */
    private TreeSet<Double> candidates(List<Double> anchors, double imax) {
        TreeSet<Double> set = new TreeSet<>();
        set.add(0.0);
        set.add(round(imax));
        double step = cfg.candidateStepMm();
        if (anchors.isEmpty()) {
            for (double c = 0; c < imax; c += step) {
                set.add(round(c));
            }
        }
        for (double a : anchors) {
            double centre = WaterBalance.gate(a, imax);
            for (double d = -cfg.candidateSpanMm(); d <= cfg.candidateSpanMm() + 1e-9; d += step) {
                set.add(round(WaterBalance.gate(centre + d, imax)));
            }
        }
        return set;
    }

    /** Rounds down to 0.01 mm so a rounded candidate can never exceed imax. */
    private static double round(double v) {
        return Math.floor(v * 100 + 1e-6) / 100.0;
    }

    /** Lexicographic order (paper Eq. 34): fewer violations, then lower cost, then less water. */
    private static boolean better(RolloutResult a, RolloutResult b) {
        if (a.violations() != b.violations()) {
            return a.violations() < b.violations();
        }
        if (Math.abs(a.cost() - b.cost()) > 1e-9) {
            return a.cost() < b.cost();
        }
        return a.irrigationMm() < b.irrigationMm();
    }
}
