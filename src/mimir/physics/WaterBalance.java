package mimir.physics;

/**
 * The bucket-type root-zone water balance from the Mimir paper. All quantities
 * are equivalent water depths in mm. Pure functions, no state.
 */
public final class WaterBalance {

    private WaterBalance() {
    }

    /**
     * Effective precipitation (paper Eq. 21, a fixed heuristic).
     *
     * @param rainMm precipitation, requires finite and &gt;= 0
     * @return P(125 - 0.2P)/125 for P &lt;= 250, else 125 + 0.1P
     * @throws IllegalArgumentException if a precondition is violated
     */
    public static double effectiveRain(double rainMm) {
        if (!(rainMm >= 0) || Double.isInfinite(rainMm)) {
            throw new IllegalArgumentException("rain must be finite and >= 0, got " + rainMm);
        }
        return rainMm <= 250 ? rainMm * (125 - 0.2 * rainMm) / 125 : 125 + 0.1 * rainMm;
    }

    /**
     * Drainage (paper Eq. 20): water above field capacity leaves the root zone.
     *
     * @param storage storage at the start of the step
     * @param rain precipitation in the step
     * @param irrigation irrigation in the step
     * @param et evapotranspiration in the step
     * @param fc field capacity
     * @return max(0, storage + rain + irrigation - et - fc)
     */
    public static double drainage(double storage, double rain, double irrigation, double et, double fc) {
        return Math.max(0, storage + rain + irrigation - et - fc);
    }

    /**
     * Storage after one step (paper Eq. 19), floored at 0.
     *
     * The floor is our assumption: the paper does not clamp, but storage cannot
     * physically go negative (ET stops when the bucket is empty).
     *
     * @param storage storage at the start of the step
     * @param rain precipitation in the step
     * @param irrigation irrigation in the step
     * @param et evapotranspiration in the step
     * @param fc field capacity
     * @return max(0, storage + rain + irrigation - et - drainage)
     */
    public static double next(double storage, double rain, double irrigation, double et, double fc) {
        double d = drainage(storage, rain, irrigation, et, fc);
        return Math.max(0, storage + rain + irrigation - et - d);
    }

    /**
     * Upper end of the feasible irrigation interval (paper Eq. 22).
     *
     * @param storage current storage
     * @param fc field capacity
     * @param forecastEffectiveRain expected effective rain over the next interval
     * @return max(0, fc - storage - forecastEffectiveRain)
     */
    public static double iMax(double storage, double fc, double forecastEffectiveRain) {
        return Math.max(0, fc - storage - forecastEffectiveRain);
    }

    /**
     * Actuation gate (paper Eq. 24): clamps any proposal into [0, iMax].
     * NaN or negative infinity become 0; positive infinity becomes iMax.
     *
     * @param proposalMm a proposed depth, any value
     * @param iMax upper bound, requires &gt;= 0
     * @return min(max(0, proposal), iMax)
     */
    public static double gate(double proposalMm, double iMax) {
        if (Double.isNaN(proposalMm)) {
            return 0;
        }
        return Math.min(Math.max(0, proposalMm), iMax);
    }
}
