package mimir.physics;

/** Weather forcing for one hour: rain and evapotranspiration, mm. Immutable. */
public final class Forcing {

    private final double rainMm;
    private final double etMm;

    /**
     * @param rainMm rain, requires finite and &gt;= 0
     * @param etMm evapotranspiration, requires finite and &gt;= 0
     * @throws IllegalArgumentException if a precondition is violated
     */
    public Forcing(double rainMm, double etMm) {
        if (!(rainMm >= 0) || !(etMm >= 0) || Double.isInfinite(rainMm) || Double.isInfinite(etMm)) {
            throw new IllegalArgumentException("forcing must be finite and >= 0");
        }
        this.rainMm = rainMm;
        this.etMm = etMm;
    }

    /** @return rain, mm */
    public double rainMm() { return rainMm; }

    /** @return evapotranspiration, mm */
    public double etMm() { return etMm; }
}
