# Mímir

Mímir decides how much water each zone of a farm gets every day. A farmer writes the rules in a small policy language; the rules only suggest an amount, and every suggestion is tested against a 24-hour soil-water model before any water is given.

It is a Java 8 version of the deterministic core of *Mímir: Physics-Grounded LLM Agents for Long-Horizon Irrigation Control* (arXiv 2610.02038). Where the paper asks a language model, this version uses an ANTLR-based rule language. It also runs several zones at once, on separate threads, sharing one water budget. Gemini can still be asked as a second opinion, through an n8n webhook.

SE-314 Software Construction semester project, NUST SEECS, BESE 15A: Sheikh Abdullah Bin Zahid, Saniya Hassan and Anosh Javed Mughal.

**Live:** https://45-81-5-253.sslip.io (behind a login; ask the team for it). To run it on your own computer instead, see [Run it yourself](#run-it-yourself).

![A short tour of the web app: home, the policy editor with errors, a season, the comparison and how it works](docs/screens/tour.gif)

## The web app

<table>
<tr>
<td width="50%"><a href="docs/screens/home.png"><img src="docs/screens/home.png" alt="Home page"></a><br><b>Home.</b> What Mímir does, and three ways in.</td>
<td width="50%"><a href="docs/screens/policy-errors.png"><img src="docs/screens/policy-errors.png" alt="Policy editor showing four errors"></a><br><b>Policy.</b> The editor checks as you type. Here <code>broken.mimir</code> has four mistakes: each is listed at its line and column, and the two good rules still load.</td>
</tr>
<tr>
<td><a href="docs/screens/season.png"><img src="docs/screens/season.png" alt="Season page with results and the soil-water chart"></a><br><b>Season.</b> Four zones on four threads, one shared budget. Totals, the soil water of each zone between wilting point and field capacity, and every daily decision.</td>
<td><a href="docs/screens/compare.png"><img src="docs/screens/compare.png" alt="Comparison table against the two baselines"></a><br><b>Compare.</b> Your rules against the paper's two baselines on the same weather and soil.</td>
</tr>
</table>

Click a picture to see it full size. [How it works](docs/screens/how-it-works.png) is the fifth page.

## What happens every day in every zone

```mermaid
flowchart LR
    S[Sensors and forecast] --> P1[Your rules suggest amounts]
    S -. optional .-> P2[Gemini via n8n suggests one]
    P1 --> R[Repair each suggestion<br/>at most 3 rounds]
    P2 --> R
    R --> T[Try each on a 24 h<br/>soil-water model]
    T --> C[Pick the fewest violations,<br/>then the lowest cost]
    C --> K[Cap to the room<br/>left in the soil]
    K --> B[(Shared water budget<br/>under a lock)]
```

No rule can overwater a zone: whatever it asks for is cut to the room left in the soil. If Gemini is slow, down or answers nonsense, the day falls back to the rules.

## Results

Same weather, soil and engine for all three; only the rules change (90 days, 4 zones, `evidence/06-policy-comparison.txt`).

| Policy | Water mm | Drainage mm | Crop stress mm-days | Hours at wilting | Season cost |
| --- | ---: | ---: | ---: | ---: | ---: |
| **Mímir default (10 rules)** | 1314.0 | 24.0 | 361.4 | 0 | **2060.8** |
| Daily top-up (ET-Replace) | 1350.3 | 48.7 | 1726.8 | 0 | 4852.5 |
| Half dry (MAD-50) | 1325.4 | 39.7 | 2871.6 | 0 | 7108.3 |

With about the same water, the default rules keep the crop far less stressed. These numbers come from synthetic weather and our own cost weights (all listed in `docs/ASSUMPTIONS.md`), so they are not comparable with the paper's tables.

## Run it yourself

You need a JDK. ANTLR 4.9.3 and JUnit 5 are in `lib/`, so nothing else has to be installed.

<details open>
<summary><b>macOS or Linux</b></summary>

`run.sh` needs JDK 9 or newer (it compiles with `--release 8`). It uses `JAVA_HOME`, else Homebrew's `openjdk@17` (`brew install openjdk@17`), else `java` on PATH.

```bash
./run.sh                                        # generate the parser, compile, run all tests with -ea
./run.sh app serve 8080                         # the web app at http://127.0.0.1:8080/
./run.sh app check policies/broken.mimir        # list rules and problems in one policy file
./run.sh app simulate policies/default.mimir 90 4
./run.sh app compare 90 4
```
</details>

<details>
<summary><b>Windows (PowerShell)</b></summary>

`run.ps1` uses the JDK 8 in `Labs/Lab4/jdk8` if it is there, otherwise `JAVA_HOME`, otherwise `java` and `javac` from PATH.

