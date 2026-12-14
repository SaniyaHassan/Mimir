# Mímir: splitting the project three ways

Mímir is a Java 8 implementation of the deterministic core of *Mímir: Physics-Grounded LLM Agents for Long-Horizon Irrigation Control* (arXiv 2610.02038). Our twist: an ANTLR-based **irrigation policy language** replaces the paper's LLM proposer, several **field zones run concurrently** and share one water budget, and an optional **n8n workflow** brings an LLM back in as a second proposer.

Everyone gets the whole project (the zip) and one of the three parts below. Each part is a complete piece of the system that one person can explain end to end. Each section is written so it can be sent on its own.

| Part | Owner area | Source it covers | Tests it covers |
| --- | --- | --- | --- |
| **1** | The policy language | `grammar/`, `src/mimir/dsl/` (about 1,900 lines), `policies/`, `editor/` | `PolicyLoaderTest`, `EvaluatorTest` |
| **2** | Engine, physics, concurrent simulation | `src/mimir/model`, `physics`, `config`, `sim`, and the decision engine in `control` (about 1,950 lines) | `ModelTest`, `ZoneStateTest`, `WaterBalanceTest`, `DecisionEngineTest`, `ConcurrencyTest` |
| **3** | Webhook, web app, deployment | `src/mimir/app`, `WebhookProposer`, `showcase/`, `worker/`, `n8n/`, `Dockerfile` (about 1,600 lines plus deployment) | `ShowcaseApiTest`, `ShowcaseKeyTest`, `ShowcaseServerTest`, `WebhookProposerTest`, `worker/test` |

## Who has which part

| Person | Part |
| --- | --- |
| Abdullah | Part 1: the policy language |
| Saniya | Part 2: engine, physics and the concurrent simulation |
| Anosh | Part 3: webhook, web app and deployment |

To swap two people, change this table and nothing else. The parts do not depend on who owns them.

## How the parts connect

```
Part 1                         Part 2                              Part 3
policy text ──> Policy ──> DslProposer ──> DecisionEngine ──> FarmSimulation ──> FarmReport ──> ShowcaseApi ──> web page
 (language)    (rules)     (a Proposer)    (verify, pick, cap)  (threads, budget)               (JSON)          (Worker)
                                 ^
                                 └── WebhookProposer (Part 3) is a second Proposer that asks n8n
```

The contracts between parts. Do not change these without telling the other two.

| From | To | Contract |
| --- | --- | --- |
| Part 1 → Part 2 | `PolicyLoader.load(String)` returns a `LoadResult` (a `Policy` plus `Diagnostic`s). `Evaluator.evaluate(Policy, EvalContext)` returns the `Firing`s. `VariableCatalog` lists the variables a rule may use. | `DslProposer` turns firings into a `Proposal` |
| Part 2 → Part 3 | `Proposer` and `Proposal` (the interface any proposer implements), `FarmSimulation.run(Proposer, Settings, MimirConfig)`, `FarmReport` and `ZoneReport`, `EventLog` | `WebhookProposer` implements `Proposer`; `ShowcaseApi` turns a `FarmReport` into JSON |

## Everyone: build and run

You need Windows PowerShell and a JDK 8 or newer (`JAVA_HOME` is used if `Labs/Lab4/jdk8` is not next to the project). ANTLR 4.9.3 and JUnit 5 are in `lib/`.

```powershell
.\run.ps1                                 # generate the parser, compile, run every test with assertions on
.\run.ps1 app demo                        # Assignment 2 demo
.\run.ps1 app compare 90 4                # default rules against the paper's two baselines
.\run.ps1 app serve 8080                  # the web page at http://127.0.0.1:8080/
```

The full-project README is `README.md`. The paper's equations and our assumptions are in `docs/ASSUMPTIONS.md`.

---

# Part 1: The policy language

## What it is

A small language for writing irrigation rules, for example:

```
RULE "Half dry, fill it up" WHEN dryness >= 50 % THEN water TO full
RULE "Rain on the way"      WHEN forecast >= 10 mm THEN hold
RULE "Sensor check"         WHEN NOT moisture BETWEEN 0 AND 0.6 THEN failsafe, warn "soil sensor out of range" PRIORITY 1
```

This part is what Assignment 2 asks for: the language, its syntax, its AST, error handling, and at least ten rules.

## Files you own

