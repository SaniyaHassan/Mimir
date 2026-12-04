package mimir.dsl;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * The fixed vocabulary of the policy language: every variable a rule may read,
 * its unit, and for categorical variables the values it may take.
 */
public final class VariableCatalog {

    /** Whether a variable holds a number or a category label. */
    public enum Kind { NUMERIC, CATEGORY }

    /** Description of one variable. Immutable. */
    public static final class Info {
        private final String name;
        private final Kind kind;
        private final Unit unit;
        private final boolean storageLevel;
        private final Set<String> values;

        private Info(String name, Kind kind, Unit unit, boolean storageLevel, Set<String> values) {
            this.name = name;
            this.kind = kind;
            this.unit = unit;
            this.storageLevel = storageLevel;
            this.values = values;
        }

        /** @return the variable's name as written in policies */
        public String name() { return name; }

        /** @return numeric or categorical */
        public Kind kind() { return kind; }

        /** @return the unit of a numeric variable, {@link Unit#NONE} for categories */
        public Unit unit() { return unit; }

        /** @return true if the variable is a root-zone water level a rule may "water TO" */
        public boolean isStorageLevel() { return storageLevel; }

        /** @return allowed labels of a categorical variable (unmodifiable), empty for numbers */
        public Set<String> values() { return values; }
    }

    /** Crop growth stages, in season order. */
    public static final Set<String> STAGES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("seedling", "growing", "flowering", "ripening")));

    private static final Map<String, Info> VARIABLES;

    static {
        Map<String, Info> m = new LinkedHashMap<>();
        // name in policies        meaning in the paper's water balance
        numeric(m, "soil", Unit.MM, true);        // storage S: water held in the root zone
        numeric(m, "moisture", Unit.NONE, false); // theta: last soil sensor reading (m3/m3)
        numeric(m, "full", Unit.MM, true);        // field capacity fc
        numeric(m, "wilting", Unit.MM, true);     // wilting point wp
        numeric(m, "demand", Unit.MM, false);     // crop evapotranspiration ET of the last day
        numeric(m, "forecast", Unit.MM, false);   // rain forecast for the next 24 h
        numeric(m, "dryness", Unit.PERCENT, false); // depletion of plant-available water
        numeric(m, "room", Unit.MM, false);       // imax: how much the soil can still take
        numeric(m, "used", Unit.MM, false);       // ET since the last watering
        numeric(m, "elapsed", Unit.HOURS, false); // hours since the last watering
        m.put("stage", new Info("stage", Kind.CATEGORY, Unit.NONE, false, STAGES));
        VARIABLES = Collections.unmodifiableMap(m);
    }

    private static void numeric(Map<String, Info> m, String name, Unit unit, boolean level) {
        m.put(name, new Info(name, Kind.NUMERIC, unit, level, Collections.<String>emptySet()));
    }

    private VariableCatalog() {
    }

    /**
     * @param name a variable name
     * @return its description, or null if the language has no such variable
     */
    public static Info lookup(String name) {
        return VARIABLES.get(name);
    }

    /** @return every variable, in a stable documentation order (unmodifiable) */
    public static Map<String, Info> all() {
        return VARIABLES;
    }
}
