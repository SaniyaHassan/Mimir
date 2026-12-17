package mimir.control;

/**
 * Suggests irrigation depths for one zone-day. This is the paper's "Farmer"
 * role. A proposer has no physical authority: the engine verifies, selects and
 * gates whatever it suggests.
 *
 * Implementations must be safe to call from several worker threads at once.
 */
public interface Proposer {

    /**
     * @param input the frozen decision input, non-null
     * @return a proposal, never null
     */
    Proposal propose(DecisionInput input);
}
