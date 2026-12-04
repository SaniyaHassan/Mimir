package mimir.dsl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Boolean condition node of the policy AST. All nodes are immutable.
 *
 * Condition = Compare(op, left, right) | Between(value, low, high) | CategoryIs(variable, label)
 *           | And(parts) | Or(parts) | Not(operand)
 */
public abstract class Condition {

    /**
     * Visitor over condition nodes.
     *
     * @param <R> result type
     */
    public interface Visitor<R> {
        R visitCompare(Compare c);
        R visitBetween(Between b);
        R visitCategoryIs(CategoryIs c);
        R visitAnd(And a);
        R visitOr(Or o);
        R visitNot(Not n);
    }

    private Condition() {
    }

    /**
     * @param visitor the operation to apply
     * @param <R> result type
     * @return the visitor's result for this node
     */
    public abstract <R> R accept(Visitor<R> visitor);

    private static List<Condition> copyParts(List<Condition> parts) {
        if (parts == null || parts.size() < 2 || parts.contains(null)) {
            throw new IllegalArgumentException("a logical connective needs at least two parts");
        }
        return Collections.unmodifiableList(new ArrayList<>(parts));
    }

    private static String join(String head, List<?> items) {
        StringBuilder sb = new StringBuilder("(").append(head);
        for (Object o : items) {
            sb.append(' ').append(o);
        }
        return sb.append(')').toString();
    }

    /** Numeric comparison: &lt; &lt;= &gt; &gt;= == != */
    public static final class Compare extends Condition {
        private static final List<String> OPERATORS = Arrays.asList("<", "<=", ">", ">=", "==", "!=");
        private final String op;
        private final Expr left;
        private final Expr right;

        /**
         * @param op one of "&lt;", "&lt;=", "&gt;", "&gt;=", "==", "!="
         * @param left left side, non-null
         * @param right right side, non-null
         */
        public Compare(String op, Expr left, Expr right) {
            if (!OPERATORS.contains(op) || left == null || right == null) {
                throw new IllegalArgumentException("invalid comparison");
            }
            this.op = op;
            this.left = left;
            this.right = right;
        }

        /** @return the comparison operator */
        public String op() { return op; }

        /** @return left side */
        public Expr left() { return left; }

        /** @return right side */
        public Expr right() { return right; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitCompare(this); }

        @Override
        public String toString() { return "(" + op + " " + left + " " + right + ")"; }
    }

    /** Inclusive range test: low &lt;= value &lt;= high. */
    public static final class Between extends Condition {
        private final Expr value;
        private final Expr low;
        private final Expr high;

        /**
         * @param value tested expression, non-null
         * @param low inclusive lower bound, non-null
         * @param high inclusive upper bound, non-null
         */
        public Between(Expr value, Expr low, Expr high) {
            if (value == null || low == null || high == null) {
                throw new IllegalArgumentException("invalid range test");
            }
            this.value = value;
            this.low = low;
            this.high = high;
        }

        /** @return tested expression */
        public Expr value() { return value; }

        /** @return inclusive lower bound */
        public Expr low() { return low; }

        /** @return inclusive upper bound */
        public Expr high() { return high; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitBetween(this); }

        @Override
        public String toString() { return "(between " + value + " " + low + " " + high + ")"; }
    }

    /** Category label test, e.g. stage = flowering. */
    public static final class CategoryIs extends Condition {
        private final Expr.Variable variable;
        private final String label;
        private final int labelColumn;

        /**
         * @param variable the categorical variable, non-null
         * @param label the expected label, non-empty
         * @param labelColumn 0-based column of the label in source
         */
        public CategoryIs(Expr.Variable variable, String label, int labelColumn) {
            if (variable == null || label == null || label.isEmpty()) {
                throw new IllegalArgumentException("invalid category test");
            }
            this.variable = variable;
            this.label = label;
            this.labelColumn = labelColumn;
        }

        /** @return the categorical variable */
        public Expr.Variable variable() { return variable; }

        /** @return the expected label */
        public String label() { return label; }

        /** @return 0-based column of the label */
        public int labelColumn() { return labelColumn; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitCategoryIs(this); }

        @Override
        public String toString() { return "(= " + variable + " " + label + ")"; }
    }

    /** Conjunction of two or more conditions. */
    public static final class And extends Condition {
        private final List<Condition> parts;

        /** @param parts at least two non-null conditions; the list is copied */
        public And(List<Condition> parts) { this.parts = copyParts(parts); }

        /** @return the conjuncts (unmodifiable) */
        public List<Condition> parts() { return parts; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitAnd(this); }

        @Override
        public String toString() { return join("and", parts); }
    }

    /** Disjunction of two or more conditions. */
    public static final class Or extends Condition {
        private final List<Condition> parts;

        /** @param parts at least two non-null conditions; the list is copied */
        public Or(List<Condition> parts) { this.parts = copyParts(parts); }

        /** @return the disjuncts (unmodifiable) */
        public List<Condition> parts() { return parts; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitOr(this); }

        @Override
        public String toString() { return join("or", parts); }
    }

    /** Negation. */
    public static final class Not extends Condition {
        private final Condition operand;

        /** @param operand negated condition, non-null */
        public Not(Condition operand) {
            if (operand == null) {
                throw new IllegalArgumentException("null operand");
            }
            this.operand = operand;
        }

        /** @return the negated condition */
        public Condition operand() { return operand; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitNot(this); }

        @Override
        public String toString() { return "(not " + operand + ")"; }
    }
}