| Path | What is in it |
| --- | --- |
| `grammar/Mimir.g4` | The ANTLR grammar: rules, conditions, expressions, actions, units |
| `src/mimir/dsl/AstBuilder.java` | ANTLR visitor that builds the AST from the parse tree |
| `src/mimir/dsl/Expr.java`, `Condition.java`, `Action.java`, `Directive.java`, `Rule.java`, `Policy.java` | The immutable AST |
| `src/mimir/dsl/SemanticChecker.java`, `VariableCatalog.java`, `Unit.java` | Meaning checks: unknown variable, wrong unit, bad priority |
| `src/mimir/dsl/PolicyLoader.java`, `LoadResult.java`, `Diagnostic.java` | Loading with **per-rule error recovery**: one broken rule never stops the others |
| `src/mimir/dsl/Evaluator.java`, `EvalContext.java`, `Firing.java` | The interpreter: which rules fire for a given zone state |
| `policies/` | `default.mimir` (the 10 rules), `broken.mimir` (error-recovery demo), the paper's two baselines `half-dry.mimir` and `daily-top-up.mimir` |
| `editor/vscode-mimir/` | VS Code syntax highlighting, snippets and language configuration for `.mimir` files |
| `docs/uml/1-ast-class-diagram.png`, `2-language-pipeline.png` | The two diagrams for this part |
| `evidence/02-green-dsl.txt`, `05-assignment2-demo.txt` | Saved test and demo output |

Tests: `test/mimir/dsl/PolicyLoaderTest.java` (loading, syntax errors, recovery) and `EvaluatorTest.java` (rule evaluation, priorities, units).

## Run it

```powershell
.\run.ps1 app check policies\default.mimir    # lists the 10 rules and any problems
.\run.ps1 app check policies\broken.mimir     # shows line:column errors while the good rules still load
.\run.ps1 app demo                            # the Assignment 2 demo
```

## Be ready to explain

- The pipeline: text, lexer and parser (ANTLR), `AstBuilder` (visitor), AST, `SemanticChecker`, `Evaluator`. Diagram 2 shows it.
- Why the AST is **immutable** and how the visitor pattern keeps the evaluator separate from the grammar.
- **Error recovery:** how a bad rule becomes a `Diagnostic` with line and column, and the others still load.
- Priorities and what happens when several rules fire; what `failsafe` does.
- Units (`mm`, `%`, `h`) and why `dryness >= 50 mm` is rejected.
- The test partitions in `PolicyLoaderTest` (valid, syntax error, semantic error, empty input).

## Your own work to commit

Pick real changes and commit them yourself on your branch. For example: add two new rules and the tests for them, add a partition the tests do not cover yet, or improve one error message and test it.

---

# Part 2: Engine, physics and the concurrent simulation

## What it is

The part that decides how much water a zone gets and simulates a whole season. A zone's soil is modelled as a tank (the paper's equations 19 to 24). Each day the **decision engine** takes the rules' suggestions, checks each one with a 24-hour physics simulation, picks the best and caps it to what the soil can take. Several zones run at the same time on separate threads and share one water budget.

## Files you own

| Path | What is in it |
| --- | --- |
| `src/mimir/model/` | `ZoneState` (an abstract data type with an abstraction function and rep invariant), `TelemetryRecord`, `EventLog`, `SoilProfile`, `CropStage` |
| `src/mimir/physics/` | `WaterBalance` (the equations), `Rollout` (24-hour forward simulation and cost), `Forcing`, `RolloutResult` |
| `src/mimir/config/MimirConfig.java` | Cost weights and thresholds |
| `src/mimir/control/` | `Proposer` and `Proposal` (the interface and its result), `DslProposer`, `DecisionEngine` (revise, candidates, select, gate), `DecisionInput`, `Decision` |
| `src/mimir/sim/` | `FarmSimulation`, `ZoneAgentWorker` (one thread per zone), `WaterBudget` (lock-protected shared state), `EventJournal` (a blocking queue), `FieldSimulator`, `WeatherGenerator`, `FarmReport`, `ZoneReport` |
| `docs/ASSUMPTIONS.md`, `docs/BUGLOG.md` | Where we departed from the paper, and the two real bugs we found and fixed |
| `docs/uml/3-controller-class-diagram.png`, `4-concurrency-class-diagram.png`, `5-sequence-zone-day.png` | The three diagrams for this part |
| `evidence/04`, `06`, `07` to `10` | The full test run, the policy comparison, and the bug evidence (red then green) |

Tests: `ModelTest`, `ZoneStateTest`, `WaterBalanceTest`, `DecisionEngineTest` and `ConcurrencyTest` under `test/mimir/`.

## Run it

```powershell
.\run.ps1 app simulate policies\default.mimir 60 4     # 60 days, 4 zones on 4 threads
.\run.ps1 app compare 90 4                             # same weather for every policy
```

## Be ready to explain

- The water balance in plain words: soil water, field capacity, wilting point, drainage, crop use, rain.
- The engine's steps and why a bad suggestion can never overwater: the verify, select and gate steps.
- `ZoneState` as an ADT: the abstraction function, the representation invariant, and what `checkRep` guards.
- Sensor faults: a reading outside the valid range is a fault and the soil level is estimated instead.
- **Concurrency:** one thread per zone, `WaterBudget` as the only shared mutable object and how its lock works, the journal as message passing, and why a run with the same seed gives the same result.
- The two bugs in `docs/BUGLOG.md` and the failing test that caught each one.

## Your own work to commit

For example: add a test partition for the water budget under contention, add a new soil profile with its tests, or explain one UML diagram in a short note and check it against the code.

---

# Part 3: Webhook, web app and deployment

## What it is

