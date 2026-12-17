package mimir.app;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.ExecutionException;

import mimir.config.MimirConfig;
import mimir.control.DslProposer;
import mimir.control.Proposer;
import mimir.control.WebhookProposer;
import mimir.dsl.Diagnostic;
import mimir.dsl.EvalContext;
import mimir.dsl.Evaluator;
import mimir.dsl.Firing;
import mimir.dsl.LoadResult;
import mimir.dsl.Policy;
import mimir.dsl.PolicyLoader;
import mimir.dsl.Rule;
import mimir.model.EventLog;
import mimir.sim.FarmReport;
import mimir.sim.FarmSimulation;

/**
 * Command-line entry point.
 *
 *   demo                                  Assignment 2: load the 10 rules, show error recovery, evaluate sample days
 *   check FILE                            parse a policy and list its rules and problems
 *   simulate FILE [days] [zones] [budgetMm] [faultRate] [seed]
 *                                         run a concurrent season (uses MIMIR_WEBHOOK_URL if set)
 *   compare [days] [zones] [seed]         run the default, half-dry and daily-top-up policies on the same weather
 *   sample-request                        print one webhook request body (for building the n8n workflow)
 *   serve [port]                          showcase page and API on 127.0.0.1 (default port 8080); MIMIR_BIND and
 *                                         MIMIR_API_KEY open it to a Cloudflare Worker, see docs/DEPLOY.md
 */
public final class MimirApp {

    private static final PrintStream OUT = System.out;

    private MimirApp() {
    }

    /**
     * @param args command and its arguments
     * @throws Exception on I/O failure or a worker failure
     */
    public static void main(String[] args) throws Exception {
        String cmd = args.length == 0 ? "demo" : args[0];
        switch (cmd) {
            case "demo": demo(); break;
            case "check": System.exit(check(Paths.get(arg(args, 1, "policies/default.mimir"))) ? 0 : 1); break;
            case "simulate": simulate(args); break;
            case "compare": compare(args); break;
            case "sample-request": sampleRequest(); break;
            case "serve": serve(Integer.parseInt(arg(args, 1, "8080"))); break;
            default:
                OUT.println("usage: demo | check FILE | simulate FILE [days] [zones] [budgetMm] [faultRate] [seed]"
                        + " | compare [days] [zones] [seed] | sample-request | serve [port]");
                System.exit(2);
        }
    }

    private static void serve(int port) throws IOException {
        String bind = System.getenv("MIMIR_BIND");
        ShowcaseServer server = new ShowcaseServer(new ShowcaseApi(Paths.get("policies")), Paths.get("showcase"), port,
                bind == null || bind.trim().isEmpty() ? "127.0.0.1" : bind.trim(), System.getenv("MIMIR_API_KEY"));
        server.start();
        OUT.println("Mimir showcase running on port " + server.port() + "  (Ctrl+C to stop)");
    }

    private static String arg(String[] args, int i, String fallback) {
        return args.length > i ? args[i] : fallback;
    }

    private static boolean check(Path file) throws IOException {
        LoadResult r = PolicyLoader.loadFile(file);
        OUT.println("Policy " + file + ": " + r.policy().size() + " rule(s) loaded, " + r.diagnostics().size()
                + " problem(s)");
        for (Rule rule : r.policy().rules()) {
            OUT.printf("  line %-3d %-24s priority %-2d WHEN %s THEN %s%n", rule.line(), rule.name(), rule.priority(),
                    rule.condition(), rule.actions());
        }
        for (Diagnostic d : r.diagnostics()) {
            OUT.println("  " + d);
        }
        return !r.hasErrors();
    }

