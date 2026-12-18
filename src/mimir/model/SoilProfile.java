package mimir.model;

/**
 * Hydraulic properties of a zone's root zone. Immutable.
 *
 * Water levels are equivalent depths: level_mm = theta * zRoot_mm (paper Eq. 18).
 */
public final class SoilProfile {

    /** A loam: field capacity 0.30, wilting point 0.15, saturation 0.45, the paper's 600 mm root zone. */
    public static final SoilProfile LOAM = new SoilProfile(0.30, 0.15, 0.45, 600);

    /**
     * A sand: field capacity 0.12, wilting point 0.05, saturation 0.40, same root zone.
     * Little room above field capacity, so it drains the soonest of the three.
     */
    public static final SoilProfile SAND = new SoilProfile(0.12, 0.05, 0.40, 600);

    /**
     * A clay: field capacity 0.40, wilting point 0.27, saturation 0.50, same root zone.
     * Holds the most water of the three, but much of it is bound too tightly for the
     * crop, so the available water between wilting point and field capacity is still
     * less than a loam's.
     */
    public static final SoilProfile CLAY = new SoilProfile(0.40, 0.27, 0.50, 600);

    private final double fcTheta;
    private final double wpTheta;
    private final double satTheta;
    private final double zRootMm;

    /**
     * @param fcTheta volumetric moisture at field capacity
     * @param wpTheta volumetric moisture at wilting point
     * @param satTheta volumetric moisture at saturation (pore space); requires 0 &lt; wpTheta &lt; fcTheta &lt; satTheta &lt; 1
     * @param zRootMm root-zone depth in mm, requires &gt; 0
     * @throws IllegalArgumentException if a precondition is violated
     */
    public SoilProfile(double fcTheta, double wpTheta, double satTheta, double zRootMm) {
        if (!(wpTheta > 0 && wpTheta < fcTheta && fcTheta < satTheta && satTheta < 1 && zRootMm > 0)
                || Double.isInfinite(zRootMm)) {
            throw new IllegalArgumentException("requires 0 < wp < fc < saturation < 1 and zRoot > 0");
        }
        this.fcTheta = fcTheta;
        this.wpTheta = wpTheta;
        this.satTheta = satTheta;
        this.zRootMm = zRootMm;
    }

    /** @return saturation as a water level, mm: the most water the root zone can physically hold */
    public double saturationMm() { return satTheta * zRootMm; }

    /**
     * @param theta a volumetric moisture reading, any value
     * @return true if 0 &lt;= theta &lt;= saturation, i.e. the reading is physically possible in this soil
     */
    public boolean isPlausible(double theta) { return theta >= 0 && theta <= satTheta; }

    /** @return field capacity as a water level, mm */
    public double fcMm() { return fcTheta * zRootMm; }

    /** @return wilting point as a water level, mm */
    public double wpMm() { return wpTheta * zRootMm; }

    /** @return root-zone depth, mm */
    public double zRootMm() { return zRootMm; }

    /**
     * @param fraction share of plant-available water used, requires 0 &lt;= fraction &lt;= 1
     * @return the water level at that depletion, mm (fc at 0, wp at 1)
     */
    public double levelAtDepletion(double fraction) {
        if (!(fraction >= 0 && fraction <= 1)) {
            throw new IllegalArgumentException("fraction must be in [0, 1]");
        }
        return fcMm() - fraction * (fcMm() - wpMm());
    }

    @Override
    public String toString() {
        return "soil(fc=" + fcTheta + ", wp=" + wpTheta + ", sat=" + satTheta + ", zRoot=" + zRootMm + "mm)";
    }
}
