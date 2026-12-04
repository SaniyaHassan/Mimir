package mimir.dsl;

/** One evaluated action of a fired rule, with its numbers worked out. Immutable. */
public final class Directive {

    /** What the directive asks for. */
    public enum Kind { IRRIGATE, SKIP, FALLBACK, ALERT }

    private final Kind kind;
    private final double amountMm;
    private final String message;

    private Directive(Kind kind, double amountMm, String message) {
        this.kind = kind;
        this.amountMm = amountMm;
        this.message = message;
    }

    /**
     * @param amountMm proposed depth in mm; may be negative or NaN, the gate clamps it later
     * @return an irrigation proposal
     */
    public static Directive irrigate(double amountMm) {
        return new Directive(Kind.IRRIGATE, amountMm, "");
    }

    /** @return a proposal of zero irrigation */
    public static Directive skip() {
        return new Directive(Kind.SKIP, 0, "");
    }

    /** @return a request to use the deterministic fallback */
    public static Directive fallback() {
        return new Directive(Kind.FALLBACK, 0, "");
    }

    /**
     * @param message alert text, non-null
     * @return an operator alert
     */
    public static Directive alert(String message) {
        if (message == null) {
            throw new IllegalArgumentException("null message");
        }
        return new Directive(Kind.ALERT, 0, message);
    }

    /** @return the kind */
    public Kind kind() { return kind; }

    /** @return proposed depth in mm for IRRIGATE, 0 for SKIP, unused otherwise */
    public double amountMm() { return amountMm; }

    /** @return alert text, empty for other kinds */
    public String message() { return message; }

    @Override
    public String toString() {
        switch (kind) {
            case IRRIGATE: return "water " + Expr.format(Math.round(amountMm * 100) / 100.0) + " mm";
            case ALERT: return "warn \"" + message + "\"";
            case SKIP: return "hold";
            case FALLBACK: return "failsafe";
            default: return kind.name().toLowerCase();
        }
    }
}
