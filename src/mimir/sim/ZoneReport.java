package mimir.sim;

import mimir.config.MimirConfig;

/** End-of-season result for one zone, scored on the true field state. Immutable. */
public final class ZoneReport {

    private final String zoneId;
    private final double irrigationMm;
    private final double drainageMm;
    private final double stressMmDays;
    private final int wiltHours;
    private final int sensorFaults;
    private final double finalStorageMm;
    private final double cost;

    ZoneReport(String zoneId, double irrigationMm, double drainageMm, double stressMmDays, int wiltHours,
            int sensorFaults, double finalStorageMm, MimirConfig cfg) {
        this.zoneId = zoneId;
        this.irrigationMm = irrigationMm;
        this.drainageMm = drainageMm;
        this.stressMmDays = stressMmDays;
        this.wiltHours = wiltHours;
        this.sensorFaults = sensorFaults;
        this.finalStorageMm = finalStorageMm;
        this.cost = cfg.waterWeight() * irrigationMm + cfg.stressWeight() * stressMmDays
                + cfg.drainageWeight() * drainageMm;
    }

    /** @return zone identifier */
    public String zoneId() { return zoneId; }

    /** @return water applied over the season, mm */
    public double irrigationMm() { return irrigationMm; }

    /** @return water lost below the root zone, mm */
    public double drainageMm() { return drainageMm; }

    /** @return storage shortfall below the stress level, mm-days */
    public double stressMmDays() { return stressMmDays; }

    /** @return hours spent below the wilting point */
    public int wiltHours() { return wiltHours; }

    /** @return invalid sensor readings seen by the controller */
    public int sensorFaults() { return sensorFaults; }

    /** @return true storage at season end, mm */
    public double finalStorageMm() { return finalStorageMm; }

    /** @return season cost C = wW*water + wS*stress + wD*drainage (paper Eq. 25 shape) */
    public double cost() { return cost; }

    @Override
    public String toString() {
        return String.format("%-7s water=%7.1f mm  drain=%6.1f mm  stress=%7.1f mm-d  wilt=%4d h  faults=%3d  cost=%8.1f",
                zoneId, irrigationMm, drainageMm, stressMmDays, wiltHours, sensorFaults, cost);
    }
}
