package mimir.dsl;

/** Physical unit attached to a variable or a literal quantity in the policy language. */
public enum Unit {
    /** Equivalent water depth in millimetres. */
    MM("mm"),
    /** Percentage, 0 to 100. */
    PERCENT("%"),
    /** Hours. */
    HOURS("h"),
    /** Dimensionless, e.g. volumetric soil moisture in m3/m3. */
    NONE("");

    private final String symbol;

    Unit(String symbol) {
        this.symbol = symbol;
    }

    /** @return the symbol written in policy source, empty for {@link #NONE} */
    public String symbol() {
        return symbol;
    }

    /**
     * @param symbol a unit token as written in source: "mm", "%" or "h"
     * @return the matching unit
     * @throws IllegalArgumentException if the symbol is not a unit
     */
    public static Unit fromSymbol(String symbol) {
        for (Unit u : values()) {
            if (u != NONE && u.symbol.equals(symbol)) {
                return u;
            }
        }
        throw new IllegalArgumentException("unknown unit: " + symbol);
    }
}
