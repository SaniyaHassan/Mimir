package mimir.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import mimir.config.MimirConfig;
import mimir.control.DslProposer;
import mimir.control.Proposer;
import mimir.control.WebhookProposer;
import mimir.dsl.Diagnostic;
import mimir.dsl.LoadResult;
import mimir.dsl.Policy;
import mimir.dsl.PolicyLoader;
import mimir.dsl.Rule;
import mimir.model.EventLog;
import mimir.model.SoilProfile;
import mimir.sim.FarmReport;
import mimir.sim.FarmSimulation;
import mimir.sim.ZoneReport;

/**
 * The JSON behind the showcase page. Every method returns a complete JSON document and
 * throws {@link IllegalArgumentException} for settings the page should not have sent.
 */
public final class ShowcaseApi {

    /** Most zones the page may ask for; keeps one request quick. */
    static final int MAX_ZONES = 8;
    /** Most zone-days when the webhook is on, because each one is a call to the service. */
    static final int MAX_WEBHOOK_CALLS = 120;
    private static final String[] BUILT_IN = {"default", "half-dry", "daily-top-up"};

    private final Path policyDir;

    /**
     * @param policyDir folder with the bundled .mimir files, non-null
     */
    public ShowcaseApi(Path policyDir) {
        if (policyDir == null) {
            throw new IllegalArgumentException("null policy folder");
        }
        this.policyDir = policyDir;
    }

