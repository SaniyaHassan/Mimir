package mimir.dsl;

import java.util.ArrayList;
import java.util.List;

/**
 * Checks a parsed rule against the {@link VariableCatalog}: every name is known,
 * numeric and categorical variables are used in the right places, compared
 * quantities have matching units, and actions are meaningful.
 *
 * Unit inference: a variable has its catalog unit, a literal has its written
 * unit, and a literal with no unit or any arithmetic result is "any unit"
 * (null), which matches everything. Units are only compared when both sides of
 * a comparison have a known unit.
 */
final class SemanticChecker {

    private SemanticChecker() {
    }

    /**
     * @param rule a rule built from an error-free parse tree, non-null
     * @return every semantic problem in the rule, empty if none
     */
    static List<Diagnostic> check(Rule rule) {
        Checker c = new Checker(rule.line());
        rule.condition().accept(c);
        for (Action a : rule.actions()) {
            a.accept(c);
        }
        return c.problems;
    }

    private static final class Checker implements Expr.Visitor<Unit>, Condition.Visitor<Void>, Action.Visitor<Void> {
        private final int ruleLine;
        private final List<Diagnostic> problems = new ArrayList<>();

        Checker(int ruleLine) {
            this.ruleLine = ruleLine;
        }

        private void report(int line, int column, String message) {
            problems.add(new Diagnostic(Diagnostic.Kind.SEMANTIC, line, column, message));
        }

        private VariableCatalog.Info known(Expr.Variable v) {
            VariableCatalog.Info info = VariableCatalog.lookup(v.name());
            if (info == null) {
                report(v.line(), v.column(), "unknown variable '" + v.name() + "'; known variables are "
                        + VariableCatalog.all().keySet());
            }
            return info;
        }

        private void sameUnit(Expr left, Unit a, Expr right, Unit b) {
            if (a != null && b != null && a != b) {
                Expr.Variable at = left instanceof Expr.Variable ? (Expr.Variable) left
                        : right instanceof Expr.Variable ? (Expr.Variable) right : null;
                int line = at == null ? ruleLine : at.line();
                int column = at == null ? 0 : at.column();
                report(line, column, "unit mismatch: " + left + " is in " + describe(a) + " but "
                        + right + " is in " + describe(b));
            }
        }

        private static String describe(Unit u) {
            return u == Unit.NONE ? "no unit" : "'" + u.symbol() + "'";
        }

        // ---- expressions: return the inferred unit, or null for "any" ----

        @Override
        public Unit visitQuantity(Expr.Quantity q) {
            return q.unit() == Unit.NONE ? null : q.unit();
        }

        @Override
        public Unit visitVariable(Expr.Variable v) {
            VariableCatalog.Info info = known(v);
            if (info == null) {
                return null;
            }
            if (info.kind() == VariableCatalog.Kind.CATEGORY) {
                report(v.line(), v.column(), "'" + v.name() + "' is a category; test it with " + v.name()
                        + " = <label>, one of " + info.values());
                return null;
            }
            return info.unit();
        }

        @Override
        public Unit visitBinary(Expr.Binary b) {
            b.left().accept(this);
            b.right().accept(this);
            return null;
        }

        @Override
        public Unit visitNegate(Expr.Negate n) {
            n.operand().accept(this);
            return null;
        }

        // ---- conditions ----

        @Override
        public Void visitCompare(Condition.Compare c) {
            sameUnit(c.left(), c.left().accept(this), c.right(), c.right().accept(this));
            return null;
        }

        @Override
        public Void visitBetween(Condition.Between b) {
            Unit value = b.value().accept(this);
            sameUnit(b.value(), value, b.low(), b.low().accept(this));
            sameUnit(b.value(), value, b.high(), b.high().accept(this));
            return null;
        }

        @Override
        public Void visitCategoryIs(Condition.CategoryIs c) {
            VariableCatalog.Info info = known(c.variable());
            if (info == null) {
                return null;
            }
            if (info.kind() != VariableCatalog.Kind.CATEGORY) {
                report(c.variable().line(), c.variable().column(), "'" + c.variable().name()
                        + "' is a number; compare it with < <= > >= == != instead of =");
            } else if (!info.values().contains(c.label())) {
                report(c.variable().line(), c.labelColumn(), "'" + c.label() + "' is not a valid "
                        + c.variable().name() + "; use one of " + info.values());
            }
            return null;
        }

        @Override
        public Void visitAnd(Condition.And a) {
            for (Condition p : a.parts()) {
                p.accept(this);
            }
            return null;
        }

        @Override
        public Void visitOr(Condition.Or o) {
            for (Condition p : o.parts()) {
                p.accept(this);
            }
            return null;
        }

        @Override
        public Void visitNot(Condition.Not n) {
            n.operand().accept(this);
            return null;
        }

        // ---- actions ----

        @Override
        public Void visitIrrigateTo(Action.IrrigateTo a) {
            VariableCatalog.Info info = known(a.target());
            if (info != null && !info.isStorageLevel()) {
                report(a.target().line(), a.target().column(), "water TO needs a water level such as full, wilting or soil, not '"
                        + a.target().name() + "'");
            }
            return null;
        }

        @Override
        public Void visitIrrigateAmount(Action.IrrigateAmount a) {
            Unit u = a.amount().accept(this);
            if (u != null && u != Unit.MM) {
                report(a.line(), a.column(), "water needs a depth in mm, got " + a.amount());
            }
            return null;
        }

        @Override
        public Void visitSkip(Action.Skip a) {
            return null;
        }

        @Override
        public Void visitFallback(Action.Fallback a) {
            return null;
        }

        @Override
        public Void visitAlert(Action.Alert a) {
            if (a.message().trim().isEmpty()) {
                report(a.line(), a.column(), "warn message must not be empty");
            }
            return null;
        }
    }
}
