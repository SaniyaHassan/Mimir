# Mímir: SE-314 semester project and Assignment 2

This is a Java 8 implementation of the deterministic core of *Mímir: Physics-Grounded LLM Agents for Long-Horizon Irrigation Control* (arXiv 2610.02038). In place of the paper's LLM proposer, it uses an ANTLR-based irrigation policy language. It also adds concurrent field zones that share one water budget.

## Build and run

You need a JDK 8 or newer, and Windows PowerShell for `run.ps1` (on macOS or Linux, use `run.sh`, below). The script uses the JDK 8 in `Labs/Lab4/jdk8` if it is there, otherwise `JAVA_HOME`, otherwise `java` and `javac` from PATH. ANTLR 4.9.3 and JUnit 5 are in `lib/`.

**Eclipse:** File > Import > Existing Projects into Workspace, then choose this folder. Run `.\run.ps1 build` once first. It generates the ANTLR parser into `build/gen`, which the project uses as a source folder. Run tests and the app with `-ea` in the VM arguments.

```powershell
.\run.ps1                                   # generate the parser, compile, run all tests with -ea
.\run.ps1 test -EvidencePath evidence\x.txt # same, and save the output
.\run.ps1 app demo                          # Assignment 2 demo: parse, error recovery, evaluate 10 rules
.\run.ps1 app check policies\default.mimir  # list rules and problems in one policy file
.\run.ps1 app simulate policies\default.mimir 90 4      # 90-day season, 4 zones on 4 threads
.\run.ps1 app compare 90 4                  # default vs MAD-50 vs ET-Replace on the same weather
.\run.ps1 app sample-request                # one webhook request body (for n8n)
.\run.ps1 app serve 8080                    # the showcase page at http://127.0.0.1:8080/
```

**macOS / Linux:** `run.sh` takes the same commands, with `/` in paths. It needs JDK 9 or newer (it compiles with `--release 8`) and uses `JAVA_HOME`, else Homebrew's `openjdk@17` (`brew install openjdk@17`), else `java` on PATH.

```bash
./run.sh                                    # all tests with -ea
./run.sh app simulate policies/default.mimir 90 4
./run.sh app serve 8080
```

The suite has 144 test methods in 11 classes. `ConcurrencyTest.budgetIsNeverOverdrawnUnderContention` repeats 20 times, so a full run executes 163 tests (`evidence/14-green-action-positions.txt`).

## Showcase page

```powershell
.\run.ps1 app serve 8080
```

Open http://127.0.0.1:8080/. The page has four parts:

- **Policy editor.** Type or load a policy. It is checked as you type: the rule count, and each problem with its line and column. A broken rule never stops the others from loading.
- **Season.** Runs a concurrent season (zones on separate threads, one shared water budget) with your rules. It shows water, drainage, stress, wilting hours and cost, a soil-water chart per zone between the wilting point and field capacity, and the water granted each day.
- **Comparison.** Runs your policy next to the paper's two baselines on identical weather.
- **Daily decisions.** Every decision for one zone: the soil level, what was asked for, what was granted, and which rules fired.

The server listens on 127.0.0.1 only, refuses requests from other sites, and caps a policy at 64 KB. To let n8n decide instead of the rules, set `MIMIR_WEBHOOK_URL` and tick the webhook box on the page (at most 120 zone-days per run). The page uses the Archivo and IBM Plex fonts (SIL Open Font License), embedded in the file so it needs nothing from outside.

## Layout

| Path | Contents |
| --- | --- |
| `grammar/Mimir.g4` | The policy language grammar |
| `policies/` | `default.mimir` (the 10 rules), `broken.mimir` (error-recovery demo), the paper baselines MAD-50 and ET-Replace as `half-dry.mimir` and `daily-top-up.mimir` |
| `src/mimir/dsl` | AST (`Expr`, `Condition`, `Action`, `Rule`, `Policy`), `AstBuilder` (ANTLR visitor), `SemanticChecker`, `PolicyLoader` (per-rule error recovery), `Evaluator` (interpreter) |
| `src/mimir/model` | `TelemetryRecord` and `EventLog` (immutable), `ZoneState` (ADT with AF/RI/`checkRep`), `SoilProfile`, `CropStage` |
| `src/mimir/physics` | `WaterBalance` (paper Eqs. 19–24), `Rollout` (24 h forward simulation, cost and violations) |
| `src/mimir/control` | `DecisionInput`, `Proposer`, `DslProposer`, `WebhookProposer` (n8n), `DecisionEngine` (revise → candidates → select → gate) |
| `src/mimir/sim` | `WaterBudget` (lock-protected shared ADT), `ZoneAgentWorker` (one thread per zone), `EventJournal` (BlockingQueue message passing), `FarmSimulation` |
| `src/mimir/app` | `MimirApp` (command line), `ShowcaseServer` and `ShowcaseApi` (local web server and its JSON) |
| `showcase/` | `index.html`, the showcase page. One file, no internet needed |
| `n8n/` | `mimir-farmer.workflow.json`, the Gemini workflow for the webhook proposer |
| `test/` | JUnit 5 tests, organized by partition |
| `evidence/` | Saved test runs, the Assignment 2 demo output and the policy comparison |
| `docs/` | `ASSUMPTIONS.md`, `WEBHOOK.md` (n8n contract), `BUGLOG.md`, `DEPLOY.md`, `TEAM-SPLIT.md`, `uml/` (5 diagrams, drawn by `tools/uml.py`) |
| `tools/` | `build_report.py` (Assignment 2 report), `uml.py` (the UML diagrams) |