Everything that connects Mímir to the outside. A webhook lets an **n8n workflow** (which asks Gemini) act as a second proposer. A local **web server and page** let anyone write a policy and watch a season. A **Cloudflare Worker** puts that page on the internet in front of the Java backend.

## Files you own

| Path | What is in it |
| --- | --- |
| `src/mimir/control/WebhookProposer.java` | Calls an external service for the day's amount; falls back to the rules on any failure |
| `src/mimir/app/MimirApp.java` | The command line: `demo`, `check`, `simulate`, `compare`, `sample-request`, `serve` |
| `src/mimir/app/ShowcaseServer.java`, `ShowcaseApi.java`, `Json.java` | The local server and the JSON it returns |
| `showcase/index.html` | The page: policy editor with live errors, season charts, baseline comparison, decision log, light and dark glass themes |
| `worker/` | The Cloudflare Worker: serves the page, forwards `/api` to the backend with a secret key, size and rate limits |
| `n8n/mimir-farmer.workflow.json` | The workflow: webhook, request check, Gemini, reply check, response |
| `Dockerfile`, `run.ps1`, `README.md` | Build and run |
| `docs/WEBHOOK.md`, `docs/DEPLOY.md` | The webhook contract and the deployment guide |

Tests: `ShowcaseApiTest`, `ShowcaseKeyTest`, `ShowcaseServerTest`, `WebhookProposerTest`, and `worker/test/index.test.js` (run with `npm test` inside `worker/`).

## Run it

```powershell
.\run.ps1 app serve 8080          # open http://127.0.0.1:8080/
.\run.ps1 app sample-request      # the exact JSON the webhook receives
cd worker; npm install; npm test  # the Worker's tests
```

## Be ready to explain

- The webhook contract: what Mímir sends, what it expects back, and what happens on a timeout, a bad status or a nonsense reply (it falls back to the rules and says so).
- Why the LLM's answer is only an **anchor**: the engine still verifies and caps it.
- The n8n workflow, node by node, and why the request check comes before the model: it stops malformed or hostile requests from costing money.
- How the server is protected: loopback only by default, a shared key, constant-time comparison, a refused foreign `Origin`, a 64 KB body limit, and a refusal to listen beyond localhost without a key.
- The architecture: browser, Worker, Java backend, n8n. Why Java cannot run on a Worker and what the Worker adds (key, limits, allow-listed settings).
- The Worker's tests and how each limit is checked.

## Your own work to commit

For example: add a test for one more bad request to the Worker, add a field to the webhook request and update the contract, or improve one error message on the page.

---

---

# Commit map

The history so far, and which part each commit belongs to. The part's owner should be able to explain every commit in their part.

| Commit | What it did | Part |
| --- | --- | --- |
| `53c04fc` | Set up the Java 8 build with ANTLR and JUnit | shared |
| `c88b804` | Add the policy language | 1 |
| `4e89495` | Add zone state, soil profiles and the water balance | 2 |
| `b3a4d52` | Add the decision engine and proposers | 2 (`WebhookProposer` in it is part 3) |
| `b6f90e1` | Run zones on threads with a shared water budget | 2 |
| `7ad64c9` | Add the command-line entry point | 3 |
| `1084527` | Add assumptions, webhook contract, bug log, UML and evidence | 2 (UML 1 and 2 are part 1, `WEBHOOK.md` is part 3) |
| `f75c7d6` | Add the VS Code extension for `.mimir` files | 1 |
| `85e81bb` | Add the Gemini farmer workflow for n8n | 3 |
| `b380632` | Add the local JSON server behind the page | 3 |
| `60cad3c` | Add the policy workbench page | 3 |
| `805207d` | Document the page; let `run.ps1` find a JDK | 3 |
| `8e07e63` | Restyle the page as clear and tinted glass | 3 |
| `48d0c08` | Calm the glass and fix rule text readability | 3 |
| `80cf453` | Protect the API with a shared key | 3 |
| `e7d1102` | Run the page on a Cloudflare Worker in front of the backend | 3 |
| `aede22e` | Split the project into three parts | shared |
| `dc8e1a7` | Add the Oracle Cloud VM setup script | 3 |

All of these were made by Abdullah while the base was built, and this table does not change who made them. It only says whose part each one belongs to, so each owner knows what to study. From here on, **each person makes their own commits for their own part** on their own branch, and a teammate reviews the pull request. Git records who made each commit, and a person who only reads a part should not claim they wrote it.

# Git and the viva

- Each person works on their own branch: Abdullah `feature/dsl`, Saniya `feature/engine`, Anosh `feature/integration`.
- Commit **your own** changes in small steps with conventional commit messages, for example `feat(dsl): reject a negative priority`. Do not commit work under another person's name.
- Open a pull request for each branch and have **another teammate review it** before it is merged. Changes that touch a contract in the table above need both neighbours to agree.
- Shared files (`README.md`, `docs/ASSUMPTIONS.md`) change only through a reviewed pull request.
- For the viva, each person should be able to run their own commands from memory, explain every item in their "Be ready to explain" list, and say where the neighbouring parts plug in.
