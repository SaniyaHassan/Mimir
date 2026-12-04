package mimir.dsl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One policy rule: RULE name WHEN condition THEN actions [PRIORITY p]. Immutable.
 *
 * A lower priority number means a more important rule. When several rules fire,
 * only the proposals of the most important tier are used (see the decision engine).
 */
public final class Rule {

    /** Priority given to a rule that does not state one. */
    public static final int DEFAULT_PRIORITY = 10;
    /** Most important priority. */
    public static final int MIN_PRIORITY = 1;
    /** Least important priority. */
    public static final int MAX_PRIORITY = 10;

    private final String name;
    private final Condition condition;
    private final List<Action> actions;
    private final int priority;
    private final int line;

    /**
     * @param name rule name, non-empty
     * @param condition when the rule fires, non-null
     * @param actions what it proposes, non-empty, no nulls; the list is copied
     * @param priority requires MIN_PRIORITY &lt;= priority &lt;= MAX_PRIORITY
     * @param line 1-based source line of the RULE keyword
     * @throws IllegalArgumentException if a precondition is violated
     */
    public Rule(String name, Condition condition, List<Action> actions, int priority, int line) {
        if (name == null || name.isEmpty() || condition == null || actions == null || actions.isEmpty()
                || actions.contains(null) || priority < MIN_PRIORITY || priority > MAX_PRIORITY || line < 1) {
            throw new IllegalArgumentException("invalid rule " + name);
        }
        this.name = name;
        this.condition = condition;
        this.actions = Collections.unmodifiableList(new ArrayList<>(actions));
        this.priority = priority;
        this.line = line;
    }

    /** @return the rule name */
    public String name() { return name; }

    /** @return the firing condition */
    public Condition condition() { return condition; }

    /** @return the actions in source order (unmodifiable) */
    public List<Action> actions() { return actions; }

    /** @return the priority, 1 (most important) to 10 */
    public int priority() { return priority; }

    /** @return 1-based source line */
    public int line() { return line; }

    @Override
    public String toString() {
        return "RULE \"" + name + "\" WHEN " + condition + " THEN " + actions + " PRIORITY " + priority;
    }
}