## The policy language

```
RULE <word or "title"> WHEN <condition> THEN <action> {, <action>} [PRIORITY 1..10]
condition : NOT c | c AND c | c OR c | (c) | expr <op> expr | expr BETWEEN expr AND expr | stage = <label>
expr      : number [mm|%|h] | variable | expr (+ - * /) expr | -expr | (expr)
action    : water TO full|wilting|soil | water <expr mm> | hold | failsafe | warn "<text>"
```

Variables: `soil moisture full wilting demand forecast dryness room used elapsed stage`.
Stages: `seedling growing flowering ripening`.

| Word | Paper | Meaning |
| --- | --- | --- |
| `soil` | S | water in the root zone, mm |
| `full`, `wilting` | fc, wp | field capacity and wilting point, mm |
| `dryness` | depletion | share of plant-available water used, % |
| `room` | imax | most water the soil can take today, mm |
| `demand` | ET | crop water use over the last 24 h, mm |
| `used` | ET since last | crop water use since the last watering, mm |
| `forecast` | rain | rain forecast for the next 24 h, mm |
| `elapsed` | — | hours since the last watering |
| `moisture` | θ | raw soil sensor reading |

`hold` asks for no water today. `failsafe` hands the day to the automatic safe controller.

A syntax highlighter for VS Code is in `editor/vscode-mimir` (see its README). It is also on the
VS Code Marketplace: search **Mimir Policy Language**, or run
`code --install-extension mimir-abdullah.mimir-policy-language`.

Rules only **propose**. Each day the engine:
1. repairs every proposal against the water-balance model (at most 3 rounds);
2. simulates the candidates over 24 h;
3. picks the one with the fewest violations, then the lowest cost;
4. clamps it to `[0, room]`.

As a result, no rule can overwater a zone.

## Course requirements and where they are met

| Requirement | Where |
| --- | --- |
| Javadoc with pre- and postconditions | every public method; for example `ZoneState.observe`, `DecisionEngine.decide`, `WaterBudget.reserve` |
| Immutability and defensive copying | `TelemetryRecord`, `EventLog`, `Policy`, `Rule`, `Proposal`, `DecisionInput` |
| Test-first and partitioning | `test/**` (partitions listed at the top of each class). Tests were written before each slice, and the first runs failed to compile because there was no implementation yet. Those red outputs weren't saved to files. Green runs are in `evidence/02-*` and `evidence/04-*`. |
| Recursion with a termination argument | `DecisionEngine.revise` (bounded rounds), `Evaluator` (structural recursion over the AST) |
| ADTs with AF, RI and `checkRep` | `ZoneState`, `WaterBudget`, `Policy` |
| Rep-exposure tests | `ZoneStateTest.historyReturnedToCallerCannotChangeTheZone`, `ModelTest.eventLog*`, `PolicyLoaderTest.returnedRuleListCannotBeModified` |
| ANTLR grammar, AST and visitor | `grammar/Mimir.g4`, `AstBuilder`, the visitors in `SemanticChecker` and `Evaluator` |
| Syntax error recovery | `PolicyLoader`: lexing once, splitting at `RULE`, parsing each rule on its own; `policies/broken.mimir` |
| Shared-memory and message-passing concurrency | `WaterBudget` (ReentrantLock), `EventJournal` (BlockingQueue) |
| Thread-safety argument and test | class comments on `WaterBudget`, `EventJournal`, `ZoneAgentWorker`; `ConcurrencyTest` (16 threads, repeated 20 times) |
| DSL execution engine | `DslProposer` + `DecisionEngine` running inside each `ZoneAgentWorker` |
| Bug-fix sprint | `docs/BUGLOG.md`: two real bugs (an impossible soil reading accepted as valid; storage frozen while the sensor was dead), both reproduced with `checkRep` assertions and failing tests, with evidence `07`–`10` |
| UML | `docs/uml/`: AST, language pipeline, controller, concurrency, and a sequence diagram of one zone-day |
| Git flow and PR reviews | team repository https://github.com/SaniyaHassan/Mimir: one branch per part (`feature/engine`, `feature/engine-decisions`, `part3-integration`, `feature/dsl`), merged through pull requests #1–#4. Each part's owner wrote its commits. Peer reviews on the pull requests are still to be added. |
