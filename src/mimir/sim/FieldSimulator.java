package mimir.sim;

import java.util.Random;

import mimir.config.MimirConfig;
import mimir.model.CropStage;
import mimir.model.SoilProfile;
import mimir.model.TelemetryRecord;
import mimir.physics.Forcing;
import mimir.physics.WaterBalance;

/**
 * The "real" field for one zone: holds the true storage, applies weather and
 * irrigation hour by hour, and emits sensor telemetry (with optional faults).
 * It also scores the season the way the paper's evaluator does. Confined to one
 * worker thread; not thread-safe.
 */
final class FieldSimulator {

    private final String zoneId;
    private final SoilProfile soil;
    private final Random rng;
    private final double faultRate;
    private final double stressLevel;
    private double storageMm;
    private double pendingIrrigationMm;
    private double irrigationMm;
    private double drainageMm;
    private double stressMmDays;
    private int wiltHours;

    FieldSimulator(String zoneId, SoilProfile soil, double startMm, long seed, double faultRate, MimirConfig cfg) {
        this.zoneId = zoneId;
        this.soil = soil;
        this.storageMm = startMm;
        this.rng = new Random(seed);
        this.faultRate = faultRate;
        this.stressLevel = soil.levelAtDepletion(cfg.stressDepletion());
    }

    /** Queues irrigation to be applied at the start of the next hour. */
    void irrigate(double mm) {
        pendingIrrigationMm += mm;
    }

    /** Advances one hour and returns what the soil sensor reports. */
    TelemetryRecord step(long hour, Forcing f, CropStage stage) {
        double irrigation = pendingIrrigationMm;
        pendingIrrigationMm = 0;
        drainageMm += WaterBalance.drainage(storageMm, f.rainMm(), irrigation, f.etMm(), soil.fcMm());
        storageMm = WaterBalance.next(storageMm, f.rainMm(), irrigation, f.etMm(), soil.fcMm());
        irrigationMm += irrigation;
        stressMmDays += Math.max(0, stressLevel - storageMm) / 24.0;
        if (storageMm < soil.wpMm()) {
            wiltHours++;
        }
        double reading = storageMm / soil.zRootMm();
        if (faultRate > 0 && rng.nextDouble() < faultRate) {
            reading = rng.nextBoolean() ? Double.NaN : 0.95;
        }
        return new TelemetryRecord(zoneId, hour, reading, f.rainMm(), f.etMm(), stage);
    }

    double storageMm() { return storageMm; }

    double irrigationMm() { return irrigationMm; }

    double drainageMm() { return drainageMm; }

    double stressMmDays() { return stressMmDays; }

    int wiltHours() { return wiltHours; }
}
