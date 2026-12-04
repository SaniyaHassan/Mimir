package mimir.dsl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A rule whose condition held, with its evaluated directives. Immutable. */
public final class Firing {

    private final String ruleName;
    private final int priority;
    private final List<Directive> directives;

    /**
     * @param ruleName name of the fired rule, non-empty
     * @param priority the rule's priority
     * @param directives evaluated actions in source order, non-empty; copied
     */
    public Firing(String ruleName, int priority, List<Directive> directives) {
        if (ruleName == null || ruleName.isEmpty() || directives == null || directives.isEmpty()) {
            throw new IllegalArgumentException("invalid firing");
        }
        this.ruleName = ruleName;
        this.priority = priority;
        this.directives = Collections.unmodifiableList(new ArrayList<>(directives));
    }

    /** @return the fired rule's name */
    public String ruleName() { return ruleName; }

    /** @return the fired rule's priority */
    public int priority() { return priority; }

    /** @return evaluated actions (unmodifiable) */
    public List<Directive> directives() { return directives; }

    @Override
    public String toString() {
        return ruleName + " -> " + directives;
    }
}
