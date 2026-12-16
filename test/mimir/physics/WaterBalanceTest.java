package mimir.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import mimir.config.MimirConfig;
import mimir.model.SoilProfile;

/**
 * Partitions (all in mm):
 *   effectiveRain: P = 0 / 0 &lt; P &lt; 250 / P = 250 (branch boundary) / P &gt; 250 / P &lt; 0 invalid
 *   drainage: below FC / exactly FC / above FC
 *   next storage: normal / would go negative (floored at 0)
 *   iMax: room left / no room / rain fills the room
 *   gate: negative / inside / above iMax / NaN / infinite
 */
class WaterBalanceTest {

    private static final double EPS = 1e-9;

    @Test
    void effectiveRainIsZeroForNoRain() {
        assertEquals(0.0, WaterBalance.effectiveRain(0), EPS);
    }

    @Test
    void effectiveRainUsesLowBranchBelow250() {
        assertEquals(10 * (125 - 2.0) / 125, WaterBalance.effectiveRain(10), EPS);
    }

    @Test
    void effectiveRainBranchesMeetAt250() {
        assertEquals(150.0, WaterBalance.effectiveRain(250), EPS);
        assertEquals(150.0, WaterBalance.effectiveRain(Math.nextUp(250.0)), 1e-6);
    }

    @Test
    void effectiveRainUsesHighBranchAbove250() {
        assertEquals(125 + 30.0, WaterBalance.effectiveRain(300), EPS);
    }

    @Test
    void effectiveRainRejectsNegativeRain() {
        assertThrows(IllegalArgumentException.class, () -> WaterBalance.effectiveRain(-1));
    }

    @Test
    void noDrainageBelowFieldCapacity() {
        assertEquals(0.0, WaterBalance.drainage(100, 0, 0, 0, 180), EPS);
    }

    @Test
    void noDrainageExactlyAtFieldCapacity() {
        assertEquals(0.0, WaterBalance.drainage(170, 5, 5, 0, 180), EPS);
    }

    @Test
    void excessAboveFieldCapacityDrains() {
        assertEquals(7.0, WaterBalance.drainage(175, 10, 3, 1, 180), EPS);
    }

    @Test
    void nextStorageFollowsTheBalance() {
        assertEquals(100 + 2 + 3 - 0.5, WaterBalance.next(100, 2, 3, 0.5, 180), EPS);
        assertEquals(180.0, WaterBalance.next(175, 10, 3, 1, 180), EPS);
    }

    @Test
    void nextStorageNeverGoesNegative() {
        assertEquals(0.0, WaterBalance.next(0.2, 0, 0, 0.5, 180), EPS);
    }

    @Test
    void iMaxIsRoomLeftAfterExpectedRain() {
        assertEquals(30.0, WaterBalance.iMax(150, 180, 0), EPS);
        assertEquals(20.0, WaterBalance.iMax(150, 180, 10), EPS);
        assertEquals(0.0, WaterBalance.iMax(175, 180, 10), EPS);
        assertEquals(0.0, WaterBalance.iMax(180, 180, 0), EPS);
    }

    @Test
    void gateClampsIntoFeasibleInterval() {
        assertEquals(0.0, WaterBalance.gate(-4, 10), EPS);
        assertEquals(4.0, WaterBalance.gate(4, 10), EPS);
        assertEquals(10.0, WaterBalance.gate(25, 10), EPS);
        assertEquals(0.0, WaterBalance.gate(Double.NaN, 10), EPS);
        assertEquals(10.0, WaterBalance.gate(Double.POSITIVE_INFINITY, 10), EPS);
        assertEquals(0.0, WaterBalance.gate(Double.NEGATIVE_INFINITY, 10), EPS);
    }

    private static List<Forcing> day(double rainPerHour, double etPerHour) {
        return new ArrayList<>(Collections.nCopies(24, new Forcing(rainPerHour, etPerHour)));
    }

    @Test
    void rolloutWithoutIrrigationLosesEt() {
        RolloutResult r = Rollout.simulate(150, 0, day(0, 0.2), SoilProfile.LOAM, MimirConfig.defaults());
        assertEquals(150 - 4.8, r.finalStorageMm(), 1e-6);
        assertEquals(0, r.violations());
        assertEquals(0.0, r.drainageMm(), EPS);
    }

    @Test
    void overIrrigationIsAViolation() {
        RolloutResult r = Rollout.simulate(170, 30, day(0, 0.1), SoilProfile.LOAM, MimirConfig.defaults());
        assertTrue(r.drainageMm() > 0);
        assertTrue(r.violations() >= 1);
    }

    @Test
    void storageBelowWiltingPointIsAViolationEachHour() {
        RolloutResult r = Rollout.simulate(85, 0, day(0, 0.1), SoilProfile.LOAM, MimirConfig.defaults());
        assertEquals(24, r.hoursBelowWp());
        assertEquals(24, r.violations());
    }

    @Test
    void costChargesWaterUse() {
        RolloutResult dry = Rollout.simulate(150, 0, day(0, 0.1), SoilProfile.LOAM, MimirConfig.defaults());
        RolloutResult wet = Rollout.simulate(150, 10, day(0, 0.1), SoilProfile.LOAM, MimirConfig.defaults());
        assertTrue(wet.cost() > dry.cost());
    }

    @Test
    void costChargesStress() {
        RolloutResult stressed = Rollout.simulate(100, 0, day(0, 0.1), SoilProfile.LOAM, MimirConfig.defaults());
        RolloutResult relieved = Rollout.simulate(100, 40, day(0, 0.1), SoilProfile.LOAM, MimirConfig.defaults());
        assertTrue(stressed.cost() > relieved.cost());
    }

    @Test
    void rolloutRejectsEmptyHorizon() {
        assertThrows(IllegalArgumentException.class,
                () -> Rollout.simulate(150, 0, new ArrayList<Forcing>(), SoilProfile.LOAM, MimirConfig.defaults()));
    }
}