```powershell
.\run.ps1                                   # generate the parser, compile, run all tests with -ea
.\run.ps1 test -EvidencePath evidence\x.txt # same, and save the output
.\run.ps1 app demo                          # Assignment 2 demo: parse, error recovery, evaluate 10 rules
.\run.ps1 app check policies\default.mimir  # list rules and problems in one policy file
.\run.ps1 app simulate policies\default.mimir 90 4      # 90-day season, 4 zones on 4 threads
.\run.ps1 app compare 90 4                  # default vs MAD-50 vs ET-Replace on the same weather
.\run.ps1 app sample-request                # one webhook request body (for n8n)
.\run.ps1 app serve 8080                    # the web app at http://127.0.0.1:8080/
```
</details>

<details>
<summary><b>Eclipse</b></summary>

File > Import > Existing Projects into Workspace, then choose this folder. Run `run.ps1 build` or `run.sh build` once first: it generates the ANTLR parser into `build/gen`, which the project uses as a source folder. Run tests and the app with `-ea` in the VM arguments.
</details>

<details>
<summary><b>Asking Gemini instead of the rules</b></summary>

Import `n8n/mimir-farmer.workflow.json` into n8n, add a Gemini key there, and start the app with `MIMIR_WEBHOOK_URL` (and `MIMIR_WEBHOOK_TOKEN` if the webhook checks one). Then open "Ask Gemini instead" on the Season page. A run is limited to 120 zone-days. The request and reply format is in `docs/WEBHOOK.md`.
</details>

The suite has 144 test methods in 11 classes. `ConcurrencyTest.budgetIsNeverOverdrawnUnderContention` repeats 20 times, so a full run executes 163 tests (`evidence/14-green-action-positions.txt`).

By default the server listens on 127.0.0.1 only, refuses requests from other sites and caps a policy at 64 KB. How the live site is set up (Docker, Caddy, the login and the firewall) is in `docs/DEPLOY.md`.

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

<details>
<summary><b>Where each course requirement is met</b></summary>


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
| Git flow and PR reviews | one branch per piece of work, merged through pull requests #1–#7 and #9–#11 (see [Git history](#git-history)). Peer reviews on the pull requests are still to be added. |

</details>

<details>
<summary><b>Where things are in the code</b></summary>


| Path | Contents |
| --- | --- |
| `grammar/Mimir.g4` | The policy language grammar |
| `policies/` | `default.mimir` (the 10 rules), `broken.mimir` (error-recovery demo), the paper baselines MAD-50 and ET-Replace as `half-dry.mimir` and `daily-top-up.mimir` |
| `src/mimir/dsl` | AST (`Expr`, `Condition`, `Action`, `Rule`, `Policy`), `AstBuilder` (ANTLR visitor), `SemanticChecker`, `PolicyLoader` (per-rule error recovery), `Evaluator` (interpreter) |
| `src/mimir/model` | `TelemetryRecord` and `EventLog` (immutable), `ZoneState` (ADT with AF/RI/`checkRep`), `SoilProfile`, `CropStage` |
| `src/mimir/physics` | `WaterBalance` (paper Eqs. 19–24), `Rollout` (24 h forward simulation, cost and violations) |
| `src/mimir/control` | `DecisionInput`, `Proposer`, `DslProposer`, `WebhookProposer` (n8n), `DecisionEngine` (revise → candidates → select → gate) |
| `src/mimir/sim` | `WaterBudget` (lock-protected shared ADT), `ZoneAgentWorker` (one thread per zone), `EventJournal` (BlockingQueue message passing), `FarmSimulation` |
| `src/mimir/app` | `MimirApp` (command line), `ShowcaseServer` and `ShowcaseApi` (the web server and its JSON API) |
| `showcase/` | `index.html`, the web app: five sections in one file, fonts embedded |
| `deploy/` | `contabo-setup.sh` (the live server), `oracle-setup.sh` (an earlier option) |
| `worker/` | A Cloudflare Worker front end (an earlier deployment option, kept with its tests) |
| `n8n/` | `mimir-farmer.workflow.json`, the Gemini workflow for the webhook proposer |
| `test/` | JUnit 5 tests, organized by partition |
| `evidence/` | Saved test runs, the Assignment 2 demo output and the policy comparison |
| `docs/` | `ASSUMPTIONS.md`, `WEBHOOK.md` (n8n contract), `BUGLOG.md`, `DEPLOY.md`, `TEAM-SPLIT.md`, `screens/` (the pictures in this file), `uml/` (5 diagrams, drawn by `tools/uml.py`) |
| `tools/` | `build_report.py` (Assignment 2 report), `uml.py` (the UML diagrams) |

</details>

## Git history

Every piece of work went through a branch and a pull request on this repository.

| PR | Who | What |
| --- | --- | --- |
| #1 | Saniya | Zone state, soil physics and the water balance |
| #2 | Anosh | Webhook, web app and deployment |
| #3 | Saniya | Decision engine, proposer interface and the DSL proposer |
| #4 | Abdullah | VS Code extension, UML, evidence and assumptions |
| #5 | Abdullah | macOS build script and docs |
| #6 | Abdullah | Concurrent zone workers, shared water budget, event journal |
| #7 | Abdullah | Errors point at the exact token (test-first) |
| #8 | Saniya | Sand and clay soil profiles (open) |
| #9–#11 | Abdullah | The web app for the hosted site and its design |

Peer reviews on the pull requests are still to be added.
