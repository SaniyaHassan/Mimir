package mimir.dsl;

import java.math.BigDecimal;

/**
 * Arithmetic expression node of the policy AST. All nodes are immutable.
 *
 * Expr = Quantity(value, unit) | Variable(name) | Binary(op, left, right) | Negate(operand)
 */
public abstract class Expr {

    /**
     * Visitor over expression nodes.
     *
     * @param <R> result type
     */
    public interface Visitor<R> {
        R visitQuantity(Quantity q);
        R visitVariable(Variable v);
        R visitBinary(Binary b);
        R visitNegate(Negate n);
    }

    private Expr() {
    }

    /**
     * @param visitor the operation to apply
     * @param <R> result type
     * @return the visitor's result for this node
     */
    public abstract <R> R accept(Visitor<R> visitor);

    static String format(double v) {
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }

    /** A literal number with an optional unit. */
    public static final class Quantity extends Expr {
        private final double value;
        private final Unit unit;

        /**
         * @param value the literal value, requires finite
         * @param unit the written unit, {@link Unit#NONE} when none was written
         */
        public Quantity(double value, Unit unit) {
            if (Double.isNaN(value) || Double.isInfinite(value) || unit == null) {
                throw new IllegalArgumentException("invalid quantity");
            }
            this.value = value;
            this.unit = unit;
        }

        /** @return the literal value (percentages stay on the 0-100 scale) */
        public double value() { return value; }

        /** @return the written unit, or NONE */
        public Unit unit() { return unit; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitQuantity(this); }

        @Override
        public String toString() { return format(value) + unit.symbol(); }
    }

    /** A reference to a variable from the {@link VariableCatalog}. */
    public static final class Variable extends Expr {
        private final String name;
        private final int line;
        private final int column;

        /**
         * @param name variable name, requires non-empty
         * @param line 1-based source line
         * @param column 0-based source column
         */
        public Variable(String name, int line, int column) {
            if (name == null || name.isEmpty()) {
                throw new IllegalArgumentException("empty variable name");
            }
            this.name = name;
            this.line = line;
            this.column = column;
        }

        /** @return the variable name */
        public String name() { return name; }

        /** @return 1-based line where the name appears */
        public int line() { return line; }

        /** @return 0-based column where the name appears */
        public int column() { return column; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitVariable(this); }

        @Override
        public String toString() { return name; }
    }

    /** A binary arithmetic operation: + - * / */
    public static final class Binary extends Expr {
        private final char op;
        private final Expr left;
        private final Expr right;

        /**
         * @param op one of '+', '-', '*', '/'
         * @param left left operand, non-null
         * @param right right operand, non-null
         */
        public Binary(char op, Expr left, Expr right) {
            if ("+-*/".indexOf(op) < 0 || left == null || right == null) {
                throw new IllegalArgumentException("invalid binary expression");
            }
            this.op = op;
            this.left = left;
            this.right = right;
        }

        /** @return the operator character */
        public char op() { return op; }

        /** @return left operand */
        public Expr left() { return left; }

        /** @return right operand */
        public Expr right() { return right; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitBinary(this); }

        @Override
        public String toString() { return "(" + op + " " + left + " " + right + ")"; }
    }

    /** Unary minus. */
    public static final class Negate extends Expr {
        private final Expr operand;

        /** @param operand the negated expression, non-null */
        public Negate(Expr operand) {
            if (operand == null) {
                throw new IllegalArgumentException("null operand");
            }
            this.operand = operand;
        }

        /** @return the negated expression */
        public Expr operand() { return operand; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitNegate(this); }

        @Override
        public String toString() { return "(- " + operand + ")"; }
    }
}
