package mimir.dsl;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * An ordered list of rules with unique names. Immutable.
 *
 * AF: represents the policy whose rules are rules.get(0), rules.get(1), ... in source order.
 * RI: rules has no null element and no two rules share a name.
 * Safety from rep exposure: rules is an unmodifiable copy made in the constructor.
 */
public final class Policy {

    private final List<Rule> rules;

    /**
     * @param rules rules in source order, requires unique names and no nulls; the list is copied
     * @throws IllegalArgumentException if a precondition is violated
     */
    public Policy(List<Rule> rules) {
        if (rules == null) {
            throw new IllegalArgumentException("null rules");
        }
        this.rules = Collections.unmodifiableList(new ArrayList<>(rules));
        if (!checkRep()) {
            throw new IllegalArgumentException("rules must be non-null with unique names");
        }
    }

    private boolean checkRep() {
        Set<String> names = new HashSet<>();
        for (Rule r : rules) {
            if (r == null || !names.add(r.name())) {
                return false;
            }
        }
        return true;
    }

    /** @return the rules in source order (unmodifiable) */
    public List<Rule> rules() {
        assert checkRep();
        return rules;
    }

    /** @return number of rules */
    public int size() {
        assert checkRep();
        return rules.size();
    }

    /**
     * @param name a rule name
     * @return the rule with that name
     * @throws IllegalArgumentException if the policy has no such rule
     */
    public Rule rule(String name) {
        assert checkRep();
        for (Rule r : rules) {
            if (r.name().equals(name)) {
                return r;
            }
        }
        throw new IllegalArgumentException("no rule named " + name);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (Rule r : rules) {
            sb.append(r).append('\n');
        }
        return sb.toString();
    }
}
