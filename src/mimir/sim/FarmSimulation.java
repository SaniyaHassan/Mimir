package mimir.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import mimir.config.MimirConfig;
import mimir.control.DecisionEngine;
import mimir.control.DslProposer;
import mimir.control.Proposer;
import mimir.dsl.Policy;
import mimir.model.SoilProfile;

/**
 * Runs a whole season for several zones concurrently: one ZoneAgentWorker per
 * zone on a fixed thread pool, a shared WaterBudget, and an EventJournal thread.
 */
public final class FarmSimulation {

    /** Simulation parameters. Immutable. */
    public static final class Settings {
        private final int zones;
        private final int days;
        private final long seed;
        private final double budgetMm;
        private final double faultRate;

        /**
         * @param zones number of zones, requires 1..64
         * @param days season length, requires 1..400
         * @param seed random seed; the same seed gives the same weather and faults
         * @param budgetMm shared water for the season, requires finite and &gt;= 0
         * @param faultRate chance per hour of a faulty soil reading, requires 0..1
         */
        public Settings(int zones, int days, long seed, double budgetMm, double faultRate) {
            if (zones < 1 || zones > 64 || days < 1 || days > 400 || !(budgetMm >= 0) || Double.isInfinite(budgetMm)
                    || !(faultRate >= 0 && faultRate <= 1)) {
                throw new IllegalArgumentException("invalid simulation settings");
            }
            this.zones = zones;
            this.days = days;
            this.seed = seed;
            this.budgetMm = budgetMm;
            this.faultRate = faultRate;
        }
    }

    private FarmSimulation() {
    }

    /**
     * @param policy DSL policy driving every zone, non-null
     * @param s settings, non-null
     * @return the season report
     * @throws InterruptedException if interrupted while waiting for workers
     * @throws ExecutionException if a worker failed
     */
    public static FarmReport run(Policy policy, Settings s) throws InterruptedException, ExecutionException {
        return run(new DslProposer(policy), s, MimirConfig.defaults());
    }

    /**
     * @param proposer proposer shared by every zone, non-null and thread-safe
     * @param s settings, non-null
     * @param cfg configuration, non-null
     * @return the season report
     * @throws InterruptedException if interrupted while waiting for workers
     * @throws ExecutionException if a worker failed
     */
    public static FarmReport run(Proposer proposer, Settings s, MimirConfig cfg)
            throws InterruptedException, ExecutionException {
        DecisionEngine engine = new DecisionEngine(proposer, cfg);
        WaterBudget budget = new WaterBudget(s.budgetMm);
        EventJournal journal = new EventJournal();
        Random setup = new Random(s.seed);
        List<ZoneAgentWorker> workers = new ArrayList<>();
        for (int i = 1; i <= s.zones; i++) {
            double start = 120 + setup.nextDouble() * 40;
            workers.add(new ZoneAgentWorker("zone-" + i, SoilProfile.LOAM, start, s.days, s.seed * 1_000_003L + i,
                    s.faultRate, engine, budget, journal, cfg));
        }
        ExecutorService pool = Executors.newFixedThreadPool(s.zones);
        List<ZoneReport> reports = new ArrayList<>();
        List<mimir.model.EventLog> events;
        try {
            for (Future<ZoneReport> f : pool.invokeAll(workers)) {
                reports.add(f.get());
            }
        } finally {
            pool.shutdown();
            events = journal.close();
        }
        Collections.sort(reports, Comparator.comparing(ZoneReport::zoneId));
        return new FarmReport(reports, events, budget.usedMm(), budget.capacityMm());
    }
}
