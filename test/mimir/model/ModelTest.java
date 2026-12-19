package mimir.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Immutability, validation and rep-exposure tests for the data types.
 *
 * Partitions:
 *   SoilProfile: valid / wp &gt;= fc / theta outside (0,1) / zRoot &lt;= 0
 *   SoilProfile constants: sand (least available water) / loam / clay (highest
 *       field capacity); plausible range differs per soil
 *   TelemetryRecord: valid / negative rain or ET / empty zone / theta in range, out of range, NaN
 *   CropStage.forDay: each stage's first and last day / outside season
 *   EventLog: caller's lists changed after construction / returned lists changed
 */
class ModelTest {

    @Test
    void loamProfileConvertsToMillimetres() {
        assertEquals(180.0, SoilProfile.LOAM.fcMm(), 1e-9);
        assertEquals(90.0, SoilProfile.LOAM.wpMm(), 1e-9);
        assertEquals(135.0, SoilProfile.LOAM.levelAtDepletion(0.5), 1e-9);
    }

    @Test
    void sandAndClayConvertToMillimetres() {
        assertEquals(72.0, SoilProfile.SAND.fcMm(), 1e-9);
        assertEquals(30.0, SoilProfile.SAND.wpMm(), 1e-9);
        assertEquals(51.0, SoilProfile.SAND.levelAtDepletion(0.5), 1e-9);

        assertEquals(240.0, SoilProfile.CLAY.fcMm(), 1e-9);
        assertEquals(162.0, SoilProfile.CLAY.wpMm(), 1e-9);
        assertEquals(201.0, SoilProfile.CLAY.levelAtDepletion(0.5), 1e-9);
    }

    @Test
    void clayHoldsTheMostWaterButALoamHasTheMostAvailable() {
        assertTrue(SoilProfile.CLAY.fcMm() > SoilProfile.LOAM.fcMm());
        assertTrue(SoilProfile.LOAM.fcMm() > SoilProfile.SAND.fcMm());

        double sand = SoilProfile.SAND.fcMm() - SoilProfile.SAND.wpMm();
        double loam = SoilProfile.LOAM.fcMm() - SoilProfile.LOAM.wpMm();
        double clay = SoilProfile.CLAY.fcMm() - SoilProfile.CLAY.wpMm();
        assertTrue(loam > clay);
        assertTrue(clay > sand);
    }

    @Test
    void whatCountsAsAPlausibleReadingDependsOnTheSoil() {
        assertTrue(SoilProfile.LOAM.isPlausible(0.42));
        assertFalse(SoilProfile.SAND.isPlausible(0.42));
        assertTrue(SoilProfile.CLAY.isPlausible(0.42));
        assertFalse(SoilProfile.CLAY.isPlausible(0.51));
    }

    @Test
    void soilProfileRejectsInvalidParameters() {
        assertThrows(IllegalArgumentException.class, () -> new SoilProfile(0.2, 0.2, 0.4, 600));
        assertThrows(IllegalArgumentException.class, () -> new SoilProfile(0.3, 0.1, 1.2, 600));
        assertThrows(IllegalArgumentException.class, () -> new SoilProfile(0.3, 0.1, 0.25, 600));
        assertThrows(IllegalArgumentException.class, () -> new SoilProfile(0.3, 0.1, 0.4, 0));
        assertEquals(270.0, SoilProfile.LOAM.saturationMm(), 1e-9);
        assertTrue(SoilProfile.LOAM.isPlausible(0.45));
        assertFalse(SoilProfile.LOAM.isPlausible(0.46));
    }

    @Test
    void cropStageFollowsSeasonFractions() {
        assertEquals(CropStage.SEEDLING, CropStage.forDay(0, 100));
        assertEquals(CropStage.SEEDLING, CropStage.forDay(14, 100));
        assertEquals(CropStage.GROWING, CropStage.forDay(15, 100));
        assertEquals(CropStage.FLOWERING, CropStage.forDay(35, 100));
        assertEquals(CropStage.RIPENING, CropStage.forDay(75, 100));
        assertEquals(CropStage.RIPENING, CropStage.forDay(99, 100));
        assertThrows(IllegalArgumentException.class, () -> CropStage.forDay(100, 100));
        assertEquals("flowering", CropStage.FLOWERING.label());
    }

    @Test
    void telemetryRecordValidatesWeatherButAcceptsAnySensorReading() {
        TelemetryRecord ok = new TelemetryRecord("A", 5, 0.25, 0, 0.2, CropStage.SEEDLING);
        assertTrue(ok.thetaValid());
        assertFalse(new TelemetryRecord("A", 5, Double.NaN, 0, 0.2, CropStage.SEEDLING).thetaValid());
        assertFalse(new TelemetryRecord("A", 5, 1.3, 0, 0.2, CropStage.SEEDLING).thetaValid());
        assertThrows(IllegalArgumentException.class, () -> new TelemetryRecord("A", 5, 0.2, -1, 0.2, CropStage.SEEDLING));
        assertThrows(IllegalArgumentException.class, () -> new TelemetryRecord("A", 5, 0.2, 0, -0.1, CropStage.SEEDLING));
        assertThrows(IllegalArgumentException.class, () -> new TelemetryRecord("", 5, 0.2, 0, 0.1, CropStage.SEEDLING));
        assertThrows(IllegalArgumentException.class, () -> new TelemetryRecord("A", -1, 0.2, 0, 0.1, CropStage.SEEDLING));
    }

    @Test
    void eventLogCopiesListsOnTheWayIn() {
        List<String> fired = new ArrayList<>(Arrays.asList("Half dry, fill it up"));
        List<Double> anchors = new ArrayList<>(Arrays.asList(45.0));
        List<String> alerts = new ArrayList<>();
        EventLog log = new EventLog("A", 3, 135, 45, fired, anchors, 40, 40, alerts, "dsl");
        fired.add("other");
        anchors.clear();
        alerts.add("ripening");
        assertEquals(Arrays.asList("Half dry, fill it up"), log.firedRules());
        assertEquals(Arrays.asList(45.0), log.anchorsMm());
        assertTrue(log.alerts().isEmpty());
    }

    @Test
    void eventLogListsCannotBeChangedOnTheWayOut() {
        EventLog log = new EventLog("A", 3, 135, 45, Arrays.asList("Half dry, fill it up"), Arrays.asList(45.0), 40, 40,
                Arrays.asList("x"), "dsl");
        assertThrows(UnsupportedOperationException.class, () -> log.firedRules().add("y"));
        assertThrows(UnsupportedOperationException.class, () -> log.anchorsMm().add(1.0));
        assertThrows(UnsupportedOperationException.class, () -> log.alerts().clear());
    }

    @Test
    void eventLogRejectsGrantAboveChoice() {
        assertThrows(IllegalArgumentException.class, () -> new EventLog("A", 3, 135, 45,
                Arrays.<String>asList(), Arrays.<Double>asList(), 10, 11, Arrays.<String>asList(), "dsl"));
    }
}
