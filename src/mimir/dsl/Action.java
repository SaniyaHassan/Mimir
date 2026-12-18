package mimir.dsl;

/**
 * Action node of the policy AST: what a rule proposes when its condition holds.
 * All nodes are immutable.
 *
 * Action = IrrigateTo(level) | IrrigateAmount(expr) | Skip | Fallback | Alert(message)
 */
public abstract class Action {

    /**
     * Visitor over action nodes.
     *
     * @param <R> result type
     */
    public interface Visitor<R> {
        R visitIrrigateTo(IrrigateTo a);
        R visitIrrigateAmount(IrrigateAmount a);
        R visitSkip(Skip a);
        R visitFallback(Fallback a);
        R visitAlert(Alert a);
    }

    private Action() {
    }

    /**
     * @param visitor the operation to apply
     * @param <R> result type
     * @return the visitor's result for this node
     */
    public abstract <R> R accept(Visitor<R> visitor);

    /** Irrigate enough to bring storage up to a water level such as fc. */
    public static final class IrrigateTo extends Action {
        private final Expr.Variable target;

        /** @param target the level variable, non-null */
        public IrrigateTo(Expr.Variable target) {
            if (target == null) {
                throw new IllegalArgumentException("null target");
            }
            this.target = target;
        }

        /** @return the level to refill to */
        public Expr.Variable target() { return target; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitIrrigateTo(this); }

        @Override
        public String toString() { return "water TO " + target; }
    }

    /** Irrigate a computed depth in mm. */
    public static final class IrrigateAmount extends Action {
        private final Expr amount;
        private final int line;
        private final int column;

        /**
         * @param amount depth expression in mm, non-null
         * @param line 1-based source line of the amount, requires line &gt;= 1
         * @param column 0-based source column of the amount, requires column &gt;= 0
         * @throws IllegalArgumentException if a precondition is violated
         */
        public IrrigateAmount(Expr amount, int line, int column) {
            if (amount == null || line < 1 || column < 0) {
                throw new IllegalArgumentException("invalid water amount at " + line + ":" + column);
            }
            this.amount = amount;
            this.line = line;
            this.column = column;
        }

        /** @return the depth expression */
        public Expr amount() { return amount; }

        /** @return 1-based source line of the amount */
        public int line() { return line; }

        /** @return 0-based source column of the amount */
        public int column() { return column; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitIrrigateAmount(this); }

        @Override
        public String toString() { return "water " + amount; }
    }

    /** Propose no irrigation today. */
    public static final class Skip extends Action {
        /** The only instance. */
        public static final Skip INSTANCE = new Skip();

        private Skip() {
        }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitSkip(this); }

        @Override
        public String toString() { return "hold"; }
    }

    /** Hand the decision to the deterministic fallback (no anchor proposal). */
    public static final class Fallback extends Action {
        /** The only instance. */
        public static final Fallback INSTANCE = new Fallback();

        private Fallback() {
        }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitFallback(this); }

        @Override
        public String toString() { return "failsafe"; }
    }

    /** Raise an operator alert. */
    public static final class Alert extends Action {
        private final String message;
        private final int line;
        private final int column;

        /**
         * @param message alert text without quotes, non-null
         * @param line 1-based source line of the quoted text, requires line &gt;= 1
         * @param column 0-based source column of the quoted text, requires column &gt;= 0
         * @throws IllegalArgumentException if a precondition is violated
         */
        public Alert(String message, int line, int column) {
            if (message == null || line < 1 || column < 0) {
                throw new IllegalArgumentException("invalid warn message at " + line + ":" + column);
            }
            this.message = message;
            this.line = line;
            this.column = column;
        }

        /** @return the alert text */
        public String message() { return message; }

        /** @return 1-based source line of the quoted text */
        public int line() { return line; }

        /** @return 0-based source column of the quoted text */
        public int column() { return column; }

        @Override
        public <R> R accept(Visitor<R> visitor) { return visitor.visitAlert(this); }

        @Override
        public String toString() { return "warn \"" + message + "\""; }
    }
}
