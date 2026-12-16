package mimir.model;

/** Crop growth stage, matching the policy language's stage labels. */
public enum CropStage {
    SEEDLING(0.0), GROWING(0.15), FLOWERING(0.35), RIPENING(0.75);

    private final double startsAt;

    CropStage(double startsAt) {
        this.startsAt = startsAt;
    }

    /** @return the label used in policies, e.g. "flowering" */
    public String label() {
        return name().toLowerCase();
    }

    /**
     * @param day 0-based day of the season, requires 0 &lt;= day &lt; seasonDays
     * @param seasonDays season length in days, requires &gt; 0
     * @return the stage on that day (stages start at 0%, 15%, 35% and 75% of the season)
     * @throws IllegalArgumentException if a precondition is violated
     */
    public static CropStage forDay(int day, int seasonDays) {
        if (seasonDays <= 0 || day < 0 || day >= seasonDays) {
            throw new IllegalArgumentException("day " + day + " outside season of " + seasonDays);
        }
        double f = (double) day / seasonDays;
        CropStage result = SEEDLING;
        for (CropStage s : values()) {
            if (f >= s.startsAt - 1e-12) {
                result = s;
            }
        }
        return result;
    }
}
