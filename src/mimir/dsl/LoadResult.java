package mimir.dsl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Outcome of loading policy source: the valid rules plus every problem found.
 * Rules with any syntax or semantic error are left out of the policy. Immutable.
 */
public final class LoadResult {

    private final Policy policy;
    private final List<Diagnostic> diagnostics;

    /**
     * @param policy the rules that loaded cleanly, non-null
     * @param diagnostics every problem found, non-null; copied and sorted by position
     */
    public LoadResult(Policy policy, List<Diagnostic> diagnostics) {
        if (policy == null || diagnostics == null) {
            throw new IllegalArgumentException("null argument");
        }
        List<Diagnostic> sorted = new ArrayList<>(diagnostics);
        Collections.sort(sorted);
        this.policy = policy;
        this.diagnostics = Collections.unmodifiableList(sorted);
    }

    /** @return the rules that loaded without errors */
    public Policy policy() { return policy; }

    /** @return problems ordered by line then column (unmodifiable) */
    public List<Diagnostic> diagnostics() { return diagnostics; }

    /** @return true if any problem was found */
    public boolean hasErrors() { return !diagnostics.isEmpty(); }
}
