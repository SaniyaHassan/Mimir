package mimir.physics;

/** Outcome of simulating one candidate irrigation over the horizon. Immutable. */
public final class RolloutResult {

    private final double irrigationMm;
    private final double finalStorageMm;
    private final double drainageMm;
    private final int hoursBelowWp;
    private final int drainageHours;
    private final double stressMmDays;
    private final double cost;

    RolloutResult(double irrigationMm, double finalStorageMm, double drainageMm, int hoursBelowWp,
            int drainageHours, double stressMmDays, double cost) {
        this.irrigationMm = irrigationMm;
        this.finalStorageMm = finalStorageMm;
        this.drainageMm = drainageMm;
        this.hoursBelowWp = hoursBelowWp;
        this.drainageHours = drainageHours;
        this.stressMmDays = stressMmDays;
        this.cost = cost;
    }

    /** @return the simulated candidate depth, mm */
    public double irrigationMm() { return irrigationMm; }

    /** @return storage at the end of the horizon, mm */
    public double finalStorageMm() { return finalStorageMm; }

    /** @return total drainage over the horizon, mm */
    public double drainageMm() { return drainageMm; }

    /** @return hours that ended with storage below the wilting point */
    public int hoursBelowWp() { return hoursBelowWp; }

    /** @return hours in which water drained past the root zone */
    public int drainageHours() { return drainageHours; }

    /** @return storage shortfall below the stress level, summed in mm-days */
    public double stressMmDays() { return stressMmDays; }

    /** @return N_viol: modelled physical violations (wilting hours + drainage hours) */
    public int violations() { return hoursBelowWp + drainageHours; }

    /** @return J: weighted water use + stress + drainage, lower is better */
    public double cost() { return cost; }

    @Override
    public String toString() {
        return String.format("rollout(I=%.2f end=%.1f viol=%d cost=%.2f)", irrigationMm, finalStorageMm, violations(), cost);
    }
}
