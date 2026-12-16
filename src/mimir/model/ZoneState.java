package mimir.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

import mimir.physics.WaterBalance;

/**
 * The controller's view of one field zone: believed root-zone storage, the last
 * week of telemetry, and counters used by the policy. Mutable, not thread-safe:
 * each zone is confined to one worker thread.
 *
 * AF: represents zone `id` with soil `soil` whose root zone holds storageMm of
 *     water, at crop stage `stage`; the zone was last irrigated
 *     hoursSinceIrrigation hours ago and has lost etSinceLastMm to ET since; the
 *     most recent sensor reading was lastTheta; `history` is the last up to
 *     HISTORY_HOURS samples, oldest first.
 *
 * RI: id non-empty; soil non-null; 0 &lt;= storageMm &lt;= soil.saturationMm();
 *     etSinceLastMm, totalIrrigationMm, unobservedIrrigationMm finite and &gt;= 0;
 *     hoursSinceIrrigation &gt;= 0; sensorFaults &gt;= 0;
 *     history.size() &lt;= HISTORY_HOURS; every record in history has zoneId == id;
 *     record hours strictly increase along history.
 *
 * Safety from rep exposure: all fields are private; soil and records are
 * immutable; history() and lastHours() return new lists.
 */
public final class ZoneState {

    /** History window used for decisions (paper: 168 h). */
    public static final int HISTORY_HOURS = 168;

    private final String id;
    private final SoilProfile soil;
    private final Deque<TelemetryRecord> history = new ArrayDeque<>();
    private double storageMm;
    private double lastTheta;
    private CropStage stage = CropStage.SEEDLING;
    private int hoursSinceIrrigation;
    private double etSinceLastMm;
    private double totalIrrigationMm;
    private double unobservedIrrigationMm;
    private int sensorFaults;

    /**
     * @param id zone identifier, non-empty
     * @param soil soil profile, non-null
     * @param initialStorageMm starting storage, requires 0 &lt;= initialStorageMm &lt;= soil.saturationMm()
     * @throws IllegalArgumentException if a precondition is violated
     */
    public ZoneState(String id, SoilProfile soil, double initialStorageMm) {
        if (id == null || id.isEmpty() || soil == null || !(initialStorageMm >= 0)
                || initialStorageMm > soil.saturationMm()) {
            throw new IllegalArgumentException("invalid zone");
        }
        this.id = id;
        this.soil = soil;
        this.storageMm = initialStorageMm;
        this.lastTheta = initialStorageMm / soil.zRootMm();
        assert checkRep();
    }

    private boolean checkRep() {
        if (id.isEmpty() || soil == null || !finiteNonNegative(storageMm) || storageMm > soil.saturationMm() + 1e-9
                || !finiteNonNegative(etSinceLastMm) || !finiteNonNegative(unobservedIrrigationMm)
                || !finiteNonNegative(totalIrrigationMm) || hoursSinceIrrigation < 0 || sensorFaults < 0
                || history.size() > HISTORY_HOURS) {
            return false;
        }
        long previous = -1;
        for (TelemetryRecord r : history) {
            if (!r.zoneId().equals(id) || r.hour() <= previous) {
                return false;
            }
            previous = r.hour();
        }
        return true;
    }

    private static boolean finiteNonNegative(double v) {
        return v >= 0 && !Double.isInfinite(v);
    }

