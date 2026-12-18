package mimir.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import mimir.physics.Forcing;

/**
 * Synthetic, seeded hourly weather for one zone. The same seed always gives the
 * same season, which keeps simulations reproducible.
 *
 * Daily ET follows a seasonal arc (about 3 mm early and late, about 6 mm at
 * mid-season) spread over daylight hours. Rain falls on about 18% of days as a
 * 3-hour event with an exponentially distributed total (mean 10 mm).
 * These are illustrative values, not calibrated to a real site.
 */
public final class WeatherGenerator {

    private final List<List<Forcing>> days;

    /**
     * @param seed random seed
     * @param seasonDays number of days to generate, requires &gt; 0
     */
    public WeatherGenerator(long seed, int seasonDays) {
        if (seasonDays <= 0) {
            throw new IllegalArgumentException("seasonDays must be > 0");
        }
        Random rng = new Random(seed);
        List<List<Forcing>> all = new ArrayList<>();
        for (int d = 0; d < seasonDays; d++) {
            double etDay = Math.max(0.5, 3 + 3 * Math.sin(Math.PI * d / seasonDays) + rng.nextGaussian() * 0.6);
            double[] rain = new double[24];
            if (rng.nextDouble() < 0.18) {
                double total = -10 * Math.log(1 - rng.nextDouble());
                int start = rng.nextInt(22);
                for (int h = start; h < start + 3; h++) {
                    rain[h] = total / 3;
                }
            }
            double weightSum = 0;
            double[] weight = new double[24];
            for (int h = 0; h < 24; h++) {
                weight[h] = Math.max(0, Math.sin(Math.PI * (h - 6) / 12.0));
                weightSum += weight[h];
            }
            List<Forcing> hours = new ArrayList<>();
            for (int h = 0; h < 24; h++) {
                hours.add(new Forcing(rain[h], etDay * weight[h] / weightSum));
            }
            all.add(Collections.unmodifiableList(hours));
        }
        this.days = Collections.unmodifiableList(all);
    }

    /**
     * @param day 0-based day, requires within the generated season
     * @return the 24 hourly forcings of that day (unmodifiable)
     */
    public List<Forcing> day(int day) {
        return days.get(day);
    }
}
