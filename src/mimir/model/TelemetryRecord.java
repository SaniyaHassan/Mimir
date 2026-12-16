package mimir.model;

/**
 * One hourly telemetry sample from a zone. Immutable (all fields final and of
 * immutable types, so no defensive copying is needed).
 *
 * Weather values are validated. The soil-moisture reading is stored as received,
 * even when it is impossible, so that faulty sensors can be detected downstream.
 */
public final class TelemetryRecord {

    private final String zoneId;
    private final long hour;
    private final double theta;
    private final double rainMm;
    private final double etMm;
    private final CropStage stage;

    /**
     * @param zoneId zone identifier, non-empty
     * @param hour hours since the start of the season, requires &gt;= 0
     * @param theta raw volumetric soil-moisture reading, any value (NaN for a dead sensor)
     * @param rainMm rain during the hour, requires finite and &gt;= 0
     * @param etMm evapotranspiration during the hour, requires finite and &gt;= 0
     * @param stage crop stage, non-null
     * @throws IllegalArgumentException if a precondition is violated
     */
    public TelemetryRecord(String zoneId, long hour, double theta, double rainMm, double etMm, CropStage stage) {
        if (zoneId == null || zoneId.isEmpty() || hour < 0 || stage == null
                || !nonNegative(rainMm) || !nonNegative(etMm)) {
            throw new IllegalArgumentException("invalid telemetry record");
        }
        this.zoneId = zoneId;
        this.hour = hour;
        this.theta = theta;
        this.rainMm = rainMm;
        this.etMm = etMm;
        this.stage = stage;
    }

    private static boolean nonNegative(double v) {
        return v >= 0 && !Double.isInfinite(v);
    }

    /** @return zone identifier */
    public String zoneId() { return zoneId; }

    /** @return hours since season start */
    public long hour() { return hour; }

    /** @return raw soil-moisture reading as received */
    public double theta() { return theta; }

    /** @return true if the reading is a physically possible moisture, 0 &lt;= theta &lt;= 1 */
    public boolean thetaValid() { return theta >= 0 && theta <= 1; }

    /** @return rain in the hour, mm */
    public double rainMm() { return rainMm; }

    /** @return evapotranspiration in the hour, mm */
    public double etMm() { return etMm; }

    /** @return crop stage */
    public CropStage stage() { return stage; }

    @Override
    public String toString() {
        return zoneId + "@" + hour + "h theta=" + theta + " rain=" + rainMm + " et=" + etMm + " " + stage.label();
    }
}
