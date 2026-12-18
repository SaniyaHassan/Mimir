package mimir.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import mimir.model.EventLog;

/** Result of a whole-farm simulation. Immutable. */
public final class FarmReport {

    private final List<ZoneReport> zones;
    private final List<EventLog> events;
    private final double budgetUsedMm;
    private final double budgetCapacityMm;

    FarmReport(List<ZoneReport> zones, List<EventLog> events, double budgetUsedMm, double budgetCapacityMm) {
        this.zones = Collections.unmodifiableList(new ArrayList<>(zones));
        this.events = Collections.unmodifiableList(new ArrayList<>(events));
        this.budgetUsedMm = budgetUsedMm;
        this.budgetCapacityMm = budgetCapacityMm;
    }

    /** @return per-zone results ordered by zone id (unmodifiable) */
    public List<ZoneReport> zones() { return zones; }

    /** @return every daily decision, ordered by zone then day (unmodifiable) */
    public List<EventLog> events() { return events; }

    /** @return total water applied across zones, mm */
    public double totalIrrigationMm() {
        double t = 0;
        for (ZoneReport z : zones) {
            t += z.irrigationMm();
        }
        return t;
    }

    /** @return total season cost across zones */
    public double totalCost() {
        double t = 0;
        for (ZoneReport z : zones) {
            t += z.cost();
        }
        return t;
    }

    /** @return water drawn from the shared budget, mm */
    public double budgetUsedMm() { return budgetUsedMm; }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (ZoneReport z : zones) {
            sb.append(z).append('\n');
        }
        sb.append(String.format("TOTAL   water=%7.1f mm  cost=%8.1f  budget used %.1f of %.1f mm%n",
                totalIrrigationMm(), totalCost(), budgetUsedMm, budgetCapacityMm));
        return sb.toString();
    }
}
