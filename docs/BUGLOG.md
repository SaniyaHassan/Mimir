# Bug log

The project brief asks for at least two **non-trivial** bugs. Each one must be reproduced, localized and fixed using runtime assertions. Only record bugs that actually happened, together with the failing test or assertion output. The two entries below meet that requirement. Use the template at the end for any further bugs.

## Problems found while setting up (tooling, not counted for the brief)

| Date | Symptom | Cause | Fix |
| --- | --- | --- | --- |
| 2026-12-03 | ANTLR refused the grammar: `error(159): cannot declare a rule with reserved name SKIP` | `SKIP` is reserved in ANTLR 4 | Renamed the token to `SKIP_KW` |
| 2026-12-03 | `.\run.ps1 app simulate ...` printed the usage text | PowerShell bound `simulate` positionally to `-EvidencePath` | `[CmdletBinding(PositionalBinding = $false)]`, with only `Task` positional |

## Bug-fix sprint (2026-12-03)

Both bugs turned up in one edge-case run, with every soil reading faulty (`faultRate = 1.0`):

```
.\run.ps1 app simulate policies\default.mimir 3 4 100000 1.0 5
```

The suspicious output was this:

```
zone-3  water=    0.0 mm  drain=   0.0 mm  stress=    8.4 mm-d  wilt=   0 h  faults= 33  cost=    16.9
zone-4  water=    0.0 mm  drain=   0.0 mm  stress=    0.0 mm-d  wilt=   0 h  faults= 36  cost=     0.0
TOTAL   water=    0.0 mm  cost=   114.1
```

Every reading was faulty, so each zone should have counted 72 faults over 72 hours. Instead the zones counted only about half that. They also applied no water at all while the crop went into stress.

### Bug 1: an impossible soil reading (θ = 0.95) was accepted as valid
- **Found by:** the run above. The fault counts were about half the number of hours.
- **Reproduce:** the fault injector in `FieldSimulator.step` alternates `NaN` and `0.95`. `ZoneState.observe` accepted any θ in [0, 1], so 0.95 set the believed storage to 570 mm. That is far above field capacity (180 mm) and even above saturation (270 mm). `imax` then became 0, so the zone never irrigated.
- **Localize:** a rule was added to the rep invariant: `storageMm <= soil.saturationMm()`, with the new `SoilProfile` saturation θ = 0.45. Re-running the same command then stopped at the assertion that runs at the end of `observe`. Full output: `evidence/07-bug1-assertion-reproduced.txt`.
  ```
  Caused by: java.lang.AssertionError
      at mimir.model.ZoneState.observe(ZoneState.java:113)
      at mimir.sim.ZoneAgentWorker.call(ZoneAgentWorker.java:58)
  ```
- **Root cause:** a reading counted as valid if it was physically conceivable (0–1), not if it was possible for this soil (0–saturation).
- **Fix:** `observe` now uses `soil.isPlausible(theta)`. A reading above saturation counts as a fault. `theta` is still passed to the policy as received, so `sensor_fault` still fires.
- **Regression tests:** `ZoneStateTest.readingAboveSaturationIsAFault`, and the new `SoilProfile` checks in `ModelTest.soilProfileRejectsInvalidParameters`.

### Bug 2: storage froze while the sensor was dead
- **Found by:** the same run. Zone 3 built up 8.4 mm-days of stress but received no water.
- **Reproduce:** `ZoneStateTest.deadSensorStorageFollowsTheWaterBalance` feeds 48 NaN readings with 0.25 mm/h ET and one 2 mm shower.
  ```
  deadSensorStorageFollowsTheWaterBalance() [X] expected: <140.0> but was: <150.0>
  ```
  Full red run: `evidence/08-red-bug-regression-tests.txt` (6 failing tests, all caused by these two bugs).
- **Root cause:** on an invalid reading, `observe` kept the last storage value. ET kept drying the real field, but the controller thought nothing had changed, so it didn't irrigate.
- **Fix:** on an invalid reading, the believed storage is now estimated by stepping `WaterBalance.next`. The step uses the record's rain and ET, plus any irrigation recorded since the last sample (a new field, `unobservedIrrigationMm`, which is also in the RI). The next valid reading replaces the estimate.
- **Regression tests:** `deadSensorStorageFollowsTheWaterBalance`, `validReadingReplacesTheWaterBalanceEstimate`, `invalidReadingCountsFaultAndKeepsRawValue`.

### After the fixes
- All 128 tests pass (`evidence/09-green-after-bug-fixes.txt`).
- The same simulation now counts 72 faults per zone and irrigates 37 mm in total. Cost falls from 114.1 to 70.9 (`evidence/10-bug1-fixed-same-run.txt`).
- One test fixture changed, because the constructor now rejects a starting storage above saturation. The helper in `DecisionEngineTest` used to build a zone with 540 mm when θ = 0.9. It now starts from `min(theta, 0.3) * zRoot`. Its readings (0.9) are unchanged, so the test still checks the sensor-fault path.

## Template for the brief's bug entries

```
### Bug N: <one-line title>
- Found by: <test name / assertion message / simulation run>
- Reproduce: <command, seed, input>
- Failing output: <paste the assertion or test failure>
- Localize: <which checkRep / assert fired, which method>
- Root cause: <...>
- Fix: <commit / diff summary>
- Regression test: <test name>
```

Assertions are on in every run (`-ea` in `run.ps1`), so a broken rep invariant (`assert checkRep()` in `ZoneState` and `WaterBudget`) stops the run at the exact method that broke it.
