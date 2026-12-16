package mimir.physics;

import java.util.List;

import mimir.config.MimirConfig;
import mimir.model.SoilProfile;

/**
 * Forward simulation of one candidate (paper Eq. 13): apply the irrigation at
 * the start of the horizon, then step the water balance hour by hour.
 *
 * Cost (our concrete choice for the paper's J, see docs/ASSUMPTIONS.md):
 *   J = wWater * I + wStress * sum_h max(0, S_stress - S_h) / 24 + wDrain * sum_h D_h
 * Violations: hours ending below the wilting point plus hours with drainage.
 */
public final class Rollout {

    private Rollout() {
    }

    /**
     * @param startMm storage at decision time, requires finite and &gt;= 0
     * @param irrigationMm candidate depth, requires finite and &gt;= 0
     * @param horizon hourly forcing, requires non-empty
     * @param soil soil profile, non-null
     * @param cfg cost weights and stress level, non-null
     * @return the simulated outcome
     * @throws IllegalArgumentException if a precondition is violated
     */
    public static RolloutResult simulate(double startMm, double irrigationMm, List<Forcing> horizon,
            SoilProfile soil, MimirConfig cfg) {
        if (!(startMm >= 0) || !(irrigationMm >= 0) || Double.isInfinite(startMm) || Double.isInfinite(irrigationMm)
                || horizon == null || horizon.isEmpty() || soil == null || cfg == null) {
            throw new IllegalArgumentException("invalid rollout input");
        }
        double fc = soil.fcMm();
        double wp = soil.wpMm();
        double stressLevel = soil.levelAtDepletion(cfg.stressDepletion());
        double s = startMm;
        double drained = 0;
        double stress = 0;
        int belowWp = 0;
        int drainHours = 0;
        for (int h = 0; h < horizon.size(); h++) {
            Forcing f = horizon.get(h);
            double irrigation = h == 0 ? irrigationMm : 0;
            double d = WaterBalance.drainage(s, f.rainMm(), irrigation, f.etMm(), fc);
            s = WaterBalance.next(s, f.rainMm(), irrigation, f.etMm(), fc);
            drained += d;
            if (d > 1e-9) {
                drainHours++;
            }
            if (s < wp) {
                belowWp++;
            }
            stress += Math.max(0, stressLevel - s) / 24.0;
        }
        double cost = cfg.waterWeight() * irrigationMm + cfg.stressWeight() * stress + cfg.drainageWeight() * drained;
        return new RolloutResult(irrigationMm, s, drained, belowWp, drainHours, stress, cost);
    }
}
