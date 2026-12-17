package mimir.control;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import mimir.config.MimirConfig;
import mimir.dsl.EvalContext;
import mimir.model.SoilProfile;
import mimir.model.TelemetryRecord;
import mimir.model.ZoneState;
import mimir.physics.Forcing;
import mimir.physics.WaterBalance;

/**
 * Everything a proposer and the engine need to decide one zone-day, frozen at
 * decision time. Immutable.
 *
 * Forecast: precipitation and ET persistence, as in the paper's replays. The
 * next 24 hours are assumed to repeat the last 24 observed hours. Future
 * observations are never used.
 */
public final class DecisionInput {

    private final String zoneId;
    private final int day;
    private final SoilProfile soil;
    private final double storageMm;
    private final double imaxMm;
    private final List<Forcing> forecast;
    private final EvalContext context;

    private DecisionInput(String zoneId, int day, SoilProfile soil, double storageMm, double imaxMm,
            List<Forcing> forecast, EvalContext context) {
        this.zoneId = zoneId;
        this.day = day;
        this.soil = soil;
        this.storageMm = storageMm;
        this.imaxMm = imaxMm;
        this.forecast = Collections.unmodifiableList(new ArrayList<>(forecast));
        this.context = context;
    }

    /**
     * @param zone the zone, requires at least one observed sample
     * @param day 0-based day being decided, requires &gt;= 0
     * @param cfg configuration (horizon length), non-null
     * @return the frozen input, with every policy variable filled in
     * @throws IllegalArgumentException if a precondition is violated
     */
    public static DecisionInput from(ZoneState zone, int day, MimirConfig cfg) {
        List<TelemetryRecord> recent = zone.lastHours(cfg.horizonHours());
        if (recent.isEmpty() || day < 0) {
            throw new IllegalArgumentException("zone " + zone.id() + " has no telemetry yet");
        }
        List<Forcing> forecast = new ArrayList<>();
        double lastDayEt = 0;
        double forecastRain = 0;
        for (int h = 0; h < cfg.horizonHours(); h++) {
            TelemetryRecord r = recent.get(h % recent.size());
            forecast.add(new Forcing(r.rainMm(), r.etMm()));
            forecastRain += r.rainMm();
        }
        for (TelemetryRecord r : recent) {
            lastDayEt += r.etMm();
        }
        SoilProfile soil = zone.soil();
        double s = zone.storageMm();
        double imax = WaterBalance.iMax(s, soil.fcMm(), WaterBalance.effectiveRain(forecastRain));
        EvalContext ctx = EvalContext.builder()
                .number("soil", s)
                .number("moisture", zone.lastTheta())
                .number("full", soil.fcMm())
                .number("wilting", soil.wpMm())
                .number("demand", lastDayEt)
                .number("forecast", forecastRain)
                .number("dryness", (soil.fcMm() - s) / (soil.fcMm() - soil.wpMm()) * 100)
                .number("room", imax)
                .number("used", zone.etSinceLastMm())
                .number("elapsed", zone.hoursSinceIrrigation())
                .category("stage", zone.stage().label())
                .build();
        return new DecisionInput(zone.id(), day, soil, s, imax, forecast, ctx);
    }

    /** @return zone identifier */
    public String zoneId() { return zoneId; }

    /** @return 0-based day */
    public int day() { return day; }

    /** @return soil profile */
    public SoilProfile soil() { return soil; }

    /** @return believed storage, mm */
    public double storageMm() { return storageMm; }

    /** @return feasible maximum irrigation, mm */
    public double imaxMm() { return imaxMm; }

    /** @return hourly forecast for the horizon (unmodifiable) */
    public List<Forcing> forecast() { return forecast; }

    /** @return values of every policy variable */
    public EvalContext context() { return context; }
}
