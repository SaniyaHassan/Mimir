package mimir.sim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import mimir.dsl.Policy;
import mimir.dsl.PolicyLoader;

/**
 * Thread-safety tests for the shared water budget and the multi-zone simulation.
 *
 * Partitions:
 *   budget request: within remaining / larger than remaining / zero / invalid (negative, NaN)
 *   contention: one thread / many threads released together by a latch
 *   simulation: same seed twice (deterministic) / budget smaller than demand
 */
class ConcurrencyTest {

    @Test
    void budgetGrantsWhatIsLeft() {
        WaterBudget b = new WaterBudget(10);
        assertEquals(6.0, b.reserve("A", 6), 1e-9);
        assertEquals(4.0, b.reserve("B", 6), 1e-9);
        assertEquals(0.0, b.reserve("A", 1), 1e-9);
        assertEquals(0.0, b.reserve("A", 0), 1e-9);
        assertEquals(10.0, b.usedMm(), 1e-9);
        assertEquals(6.0, b.grantedTo("A"), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> b.reserve("A", -1));
        assertThrows(IllegalArgumentException.class, () -> b.reserve("A", Double.NaN));
    }

    @RepeatedTest(20)
    void budgetIsNeverOverdrawnUnderContention() throws Exception {
        final WaterBudget budget = new WaterBudget(1000);
        final int threads = 16;
        final int requestsEach = 500;
        final CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Double>> results = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final String zone = "z" + t;
            results.add(pool.submit(() -> {
                start.await();
                double got = 0;
                for (int i = 0; i < requestsEach; i++) {
                    got += budget.reserve(zone, 0.25);
                }
                return got;
            }));
        }
        start.countDown();
        double granted = 0;
        for (Future<Double> f : results) {
            granted += f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();
        assertEquals(1000.0, granted, 1e-6);
        assertEquals(1000.0, budget.usedMm(), 1e-6);
        double ledger = 0;
        for (int t = 0; t < threads; t++) {
            ledger += budget.grantedTo("z" + t);
        }
        assertEquals(1000.0, ledger, 1e-6);
    }

    private static Policy defaultPolicy() throws IOException {
        return PolicyLoader.loadFile(Paths.get("policies", "default.mimir")).policy();
    }

    @Test
    void simulationIsDeterministicForAGivenSeed() throws Exception {
        FarmSimulation.Settings s = new FarmSimulation.Settings(3, 20, 42L, 10_000, 0.0);
        FarmReport a = FarmSimulation.run(defaultPolicy(), s);
        FarmReport b = FarmSimulation.run(defaultPolicy(), s);
        assertEquals(a.toString(), b.toString());
        assertEquals(3, a.zones().size());
        assertEquals(3 * 20, a.events().size());
    }

    @Test
    void sharedBudgetCapsTotalIrrigation() throws Exception {
        FarmSimulation.Settings s = new FarmSimulation.Settings(4, 40, 7L, 50, 0.0);
        FarmReport r = FarmSimulation.run(defaultPolicy(), s);
        assertTrue(r.totalIrrigationMm() <= 50 + 1e-6, "total " + r.totalIrrigationMm());
    }

    @Test
    void sensorFaultsRaiseAlertsAndDoNotCrashWorkers() throws Exception {
        FarmSimulation.Settings s = new FarmSimulation.Settings(2, 15, 3L, 10_000, 0.2);
        FarmReport r = FarmSimulation.run(defaultPolicy(), s);
        assertEquals(2 * 15, r.events().size());
        boolean alerted = false;
        for (mimir.model.EventLog e : r.events()) {
            alerted |= e.alerts().contains("soil sensor out of range");
        }
        assertTrue(alerted);
    }
}
