package mimir.dsl;

import java.util.ArrayList;
import java.util.List;

import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.TerminalNode;

import mimir.dsl.parser.MimirBaseVisitor;
import mimir.dsl.parser.MimirParser;

/**
 * Turns an error-free ANTLR parse tree of one rule into the immutable AST.
 * Implemented as an ANTLR visitor: each visit method returns the AST node for
 * its parse-tree node.
 */
final class AstBuilder extends MimirBaseVisitor<Object> {

    private final List<Diagnostic> sink;

    /** @param sink receives semantic problems found while building, non-null */
    AstBuilder(List<Diagnostic> sink) {
        this.sink = sink;
    }

    /**
     * @param ctx a parse tree with no syntax errors
     * @return the rule, or null if its priority or name is invalid (a diagnostic is added)
     */
    Rule build(MimirParser.Rule_Context ctx) {
        int priority = Rule.DEFAULT_PRIORITY;
        if (ctx.NUMBER() != null) {
            Token t = ctx.NUMBER().getSymbol();
            double p = Double.parseDouble(t.getText());
            if (p != Math.rint(p) || p < Rule.MIN_PRIORITY || p > Rule.MAX_PRIORITY) {
                sink.add(new Diagnostic(Diagnostic.Kind.SEMANTIC, t.getLine(), t.getCharPositionInLine(),
                        "PRIORITY must be a whole number from " + Rule.MIN_PRIORITY + " to " + Rule.MAX_PRIORITY
                        + ", got " + t.getText()));
                return null;
            }
            priority = (int) p;
        }
        List<Action> actions = new ArrayList<>();
        for (MimirParser.ActionContext a : ctx.action()) {
            actions.add((Action) visit(a));
        }
        Condition condition = (Condition) visit(ctx.condition());
        Token nameToken = ctx.ruleName().getStart();
        String name = nameToken.getText();
        if (nameToken.getType() == MimirParser.STRING) {
            name = name.substring(1, name.length() - 1).trim();
            if (name.isEmpty()) {
                sink.add(new Diagnostic(Diagnostic.Kind.SEMANTIC, nameToken.getLine(),
                        nameToken.getCharPositionInLine(), "rule name must not be empty"));
                return null;
            }
        }
        return new Rule(name, condition, actions, priority, ctx.getStart().getLine());
    }

    private static Expr.Variable variable(TerminalNode id) {
        Token t = id.getSymbol();
        return new Expr.Variable(t.getText(), t.getLine(), t.getCharPositionInLine());
    }

    // ---- conditions ----

    @Override
    public Object visitCondition(MimirParser.ConditionContext ctx) {
        return visit(ctx.orCond());
    }

    @Override
    public Object visitOrCond(MimirParser.OrCondContext ctx) {
        List<Condition> parts = new ArrayList<>();
        for (MimirParser.AndCondContext c : ctx.andCond()) {
            parts.add((Condition) visit(c));
        }
        return parts.size() == 1 ? parts.get(0) : new Condition.Or(parts);
    }

    @Override
    public Object visitAndCond(MimirParser.AndCondContext ctx) {
        List<Condition> parts = new ArrayList<>();
        for (MimirParser.NotCondContext c : ctx.notCond()) {
            parts.add((Condition) visit(c));
        }
        return parts.size() == 1 ? parts.get(0) : new Condition.And(parts);
    }

    @Override
    public Object visitNotCondition(MimirParser.NotConditionContext ctx) {
        return new Condition.Not((Condition) visit(ctx.notCond()));
    }

    @Override
    public Object visitAtomCondition(MimirParser.AtomConditionContext ctx) {
        return visit(ctx.atom());
    }

    @Override
    public Object visitCompare(MimirParser.CompareContext ctx) {
        return new Condition.Compare(ctx.compOp().getText(), (Expr) visit(ctx.expr(0)), (Expr) visit(ctx.expr(1)));
    }

    @Override
    public Object visitBetween(MimirParser.BetweenContext ctx) {
        return new Condition.Between((Expr) visit(ctx.expr(0)), (Expr) visit(ctx.expr(1)), (Expr) visit(ctx.expr(2)));
    }

    @Override
    public Object visitCategoryIs(MimirParser.CategoryIsContext ctx) {
        Token label = ctx.ID(1).getSymbol();
        return new Condition.CategoryIs(variable(ctx.ID(0)), label.getText(), label.getCharPositionInLine());
    }

    @Override
    public Object visitGroupedCondition(MimirParser.GroupedConditionContext ctx) {
        return visit(ctx.condition());
    }

    // ---- expressions ----

    @Override
    public Object visitNegate(MimirParser.NegateContext ctx) {
        return new Expr.Negate((Expr) visit(ctx.expr()));
    }

    @Override
    public Object visitMulDiv(MimirParser.MulDivContext ctx) {
        return new Expr.Binary(ctx.op.getText().charAt(0), (Expr) visit(ctx.expr(0)), (Expr) visit(ctx.expr(1)));
    }

    @Override
    public Object visitAddSub(MimirParser.AddSubContext ctx) {
        return new Expr.Binary(ctx.op.getText().charAt(0), (Expr) visit(ctx.expr(0)), (Expr) visit(ctx.expr(1)));
    }

    @Override
    public Object visitParens(MimirParser.ParensContext ctx) {
        return visit(ctx.expr());
    }

    @Override
    public Object visitQuantity(MimirParser.QuantityContext ctx) {
        Unit unit = ctx.unit() == null ? Unit.NONE : Unit.fromSymbol(ctx.unit().getText());
        return new Expr.Quantity(Double.parseDouble(ctx.NUMBER().getText()), unit);
    }

    @Override
    public Object visitVariable(MimirParser.VariableContext ctx) {
        return variable(ctx.ID());
    }

    // ---- actions ----

    @Override
    public Object visitIrrigateTo(MimirParser.IrrigateToContext ctx) {
        return new Action.IrrigateTo(variable(ctx.ID()));
    }

    @Override
    public Object visitIrrigateAmount(MimirParser.IrrigateAmountContext ctx) {
        // remember where the amount starts, so a unit error can point at it
        Token start = ctx.expr().getStart();
        return new Action.IrrigateAmount((Expr) visit(ctx.expr()), start.getLine(), start.getCharPositionInLine());
    }

    @Override
    public Object visitSkipAction(MimirParser.SkipActionContext ctx) {
        return Action.Skip.INSTANCE;
    }

    @Override
    public Object visitFallbackAction(MimirParser.FallbackActionContext ctx) {
        return Action.Fallback.INSTANCE;
    }

    @Override
    public Object visitAlertAction(MimirParser.AlertActionContext ctx) {
        Token quoted = ctx.STRING().getSymbol();
        String text = quoted.getText();
        return new Action.Alert(text.substring(1, text.length() - 1), quoted.getLine(), quoted.getCharPositionInLine());
    }
}
