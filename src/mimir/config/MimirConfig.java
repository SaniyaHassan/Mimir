package mimir.config;

/**
 * Tunable parameters of the controller. Immutable.
 *
 * The Mimir paper (arXiv 2610.02038) keeps these in a frozen configuration it
 * does not print. Every default below is OUR assumption, chosen to be simple and
 * defensible, and is documented in docs/ASSUMPTIONS.md.
 */
public final class MimirConfig {

    private final double stressDepletion;
    private final double waterWeight;
    private final double stressWeight;
    private final double drainageWeight;
    private final double candidateStepMm;
    private final double candidateSpanMm;
    private final int reviseRounds;
    private final int horizonHours;

    private MimirConfig(Builder b) {
        this.stressDepletion = b.stressDepletion;
        this.waterWeight = b.waterWeight;
        this.stressWeight = b.stressWeight;
        this.drainageWeight = b.drainageWeight;
        this.candidateStepMm = b.candidateStepMm;
        this.candidateSpanMm = b.candidateSpanMm;
        this.reviseRounds = b.reviseRounds;
        this.horizonHours = b.horizonHours;
    }

    /** @return the default configuration */
    public static MimirConfig defaults() {
        return new Builder().build();
    }

    /** @return a builder starting from the defaults */
    public static Builder builder() {
        return new Builder();
    }

    /** @return fraction of available water used before the crop is stressed (0.5 = MAD-50 level) */
    public double stressDepletion() { return stressDepletion; }

    /** @return cost per mm of irrigation */
    public double waterWeight() { return waterWeight; }

    /** @return cost per mm-day of storage below the stress level */
    public double stressWeight() { return stressWeight; }

    /** @return cost per mm lost to drainage */
    public double drainageWeight() { return drainageWeight; }

    /** @return spacing of candidate depths around an anchor, mm */
    public double candidateStepMm() { return candidateStepMm; }

    /** @return how far on each side of an anchor candidates are tried, mm */
    public double candidateSpanMm() { return candidateSpanMm; }

    /** @return maximum propose-verify-revise rounds (the paper uses 3) */
    public int reviseRounds() { return reviseRounds; }

    /** @return rollout horizon in hours (the paper uses 24) */
    public int horizonHours() { return horizonHours; }

    /** Builder; every setter validates its argument. */
    public static final class Builder {
        private double stressDepletion = 0.5;
        private double waterWeight = 1.0;
        private double stressWeight = 2.0;
        private double drainageWeight = 1.0;
        private double candidateStepMm = 1.0;
        private double candidateSpanMm = 5.0;
        private int reviseRounds = 3;
        private int horizonHours = 24;

        private Builder() {
        }

        private static double positive(double v, String name) {
            if (!(v > 0) || Double.isInfinite(v)) {
                throw new IllegalArgumentException(name + " must be positive and finite");
            }
            return v;
        }

        /**
         * @param v requires 0 &lt; v &lt; 1
         * @return this builder
         */
        public Builder stressDepletion(double v) {
            if (!(v > 0 && v < 1)) {
                throw new IllegalArgumentException("stressDepletion must be in (0, 1)");
            }
            stressDepletion = v;
            return this;
        }

        /**
         * @param v requires v &gt; 0
         * @return this builder
         */
        public Builder waterWeight(double v) { waterWeight = positive(v, "waterWeight"); return this; }

        /**
         * @param v requires v &gt; 0
         * @return this builder
         */
        public Builder stressWeight(double v) { stressWeight = positive(v, "stressWeight"); return this; }

        /**
         * @param v requires v &gt; 0
         * @return this builder
         */
        public Builder drainageWeight(double v) { drainageWeight = positive(v, "drainageWeight"); return this; }

        /**
         * @param v requires v &gt; 0
         * @return this builder
         */
        public Builder candidateStepMm(double v) { candidateStepMm = positive(v, "candidateStepMm"); return this; }

        /**
         * @param v requires v &gt; 0
         * @return this builder
         */
        public Builder candidateSpanMm(double v) { candidateSpanMm = positive(v, "candidateSpanMm"); return this; }

        /**
         * @param v requires 0 &lt;= v &lt;= 10
         * @return this builder
         */
        public Builder reviseRounds(int v) {
            if (v < 0 || v > 10) {
                throw new IllegalArgumentException("reviseRounds must be 0..10");
            }
            reviseRounds = v;
            return this;
        }

        /** @return the configuration */
        public MimirConfig build() {
            return new MimirConfig(this);
        }
    }
}
