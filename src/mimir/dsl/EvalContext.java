package mimir.dsl;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The variable values a policy is evaluated against: one snapshot of a zone at
 * decision time. Immutable; build with {@link #builder()}.
 */
public final class EvalContext {

    private final Map<String, Double> numbers;
    private final Map<String, String> categories;

    private EvalContext(Map<String, Double> numbers, Map<String, String> categories) {
        this.numbers = Collections.unmodifiableMap(new LinkedHashMap<>(numbers));
        this.categories = Collections.unmodifiableMap(new LinkedHashMap<>(categories));
    }

    /** @return a new empty builder */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @param name a numeric variable
     * @return its value
     * @throws IllegalArgumentException if the context has no such number
     */
    public double number(String name) {
        Double v = numbers.get(name);
        if (v == null) {
            throw new IllegalArgumentException("no value for variable '" + name + "'");
        }
        return v;
    }

    /**
     * @param name a categorical variable
     * @return its label
     * @throws IllegalArgumentException if the context has no such category
     */
    public String category(String name) {
        String v = categories.get(name);
        if (v == null) {
            throw new IllegalArgumentException("no value for variable '" + name + "'");
        }
        return v;
    }

    @Override
    public String toString() {
        return numbers + " " + categories;
    }

    /** Mutable builder for {@link EvalContext}. */
    public static final class Builder {
        private final Map<String, Double> numbers = new LinkedHashMap<>();
        private final Map<String, String> categories = new LinkedHashMap<>();

        private Builder() {
        }

        /**
         * @param name variable name, non-null
         * @param value its value (may be any double, including NaN for a failed sensor)
         * @return this builder
         */
        public Builder number(String name, double value) {
            numbers.put(name, value);
            return this;
        }

        /**
         * @param name variable name, non-null
         * @param label its label, non-null
         * @return this builder
         */
        public Builder category(String name, String label) {
            categories.put(name, label);
            return this;
        }

        /** @return an immutable snapshot of the values set so far */
        public EvalContext build() {
            return new EvalContext(numbers, categories);
        }
    }
}
