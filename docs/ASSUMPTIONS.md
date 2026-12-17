# Assumptions and deviations from the Mímir paper

The paper (Liu, Zhang, Dong, Cao, arXiv 2610.02038, 2026) keeps several values in a frozen config that it doesn't print. Each value below is our own choice. All of them live in `mimir.config.MimirConfig` or are named in the code.

| Item | Paper | Ours | Where |
| --- | --- | --- | --- |
| Root-zone depth | 600 mm | 600 mm | `SoilProfile.LOAM` |
| Soil | site data | loam: FC θ = 0.30, WP θ = 0.15, saturation θ = 0.45 (180, 90 and 270 mm) | `SoilProfile.LOAM` |
| Faulty readings | not covered | a reading outside [0, saturation] is a fault; storage is then estimated by stepping the water balance | `ZoneState.observe` |
| Stress level S_stress | not given | 50 % depletion = 135 mm (the MAD-50 level) | `MimirConfig.stressDepletion` |
| Cost weights w_W, w_S, w_D | not given | 1 per mm of water, 2 per mm-day of stress, 1 per mm drained | `MimirConfig` |
| Cost J of one rollout | "fixed rollout cost" | w_W·I + w_S·Σ max(0, S_stress − S_h)/24 + w_D·Σ D_h | `Rollout` |
| N_viol | "modelled physical violations" | hours ending below WP + hours with drainage | `RolloutResult.violations` |
| Candidate grid | not given | 0, imax, and anchor ± 5 mm in 1 mm steps. With no anchor, the whole of 0..imax in 1 mm steps. | `DecisionEngine.candidates` |
| Revise rules | LLM "Physicist" feedback | non-finite or negative → 0; above imax → imax; drainage → halve; wilting → move halfway to imax | `DecisionEngine.revise` |
| Revise budget | 3 rounds | 3 rounds | `MimirConfig.reviseRounds` |
| Storage floor | none stated | storage never goes below 0 | `WaterBalance.next` |
| Forecast | precipitation persistence | rain **and** ET persistence: the next 24 h repeat the last 24 h | `DecisionInput.from` |
| ET | FAO-56 Penman–Monteith | taken from telemetry (synthetic) | `WeatherGenerator` |
| Data | MI, TX and CO field datasets | seeded synthetic weather (about 18 % rain days, ET 3–6 mm/day) | `WeatherGenerator` |
| Proposer | DeepSeek-14B LLM | DSL rules; optional webhook (n8n) | `DslProposer`, `WebhookProposer` |
| Slow-loop memory (ACE) | yes | not implemented | — |
| Multiple zones and shared water | no | yes, one thread per zone sharing a `WaterBudget` | `mimir.sim` |
| Budget units | — | the budget sums mm across zones, which assumes the zones have equal area | `WaterBudget` |
| Effective-rain formula | Eq. 21 | Eq. 21, applied to the 24 h forecast total | `WaterBalance.effectiveRain` |

## Language decisions

- `%` keeps its number: `50 %` means 50, and `dryness` runs from 0 to 100.
- Units are checked only where both sides of a comparison have a known unit. A plain number like `0.9` matches any unit.
- `BETWEEN` includes both ends.
- A comparison with a NaN or infinite value is **false**. `NOT` of it is true, which is how "Sensor check" catches dead sensors.
- `PRIORITY` is a whole number from 1 (most important) to 10 (the default).
- When several rules fire at once:
    1. Every warning is kept.
    2. If any fired rule says `failsafe`, that wins over everything else.
    3. Otherwise only the most important tier gives anchors, and `hold` counts as 0 mm.
    4. The selector chooses between those anchors.
