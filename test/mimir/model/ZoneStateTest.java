package mimir.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * White-box and black-box tests for the ZoneState ADT.
 *
 * Partitions:
 *   observe: valid reading / invalid reading (NaN, &gt; 1) / wrong zone / hour not increasing
 *   history: fewer than 168 records / more than 168 (oldest dropped)
 *   recordIrrigation: 0 / positive / negative or NaN (rejected)
 *   rep exposure: list returned by history() modified by the caller
 */
class ZoneStateTest {

    private static TelemetryRecord rec(long hour, double theta, double et) {
        return new TelemetryRecord("A", hour, theta, 0, et, CropStage.GROWING);
    }

    @Test
    void validReadingUpdatesStorage() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        z.observe(rec(0, 0.24, 0.2));
        assertEquals(144.0, z.storageMm(), 1e-9);
        assertEquals(0.24, z.lastTheta(), 1e-9);
        assertEquals(CropStage.GROWING, z.stage());
    }

    @Test
    void invalidReadingCountsFaultAndKeepsRawValue() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        z.observe(rec(0, Double.NaN, 0.2));
        z.observe(rec(1, 1.4, 0.2));
        assertEquals(150.0 - 0.4, z.storageMm(), 1e-9);
        assertEquals(1.4, z.lastTheta(), 1e-9);
        assertEquals(2, z.sensorFaults());
    }

    /** Bug 1 regression: a reading above saturation (the simulator's 0.95 fault) must count as a fault. */
    @Test
    void readingAboveSaturationIsAFault() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        z.observe(rec(0, 0.95, 0.2));
        assertEquals(1, z.sensorFaults());
        assertTrue(z.storageMm() <= SoilProfile.LOAM.saturationMm());
    }

    /** Bug 2 regression: with a dead sensor, believed storage follows the water balance instead of freezing. */
    @Test
    void deadSensorStorageFollowsTheWaterBalance() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        for (int h = 0; h < 48; h++) {
            z.observe(new TelemetryRecord("A", h, Double.NaN, h == 10 ? 2.0 : 0, 0.25, CropStage.GROWING));
        }
        assertEquals(150 + 2.0 - 48 * 0.25, z.storageMm(), 1e-9);
        z.recordIrrigation(5);
        z.observe(new TelemetryRecord("A", 48, Double.NaN, 0, 0.25, CropStage.GROWING));
        assertEquals(150 + 2.0 - 49 * 0.25 + 5, z.storageMm(), 1e-9);
    }

    @Test
    void validReadingReplacesTheWaterBalanceEstimate() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        z.observe(rec(0, Double.NaN, 0.25));
        z.observe(rec(1, 0.2, 0.25));
        assertEquals(120.0, z.storageMm(), 1e-9);
    }

    @Test
    void etAndHoursAccumulateUntilIrrigation() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        for (int h = 0; h < 30; h++) {
            z.observe(rec(h, 0.25, 0.25));
        }
        assertEquals(30, z.hoursSinceIrrigation());
        assertEquals(7.5, z.etSinceLastMm(), 1e-9);
        z.recordIrrigation(6);
        assertEquals(0, z.hoursSinceIrrigation());
        assertEquals(0.0, z.etSinceLastMm(), 1e-9);
        assertEquals(6.0, z.totalIrrigationMm(), 1e-9);
    }

    @Test
    void zeroIrrigationDoesNotResetCounters() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        z.observe(rec(0, 0.25, 0.25));
        z.recordIrrigation(0);
        assertEquals(1, z.hoursSinceIrrigation());
    }

    @Test
    void historyKeepsOnlyTheLast168Hours() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        for (int h = 0; h < 200; h++) {
            z.observe(rec(h, 0.25, 0.1));
        }
        List<TelemetryRecord> history = z.history();
        assertEquals(ZoneState.HISTORY_HOURS, history.size());
        assertEquals(32, history.get(0).hour());
        assertEquals(24, z.lastHours(24).size());
        assertEquals(176, z.lastHours(24).get(0).hour());
    }

    @Test
    void historyReturnedToCallerCannotChangeTheZone() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        z.observe(rec(0, 0.25, 0.1));
        List<TelemetryRecord> history = z.history();
        try {
            history.clear();
        } catch (UnsupportedOperationException expected) {
            // unmodifiable view is also acceptable
        }
        assertEquals(1, z.history().size());
    }

    @Test
    void rejectsRecordsForAnotherZoneOrOutOfOrder() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        z.observe(rec(5, 0.25, 0.1));
        assertThrows(IllegalArgumentException.class, () -> z.observe(rec(5, 0.25, 0.1)));
        assertThrows(IllegalArgumentException.class,
                () -> z.observe(new TelemetryRecord("B", 6, 0.25, 0, 0.1, CropStage.SEEDLING)));
    }

    @Test
    void rejectsInvalidIrrigation() {
        ZoneState z = new ZoneState("A", SoilProfile.LOAM, 150);
        assertThrows(IllegalArgumentException.class, () -> z.recordIrrigation(-1));
        assertThrows(IllegalArgumentException.class, () -> z.recordIrrigation(Double.NaN));
    }

    @Test
    void rejectsInvalidConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new ZoneState("", SoilProfile.LOAM, 150));
        assertThrows(IllegalArgumentException.class, () -> new ZoneState("A", SoilProfile.LOAM, -1));
        assertThrows(IllegalArgumentException.class, () -> new ZoneState("A", SoilProfile.LOAM, 271));
        assertThrows(IllegalArgumentException.class, () -> new ZoneState("A", null, 150));
    }
}
