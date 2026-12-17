package mimir.control;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import mimir.physics.RolloutResult;

/** The engine's verdict for one zone-day and how it got there. Immutable. */
public final class Decision {

    private final double chosenMm;
    private final Proposal proposal;
    private final List<List<Double>> revisionTraces;
    private final int candidateCount;
    private final RolloutResult best;

    Decision(double chosenMm, Proposal proposal, List<List<Double>> revisionTraces, int candidateCount,
            RolloutResult best) {
        this.chosenMm = chosenMm;
        this.proposal = proposal;
        List<List<Double>> copy = new ArrayList<>();
        for (List<Double> t : revisionTraces) {
            copy.add(Collections.unmodifiableList(new ArrayList<>(t)));
        }
        this.revisionTraces = Collections.unmodifiableList(copy);
        this.candidateCount = candidateCount;
        this.best = best;
    }

    /** @return gated depth to apply, mm, always within [0, imax] */
    public double chosenMm() { return chosenMm; }

    /** @return the proposal the decision started from */
    public Proposal proposal() { return proposal; }

    /** @return for each anchor, the values it took during repair (unmodifiable) */
    public List<List<Double>> revisionTraces() { return revisionTraces; }

    /** @return how many candidates were simulated */
    public int candidateCount() { return candidateCount; }

    /** @return the rollout of the selected candidate */
    public RolloutResult best() { return best; }

    @Override
    public String toString() {
        return String.format("decision %.2f mm from %s, %d candidates, traces=%s, best=%s",
                chosenMm, proposal, candidateCount, revisionTraces, best);
    }
}
