package mimir.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Record of one daily decision for one zone. Strictly immutable: every list is
 * copied on the way in and returned as an unmodifiable view.
 */
public final class EventLog {

    private final String zoneId;
    private final int day;
    private final double storageMm;
    private final double imaxMm;
    private final List<String> firedRules;
    private final List<Double> anchorsMm;
    private final double chosenMm;
    private final double grantedMm;
    private final List<String> alerts;
    private final String source;

    /**
     * @param zoneId zone identifier, non-empty
     * @param day 0-based day, requires &gt;= 0
     * @param storageMm believed storage at decision time, mm
     * @param imaxMm feasible maximum at decision time, requires &gt;= 0
     * @param firedRules names of fired rules, non-null; copied
     * @param anchorsMm proposed depths, non-null; copied
     * @param chosenMm depth selected by the engine, requires 0 &lt;= chosenMm &lt;= imaxMm
     * @param grantedMm depth the shared budget allowed, requires 0 &lt;= grantedMm &lt;= chosenMm
     * @param alerts operator alerts, non-null; copied
     * @param source which proposer produced the anchors, non-null
     * @throws IllegalArgumentException if a precondition is violated
     */
    public EventLog(String zoneId, int day, double storageMm, double imaxMm, List<String> firedRules,
            List<Double> anchorsMm, double chosenMm, double grantedMm, List<String> alerts, String source) {
        if (zoneId == null || zoneId.isEmpty() || day < 0 || firedRules == null || anchorsMm == null
                || alerts == null || source == null || !(imaxMm >= 0)
                || !(chosenMm >= 0 && chosenMm <= imaxMm + 1e-9) || !(grantedMm >= 0 && grantedMm <= chosenMm + 1e-9)) {
            throw new IllegalArgumentException("invalid event log for " + zoneId + " day " + day);
        }
        this.zoneId = zoneId;
        this.day = day;
        this.storageMm = storageMm;
        this.imaxMm = imaxMm;
        this.firedRules = Collections.unmodifiableList(new ArrayList<>(firedRules));
        this.anchorsMm = Collections.unmodifiableList(new ArrayList<>(anchorsMm));
        this.chosenMm = chosenMm;
        this.grantedMm = grantedMm;
        this.alerts = Collections.unmodifiableList(new ArrayList<>(alerts));
        this.source = source;
    }

    /** @return zone identifier */
    public String zoneId() { return zoneId; }

    /** @return 0-based day */
    public int day() { return day; }

    /** @return believed storage at decision time, mm */
    public double storageMm() { return storageMm; }

    /** @return feasible maximum at decision time, mm */
    public double imaxMm() { return imaxMm; }

    /** @return fired rule names (unmodifiable) */
    public List<String> firedRules() { return firedRules; }

    /** @return proposed depths, mm (unmodifiable) */
    public List<Double> anchorsMm() { return anchorsMm; }

    /** @return depth selected by the engine, mm */
    public double chosenMm() { return chosenMm; }

    /** @return depth actually applied after the shared budget, mm */
    public double grantedMm() { return grantedMm; }

    /** @return operator alerts (unmodifiable) */
    public List<String> alerts() { return alerts; }

    /** @return proposer name: "dsl", "webhook" or another */
    public String source() { return source; }

    @Override
    public String toString() {
        return String.format("%s day %3d  S=%6.1f imax=%5.1f chose=%5.1f granted=%5.1f [%s] %s%s",
                zoneId, day, storageMm, imaxMm, chosenMm, grantedMm, source, firedRules,
                alerts.isEmpty() ? "" : " alerts=" + alerts);
    }
}