    /**
     * @return every bundled policy file as {name, source}, sorted by name
     */
    public String policies() {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> dir = Files.newDirectoryStream(policyDir, "*.mimir")) {
            for (Path p : dir) {
                files.add(p);
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot read the policy folder", e);
        }
        Collections.sort(files, Comparator.comparing(p -> p.getFileName().toString()));
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < files.size(); i++) {
            String file = files.get(i).getFileName().toString();
            try {
                String source = new String(Files.readAllBytes(files.get(i)), StandardCharsets.UTF_8);
                sb.append(i > 0 ? "," : "").append("{\"name\":").append(Json.quote(file.substring(0, file.length() - 6)))
                        .append(",\"source\":").append(Json.quote(source)).append('}');
            } catch (IOException e) {
                throw new IllegalStateException("cannot read " + file, e);
            }
        }
        return sb.append(']').toString();
    }

    /**
     * @param source policy text, non-null
     * @return the rules that loaded and the problems found, with line and column
     */
    public String check(String source) {
        LoadResult r = PolicyLoader.load(source);
        StringBuilder sb = new StringBuilder("{\"rulesLoaded\":").append(r.policy().size()).append(",\"rules\":[");
        boolean first = true;
        for (Rule rule : r.policy().rules()) {
            sb.append(first ? "" : ",").append("{\"name\":").append(Json.quote(rule.name()))
                    .append(",\"line\":").append(rule.line()).append(",\"priority\":").append(rule.priority())
                    .append(",\"when\":").append(Json.quote(String.valueOf(rule.condition())))
                    .append(",\"then\":").append(Json.quote(String.valueOf(rule.actions()))).append('}');
            first = false;
        }
        sb.append("],\"diagnostics\":").append(diagnostics(r)).append('}');
        return sb.toString();
    }

    /**
     * Runs one concurrent season and returns per-zone totals and every daily decision.
     *
     * @param source policy text, non-null
     * @param params days, zones, budget, fault, seed and webhook; any may be missing
     * @return the season as JSON
     * @throws IllegalArgumentException if a setting is malformed or out of range
     * @throws InterruptedException if the run is interrupted
     * @throws ExecutionException if a zone worker fails
     */
    public String simulate(String source, Map<String, String> params) throws InterruptedException, ExecutionException {
        FarmSimulation.Settings settings = settings(params);
        int days = (int) number(params, "days", 90);
        int zones = (int) number(params, "zones", 4);
        LoadResult loaded = PolicyLoader.load(source);
        DslProposer dsl = new DslProposer(loaded.policy());
        Proposer proposer = dsl;
        if ("1".equals(params.get("webhook"))) {
            proposer = WebhookProposer.fromEnvironment(dsl);
            if (proposer == dsl) {
                throw new IllegalArgumentException("MIMIR_WEBHOOK_URL is not set, so the webhook cannot be used");
            }
            if (days * zones > MAX_WEBHOOK_CALLS) {
                throw new IllegalArgumentException("with the webhook on, days x zones must be at most "
                        + MAX_WEBHOOK_CALLS);
            }
        }
        FarmReport report = FarmSimulation.run(proposer, settings, MimirConfig.defaults());
        List<EventLog> events = new ArrayList<>(report.events());
        Collections.sort(events, Comparator.comparingInt(EventLog::day).thenComparing(EventLog::zoneId));

        StringBuilder sb = new StringBuilder("{\"days\":").append(days);
        sb.append(",\"proposer\":").append(Json.quote(proposer == dsl ? "dsl" : "webhook"));
        sb.append(",\"bands\":{\"fullMm\":").append(Json.number(SoilProfile.LOAM.fcMm()))
                .append(",\"wiltingMm\":").append(Json.number(SoilProfile.LOAM.wpMm())).append('}');
        sb.append(",\"rulesLoaded\":").append(loaded.policy().size());
        sb.append(",\"diagnostics\":").append(diagnostics(loaded));
        sb.append(",\"totals\":{\"waterMm\":").append(Json.number(report.totalIrrigationMm()))
                .append(",\"cost\":").append(Json.number(report.totalCost()))
                .append(",\"budgetUsedMm\":").append(Json.number(report.budgetUsedMm())).append('}');
        sb.append(",\"zones\":[");
        boolean first = true;
        for (ZoneReport z : report.zones()) {
            sb.append(first ? "" : ",").append("{\"id\":").append(Json.quote(z.zoneId()))
                    .append(",\"irrigationMm\":").append(Json.number(z.irrigationMm()))
                    .append(",\"drainageMm\":").append(Json.number(z.drainageMm()))
                    .append(",\"stressMmDays\":").append(Json.number(z.stressMmDays()))
                    .append(",\"wiltHours\":").append(z.wiltHours())
                    .append(",\"sensorFaults\":").append(z.sensorFaults())
                    .append(",\"finalStorageMm\":").append(Json.number(z.finalStorageMm()))
                    .append(",\"cost\":").append(Json.number(z.cost())).append('}');
            first = false;
        }
        sb.append("],\"events\":[");
        first = true;
        for (EventLog e : events) {
            sb.append(first ? "" : ",").append("{\"zone\":").append(Json.quote(e.zoneId()))
                    .append(",\"day\":").append(e.day())
                    .append(",\"storageMm\":").append(Json.number(e.storageMm()))
                    .append(",\"imaxMm\":").append(Json.number(e.imaxMm()))
                    .append(",\"chosenMm\":").append(Json.number(e.chosenMm()))
                    .append(",\"grantedMm\":").append(Json.number(e.grantedMm()))
                    .append(",\"source\":").append(Json.quote(e.source()))
                    .append(",\"fired\":").append(Json.strings(e.firedRules()))
                    .append(",\"alerts\":").append(Json.strings(e.alerts())).append('}');
            first = false;
        }
        return sb.append("]}").toString();
    }

    /**
     * Runs the bundled policies, and optionally the user's own, on identical weather.
     *
     * @param ownSource the user's policy text, or null or blank to leave it out
     * @param params days, zones and seed; any may be missing
     * @return one row per policy as JSON
     * @throws IllegalArgumentException if a setting is malformed or out of range
     * @throws InterruptedException if the run is interrupted
     * @throws ExecutionException if a zone worker fails
     */
    public String compare(String ownSource, Map<String, String> params) throws InterruptedException, ExecutionException {
        FarmSimulation.Settings settings = new FarmSimulation.Settings(zones(params), (int) number(params, "days", 90),
                (long) number(params, "seed", 2026), 100000, 0.0);
        List<String> names = new ArrayList<>();
        List<Policy> policies = new ArrayList<>();
        for (String name : BUILT_IN) {
            try {
                policies.add(PolicyLoader.loadFile(policyDir.resolve(name + ".mimir")).policy());
                names.add(name);
            } catch (IOException e) {
                throw new IllegalStateException("missing bundled policy " + name, e);
            }
        }
        if (ownSource != null && !ownSource.trim().isEmpty()) {
            policies.add(PolicyLoader.load(ownSource).policy());
            names.add("your policy");
        }
        StringBuilder sb = new StringBuilder("{\"rows\":[");
        for (int i = 0; i < policies.size(); i++) {
            FarmReport r = FarmSimulation.run(policies.get(i), settings);
            double drain = 0;
            double stress = 0;
            int wilt = 0;
            for (ZoneReport z : r.zones()) {
                drain += z.drainageMm();
                stress += z.stressMmDays();
                wilt += z.wiltHours();
            }
            sb.append(i > 0 ? "," : "").append("{\"name\":").append(Json.quote(names.get(i)))
                    .append(",\"waterMm\":").append(Json.number(r.totalIrrigationMm()))
                    .append(",\"drainageMm\":").append(Json.number(drain))
                    .append(",\"stressMmDays\":").append(Json.number(stress))
                    .append(",\"wiltHours\":").append(wilt)
                    .append(",\"cost\":").append(Json.number(r.totalCost())).append('}');
        }
        return sb.append("]}").toString();
    }

    private static FarmSimulation.Settings settings(Map<String, String> params) {
        return new FarmSimulation.Settings(zones(params), (int) number(params, "days", 90),
                (long) number(params, "seed", 2026), number(params, "budget", 100000), number(params, "fault", 0.01));
    }

    private static int zones(Map<String, String> params) {
        double z = number(params, "zones", 4);
        if (z < 1 || z > MAX_ZONES) {
            throw new IllegalArgumentException("zones must be between 1 and " + MAX_ZONES);
        }
        return (int) z;
    }

    private static double number(Map<String, String> params, String key, double fallback) {
        String v = params.get(key);
        if (v == null || v.trim().isEmpty()) {
            return fallback;
        }
        try {
            double d = Double.parseDouble(v.trim());
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new NumberFormatException();
            }
            return d;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " must be a number");
        }
    }

    private static String diagnostics(LoadResult r) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Diagnostic d : r.diagnostics()) {
            sb.append(first ? "" : ",").append("{\"kind\":").append(Json.quote(d.kind().name().toLowerCase()))
                    .append(",\"line\":").append(d.line()).append(",\"column\":").append(d.column())
                    .append(",\"message\":").append(Json.quote(d.message())).append('}');
            first = false;
        }
        return sb.append(']').toString();
    }
}