    /**
     * Takes in one hourly sample. A plausible moisture reading (0 &lt;= theta &lt;=
     * saturation for this soil) sets storage to theta * zRoot. Any other reading
     * counts a fault, and storage is estimated instead by stepping the water
     * balance with the sample's rain and ET plus any irrigation recorded since
     * the last sample.
     *
     * Postcondition: r is the newest history entry; hoursSinceIrrigation grew by 1;
     *          etSinceLastMm grew by r.etMm(); stage equals r.stage()
     *
     * @param r the next sample, requires r.zoneId() equals this zone's id and r.hour()
     *          greater than the hour of every sample observed before
     * @throws IllegalArgumentException if a precondition is violated
     */
    public void observe(TelemetryRecord r) {
        assert checkRep();
        if (r == null || !r.zoneId().equals(id) || (!history.isEmpty() && r.hour() <= history.peekLast().hour())) {
            throw new IllegalArgumentException("record out of order or for another zone: " + r);
        }
        history.addLast(r);
        if (history.size() > HISTORY_HOURS) {
            history.removeFirst();
        }
        lastTheta = r.theta();
        if (soil.isPlausible(r.theta())) {
            storageMm = r.theta() * soil.zRootMm();
        } else {
            sensorFaults++;
            storageMm = WaterBalance.next(storageMm, r.rainMm(), unobservedIrrigationMm, r.etMm(), soil.fcMm());
        }
        unobservedIrrigationMm = 0;
        stage = r.stage();
        hoursSinceIrrigation++;
        etSinceLastMm += r.etMm();
        assert checkRep();
    }

    /**
     * Notes that irrigation was applied.
     *
     * Postcondition: if mm &gt; 0, the hour and ET counters are reset to 0 and
     *          totalIrrigationMm grew by mm; if mm == 0 nothing changes
     *
     * @param mm applied depth, requires finite and &gt;= 0
     * @throws IllegalArgumentException if a precondition is violated
     */
    public void recordIrrigation(double mm) {
        assert checkRep();
        if (!finiteNonNegative(mm)) {
            throw new IllegalArgumentException("irrigation must be finite and >= 0, got " + mm);
        }
        if (mm > 0) {
            unobservedIrrigationMm += mm;
            hoursSinceIrrigation = 0;
            etSinceLastMm = 0;
            totalIrrigationMm += mm;
        }
        assert checkRep();
    }

    /** @return zone identifier */
    public String id() {
        assert checkRep();
        return id;
    }

    /** @return soil profile */
    public SoilProfile soil() {
        assert checkRep();
        return soil;
    }

    /** @return believed root-zone storage, mm */
    public double storageMm() {
        assert checkRep();
        return storageMm;
    }

    /** @return most recent raw moisture reading (may be invalid) */
    public double lastTheta() {
        assert checkRep();
        return lastTheta;
    }

    /** @return current crop stage */
    public CropStage stage() {
        assert checkRep();
        return stage;
    }

    /** @return hours since the last non-zero irrigation (or since the start) */
    public int hoursSinceIrrigation() {
        assert checkRep();
        return hoursSinceIrrigation;
    }

    /** @return ET accumulated since the last non-zero irrigation, mm */
    public double etSinceLastMm() {
        assert checkRep();
        return etSinceLastMm;
    }

    /** @return total irrigation recorded this season, mm */
    public double totalIrrigationMm() {
        assert checkRep();
        return totalIrrigationMm;
    }

    /** @return number of invalid moisture readings seen */
    public int sensorFaults() {
        assert checkRep();
        return sensorFaults;
    }

    /** @return a new list of the retained samples, oldest first */
    public List<TelemetryRecord> history() {
        assert checkRep();
        return new ArrayList<>(history);
    }

    /**
     * @param n how many samples, requires n &gt;= 0
     * @return a new list of the newest min(n, history size) samples, oldest first
     */
    public List<TelemetryRecord> lastHours(int n) {
        assert checkRep();
        if (n < 0) {
            throw new IllegalArgumentException("n must be >= 0");
        }
        List<TelemetryRecord> out = new ArrayList<>();
        Iterator<TelemetryRecord> it = history.descendingIterator();
        while (it.hasNext() && out.size() < n) {
            out.add(0, it.next());
        }
        return out;
    }

    @Override
    public String toString() {
        return String.format("zone %s S=%.1fmm stage=%s faults=%d", id, storageMm, stage.label(), sensorFaults);
    }
}