    private static void demo() throws IOException {
        OUT.println("=== 1. Parse the default policy into an AST ===");
        check(Paths.get("policies", "default.mimir"));
        OUT.println();
        OUT.println("=== 2. Error recovery: a policy with four broken rules ===");
        check(Paths.get("policies", "broken.mimir"));
        OUT.println();
        OUT.println("=== 3. Evaluate the 10 rules against sample zone-days ===");
        Policy policy = PolicyLoader.loadFile(Paths.get("policies", "default.mimir")).policy();
        Object[][] days = {
            {"calm mid-season day", 150.0, 0.25, 4.0, 0.0, 12.0, 4.0, "growing"},
            {"dry, half the water used", 135.0, 0.225, 5.0, 0.0, 30.0, 9.0, "growing"},
            {"near wilting, ripening", 93.0, 0.155, 4.5, 0.0, 30.0, 10.0, "ripening"},
            {"hot flowering day, storm on the way", 120.0, 0.20, 7.0, 30.0, 18.0, 7.0, "flowering"},
            {"soil sensor reads 0.95", 140.0, 0.95, 4.0, 0.0, 6.0, 1.0, "seedling"},
        };
        for (Object[] d : days) {
            double storage = (Double) d[1];
            double fc = 180;
            double wp = 90;
            EvalContext ctx = EvalContext.builder()
                    .number("soil", storage).number("moisture", (Double) d[2]).number("full", fc).number("wilting", wp)
                    .number("demand", (Double) d[3]).number("forecast", (Double) d[4])
                    .number("dryness", (fc - storage) / (fc - wp) * 100)
                    .number("room", Math.max(0, fc - storage)).number("used", (Double) d[6])
                    .number("elapsed", (Double) d[5]).category("stage", (String) d[7]).build();
            List<Firing> fired = Evaluator.evaluate(policy, ctx);
            OUT.printf("%n-- %s (soil %.0f mm, dryness %.0f%%, stage %s)%n", d[0], storage,
                    (fc - storage) / (fc - wp) * 100, d[7]);
            if (fired.isEmpty()) {
                OUT.println("   no rule fires");
            }
            for (Firing f : fired) {
                OUT.printf("   %-26s (priority %2d) -> %s%n", f.ruleName(), f.priority(), f.directives());
            }
        }
    }

    private static void simulate(String[] args) throws IOException, InterruptedException, ExecutionException {
        Path file = Paths.get(arg(args, 1, "policies/default.mimir"));
        LoadResult r = PolicyLoader.loadFile(file);
        if (r.hasErrors()) {
            check(file);
            OUT.println("Continuing with the " + r.policy().size() + " valid rule(s).");
        }
        FarmSimulation.Settings s = new FarmSimulation.Settings(Integer.parseInt(arg(args, 3, "4")),
                Integer.parseInt(arg(args, 2, "90")), Long.parseLong(arg(args, 6, "2026")),
                Double.parseDouble(arg(args, 4, "100000")), Double.parseDouble(arg(args, 5, "0.01")));
        DslProposer dsl = new DslProposer(r.policy());
        Proposer proposer = WebhookProposer.fromEnvironment(dsl);
        OUT.println("Proposer: " + (proposer == dsl ? "DSL policy " + file : "webhook " + "(MIMIR_WEBHOOK_URL)"));
        FarmReport report = FarmSimulation.run(proposer, s, MimirConfig.defaults());
        int shown = 0;
        for (EventLog e : report.events()) {
            if (e.zoneId().equals("zone-1") && shown++ < 15) {
                OUT.println(e);
            }
        }
        OUT.println("...");
        OUT.print(report);
    }

    /** Prints one realistic webhook request body, for pinning as test data in n8n. */
    private static void sampleRequest() throws IOException {
        Policy policy = PolicyLoader.loadFile(Paths.get("policies", "default.mimir")).policy();
        mimir.model.ZoneState zone = new mimir.model.ZoneState("zone-1", mimir.model.SoilProfile.LOAM, 135);
        for (int h = 0; h < 24; h++) {
            zone.observe(new mimir.model.TelemetryRecord("zone-1", h, 0.22, 0, h >= 6 && h < 18 ? 0.45 : 0,
                    mimir.model.CropStage.FLOWERING));
        }
        mimir.control.DecisionInput in = mimir.control.DecisionInput.from(zone, 40, MimirConfig.defaults());
        OUT.println(WebhookProposer.request(in, new DslProposer(policy).propose(in)));
    }

    private static void compare(String[] args) throws IOException, InterruptedException, ExecutionException {
        int days = Integer.parseInt(arg(args, 1, "90"));
        int zones = Integer.parseInt(arg(args, 2, "4"));
        long seed = Long.parseLong(arg(args, 3, "2026"));
        OUT.printf("%-13s %12s %12s %12s %10s %12s%n", "policy", "water mm", "drain mm", "stress mm-d", "wilt h", "cost");
        for (String name : new String[] {"default", "half-dry", "daily-top-up"}) {
            Policy p = PolicyLoader.loadFile(Paths.get("policies", name + ".mimir")).policy();
            FarmReport r = FarmSimulation.run(p, new FarmSimulation.Settings(zones, days, seed, 100000, 0.0));
            double drain = 0;
            double stress = 0;
            int wilt = 0;
            for (mimir.sim.ZoneReport z : r.zones()) {
                drain += z.drainageMm();
                stress += z.stressMmDays();
                wilt += z.wiltHours();
            }
            OUT.printf("%-13s %12.1f %12.1f %12.1f %10d %12.1f%n", name, r.totalIrrigationMm(), drain, stress, wilt,
                    r.totalCost());
        }
        OUT.println("Same weather, soil and engine for every policy; only the proposer's rules differ.");
    }
}
