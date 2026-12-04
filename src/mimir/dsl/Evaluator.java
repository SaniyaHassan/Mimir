package mimir.dsl;

import java.util.ArrayList;
import java.util.List;

/**
 * Interprets a policy against one {@link EvalContext}.
 *
 * Semantics:
 *  - every rule is evaluated independently, in source order;
 *  - arithmetic is IEEE double; division by zero gives NaN;
 *  - a comparison or range test with a non-finite operand is false, so a
 *    broken reading never makes a rule fire by accident (NOT of it is true,
 *    which is how sensor_fault catches NaN readings);
 *  - BETWEEN is inclusive at both ends;
 *  - "water TO level" proposes level - soil.
 *
 * Termination: evaluation is structural recursion over a finite, acyclic AST;
 * every recursive call is on a strict sub-tree, so it always terminates.
 */
public final class Evaluator {

    private Evaluator() {
    }

    /**
     * @param policy rules to evaluate, non-null
     * @param ctx values of every variable the policy reads, non-null
     * @return the rules whose condition held, in source order, with their directives
     * @throws IllegalArgumentException if ctx lacks a variable the policy reads
     */
    public static List<Firing> evaluate(Policy policy, EvalContext ctx) {
        Interpreter in = new Interpreter(ctx);
        List<Firing> fired = new ArrayList<>();
        for (Rule rule : policy.rules()) {
            if (rule.condition().accept(in)) {
                List<Directive> directives = new ArrayList<>();
                for (Action a : rule.actions()) {
                    directives.add(a.accept(in));
                }
                fired.add(new Firing(rule.name(), rule.priority(), directives));
            }
        }
        return fired;
    }

    private static boolean finite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    private static final class Interpreter
            implements Expr.Visitor<Double>, Condition.Visitor<Boolean>, Action.Visitor<Directive> {
        private final EvalContext ctx;

        Interpreter(EvalContext ctx) {
            this.ctx = ctx;
        }

        @Override
        public Double visitQuantity(Expr.Quantity q) {
            return q.value();
        }

        @Override
        public Double visitVariable(Expr.Variable v) {
            return ctx.number(v.name());
        }

        @Override
        public Double visitBinary(Expr.Binary b) {
            double l = b.left().accept(this);
            double r = b.right().accept(this);
            switch (b.op()) {
                case '+': return l + r;
                case '-': return l - r;
                case '*': return l * r;
                default: return r == 0 ? Double.NaN : l / r;
            }
        }

        @Override
        public Double visitNegate(Expr.Negate n) {
            return -n.operand().accept(this);
        }

        @Override
        public Boolean visitCompare(Condition.Compare c) {
            double l = c.left().accept(this);
            double r = c.right().accept(this);
            if (!finite(l) || !finite(r)) {
                return false;
            }
            switch (c.op()) {
                case "<": return l < r;
                case "<=": return l <= r;
                case ">": return l > r;
                case ">=": return l >= r;
                case "==": return l == r;
                default: return l != r;
            }
        }

        @Override
        public Boolean visitBetween(Condition.Between b) {
            double v = b.value().accept(this);
            double lo = b.low().accept(this);
            double hi = b.high().accept(this);
            return finite(v) && finite(lo) && finite(hi) && lo <= v && v <= hi;
        }

        @Override
        public Boolean visitCategoryIs(Condition.CategoryIs c) {
            return ctx.category(c.variable().name()).equals(c.label());
        }

        @Override
        public Boolean visitAnd(Condition.And a) {
            for (Condition p : a.parts()) {
                if (!p.accept(this)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public Boolean visitOr(Condition.Or o) {
            for (Condition p : o.parts()) {
                if (p.accept(this)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public Boolean visitNot(Condition.Not n) {
            return !n.operand().accept(this);
        }

        @Override
        public Directive visitIrrigateTo(Action.IrrigateTo a) {
            return Directive.irrigate(ctx.number(a.target().name()) - ctx.number("soil"));
        }

        @Override
        public Directive visitIrrigateAmount(Action.IrrigateAmount a) {
            return Directive.irrigate(a.amount().accept(this));
        }

        @Override
        public Directive visitSkip(Action.Skip a) {
            return Directive.skip();
        }

        @Override
        public Directive visitFallback(Action.Fallback a) {
            return Directive.fallback();
        }

        @Override
        public Directive visitAlert(Action.Alert a) {
            return Directive.alert(a.message());
        }
    }
}
