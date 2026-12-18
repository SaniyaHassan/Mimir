package mimir.sim;

import java.util.List;
import java.util.concurrent.Callable;

import mimir.config.MimirConfig;
import mimir.control.Decision;
import mimir.control.DecisionEngine;
import mimir.control.DecisionInput;
import mimir.model.CropStage;
import mimir.model.EventLog;
import mimir.model.SoilProfile;
import mimir.model.ZoneState;
import mimir.physics.Forcing;

/**
 * One worker thread per zone. Each day it streams 24 hourly telemetry samples
 * from its field into its ZoneState, then asks the shared DecisionEngine for a
 * depth, draws that depth from the shared WaterBudget, irrigates, and sends an
 * EventLog to the journal.
 *
 * Thread confinement: the FieldSimulator, ZoneState and WeatherGenerator belong
 * to this worker alone. The only shared objects are the engine (immutable,
 * thread-safe), the budget (lock-protected) and the journal (a BlockingQueue).
 */
final class ZoneAgentWorker implements Callable<ZoneReport> {

    private final String zoneId;
    private final int days;
    private final DecisionEngine engine;
    private final WaterBudget budget;
    private final EventJournal journal;
    private final MimirConfig cfg;
    private final WeatherGenerator weather;
    private final FieldSimulator field;
    private final ZoneState zone;

    ZoneAgentWorker(String zoneId, SoilProfile soil, double startMm, int days, long seed, double faultRate,
            DecisionEngine engine, WaterBudget budget, EventJournal journal, MimirConfig cfg) {
        this.zoneId = zoneId;
        this.days = days;
        this.engine = engine;
        this.budget = budget;
        this.journal = journal;
        this.cfg = cfg;
        this.weather = new WeatherGenerator(seed, days);
        this.field = new FieldSimulator(zoneId, soil, startMm, seed * 31 + 7, faultRate, cfg);
        this.zone = new ZoneState(zoneId, soil, startMm);
    }

    @Override
    public ZoneReport call() throws InterruptedException {
        long hour = 0;
        for (int day = 0; day < days; day++) {
            CropStage stage = CropStage.forDay(day, days);
            List<Forcing> today = weather.day(day);
            for (Forcing f : today) {
                zone.observe(field.step(hour++, f, stage));
            }
            DecisionInput in = DecisionInput.from(zone, day, cfg);
            Decision d = engine.decide(in);
            double granted = budget.reserve(zoneId, d.chosenMm());
            field.irrigate(granted);
            zone.recordIrrigation(granted);
            journal.submit(new EventLog(zoneId, day, in.storageMm(), in.imaxMm(), d.proposal().firedRules(),
                    d.proposal().anchorsMm(), d.chosenMm(), granted, d.proposal().alerts(), d.proposal().source()));
        }
        return new ZoneReport(zoneId, field.irrigationMm() + pendingWater(), field.drainageMm(), field.stressMmDays(),
                field.wiltHours(), zone.sensorFaults(), field.storageMm(), cfg);
    }

    /** Water granted on the last day has been drawn from the budget even though the season ended. */
    private double pendingWater() {
        return budget.grantedTo(zoneId) - field.irrigationMm();
    }
}
