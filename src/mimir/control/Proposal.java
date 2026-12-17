package mimir.control;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What a proposer suggests for one zone-day. Immutable.
 *
 * Anchors are suggested depths (mm) the engine searches around. No anchors
 * means "no opinion": the engine searches the whole feasible interval.
 */
public final class Proposal {

    private final String source;
    private final List<Double> anchorsMm;
    private final List<String> firedRules;
    private final List<String> alerts;
    private final boolean fallback;

    /**
     * @param source proposer name, non-empty
     * @param anchorsMm suggested depths, non-null, may contain any double; copied
     * @param firedRules names of rules that fired, non-null; copied
     * @param alerts operator alerts, non-null; copied
     * @param fallback true if the proposer asked for the deterministic fallback
     */
    public Proposal(String source, List<Double> anchorsMm, List<String> firedRules, List<String> alerts,
            boolean fallback) {
        if (source == null || source.isEmpty() || anchorsMm == null || firedRules == null || alerts == null
                || anchorsMm.contains(null)) {
            throw new IllegalArgumentException("invalid proposal");
        }
        this.source = source;
        this.anchorsMm = Collections.unmodifiableList(new ArrayList<>(anchorsMm));
        this.firedRules = Collections.unmodifiableList(new ArrayList<>(firedRules));
        this.alerts = Collections.unmodifiableList(new ArrayList<>(alerts));
        this.fallback = fallback;
    }

    /**
     * @param extraAlert an alert to add, non-null
     * @return a copy of this proposal with the alert added at the front
     */
    public Proposal withAlertFirst(String extraAlert) {
        List<String> all = new ArrayList<>();
        all.add(extraAlert);
        all.addAll(alerts);
        return new Proposal(source, anchorsMm, firedRules, all, fallback);
    }

    /** @return proposer name, e.g. "dsl" or "webhook" */
    public String source() { return source; }

    /** @return suggested depths, mm (unmodifiable) */
    public List<Double> anchorsMm() { return anchorsMm; }

    /** @return fired rule names (unmodifiable) */
    public List<String> firedRules() { return firedRules; }

    /** @return alerts (unmodifiable) */
    public List<String> alerts() { return alerts; }

    /** @return true if the deterministic fallback was requested */
    public boolean fallback() { return fallback; }

    @Override
    public String toString() {
        return source + (fallback ? "(fallback)" : "") + " anchors=" + anchorsMm + " fired=" + firedRules;
    }
}
