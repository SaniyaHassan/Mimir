package mimir.sim;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The farm's shared water supply for the season, drawn on by every zone worker
 * at once. Thread-safe.
 *
 * AF: a tank that started with capacityMm of water, of which usedMm has been
 *     handed out; ledger.get(z) is the total handed to zone z.
 * RI: capacityMm finite and &gt;= 0; 0 &lt;= usedMm &lt;= capacityMm;
 *     every ledger value &gt;= 0; the ledger values sum to usedMm (within 1e-6).
 *
 * Thread safety argument: every read or write of usedMm and ledger happens
 * while holding `lock`, so check-then-reserve is a single atomic step and two
 * zones can never both be granted the same remaining water (no lost update,
 * no overdraw). The lock is never held while calling out to other code, so it
 * cannot take part in a deadlock.
 */
public final class WaterBudget {

    private final double capacityMm;
    private final ReentrantLock lock = new ReentrantLock();
    private final Map<String, Double> ledger = new HashMap<>();
    private double usedMm;

    /**
     * @param capacityMm total water available, requires finite and &gt;= 0
     * @throws IllegalArgumentException if a precondition is violated
     */
    public WaterBudget(double capacityMm) {
        if (!(capacityMm >= 0) || Double.isInfinite(capacityMm)) {
            throw new IllegalArgumentException("capacity must be finite and >= 0");
        }
        this.capacityMm = capacityMm;
        assert checkRep();
    }

    private boolean checkRep() {
        double sum = 0;
        for (double v : ledger.values()) {
            if (!(v >= 0)) {
                return false;
            }
            sum += v;
        }
        return capacityMm >= 0 && usedMm >= 0 && usedMm <= capacityMm + 1e-9 && Math.abs(sum - usedMm) < 1e-6;
    }

    /**
     * Atomically grants as much of the request as is left.
     *
     * Postcondition: usedMm grew by the returned amount and never exceeds capacityMm
     *
     * @param zoneId requesting zone, non-empty
     * @param requestMm requested depth, requires finite and &gt;= 0
     * @return granted depth: min(requestMm, remaining before the call)
     * @throws IllegalArgumentException if a precondition is violated
     */
    public double reserve(String zoneId, double requestMm) {
        if (zoneId == null || zoneId.isEmpty() || !(requestMm >= 0) || Double.isInfinite(requestMm)) {
            throw new IllegalArgumentException("invalid request " + requestMm + " from " + zoneId);
        }
        lock.lock();
        try {
            assert checkRep();
            double granted = Math.min(requestMm, capacityMm - usedMm);
            if (granted < 1e-12) {
                granted = 0;
            }
            usedMm += granted;
            Double before = ledger.get(zoneId);
            ledger.put(zoneId, (before == null ? 0 : before) + granted);
            assert checkRep();
            return granted;
        } finally {
            lock.unlock();
        }
    }

    /** @return total handed out so far, mm */
    public double usedMm() {
        lock.lock();
        try {
            assert checkRep();
            return usedMm;
        } finally {
            lock.unlock();
        }
    }

    /** @return water still available, mm */
    public double remainingMm() {
        lock.lock();
        try {
            assert checkRep();
            return capacityMm - usedMm;
        } finally {
            lock.unlock();
        }
    }

    /**
     * @param zoneId a zone
     * @return total handed to that zone, 0 if it never asked
     */
    public double grantedTo(String zoneId) {
        lock.lock();
        try {
            assert checkRep();
            Double v = ledger.get(zoneId);
            return v == null ? 0 : v;
        } finally {
            lock.unlock();
        }
    }

    /** @return the starting capacity, mm */
    public double capacityMm() {
        return capacityMm; // final field: no lock or rep check needed
    }
}
